# Locks Reforged: code audit and implementation plan

**Repository:** [otectus/locks-reforged](https://github.com/otectus/locks-reforged)  
**Audited commit:** `6254dccce6c32aba70dade1b04f3baedd0cbe704` (`main`, version `1.7.4`)  
**Target in this snapshot:** Minecraft 1.20.1, Forge 47.2.0, Java 17, network protocol `3`  
**Review:** September 5–6, 2026  
**Deliverable:** implementation guidance; no mod changes or release are part of this review.

**Navigation:** [Scope and evidence](#2-scope-baseline-and-limitations) · [41 findings](#3-corrective-findings) · [Mechanics to preserve](#4-preserve-these-intentional-mechanics-while-fixing-defects) · [Reliability design](#5-proposed-reliability-design) · [12 enhancements](#6-worthwhile-enhancements) · [Validation](#7-validation-plan-for-the-implementing-agent) · [Implementation sequence](#8-implementation-sequence-and-coding-agent-handoff) · [Issue history and sources](#9-issue-history-reconciliation-and-evidence-index)

## 1. Read this first

The highest-value work is to make lock secrets, lock identity, persistence, and player transactions reliable before adding more gameplay. The code already has useful separation into small picking policies, compatibility helpers, item definitions, and chunk storage. However, several important guarantees stop at one layer: a server-authoritative pin check uses a combination reproducible from client-visible data; chunk-local serialization lacks an authoritative revision; a validated menu can outlive the target it was opened for; and capability access checks do not necessarily protect previously acquired inventory handlers.

This document contains **41 corrective findings** and **12 scoped enhancements**. Findings are deliberately split between defects established by source inspection and integration risks that require a controlled game reproduction. It is an extensive audit of the available snapshot, not a claim that static inspection can establish the absence of all other bugs.

### Immediate priorities

1. Stop deriving secret combinations from the public lock ID (**F01**).
2. Declare packet directions, bound all decoders, and identify each picking session and response (**F02–F04**).
3. Give cross-chunk records authoritative versions and safe identity allocation (**F06–F08**).
4. Stop deleting Carry On recovery data after failed restoration; make the release actually contain the intended integration (**F11–F12**).
5. Make key-ring storage and menus obey item-handler and inventory transaction contracts (**F13–F15**).
6. Fix the idle lock rendering division by zero (**F05**).
7. Validate configuration atomically and synchronize effective server rules (**F19–F20**).
8. Close protection gaps involving cached inventory access, open menus, and multi-block placement (**F24–F27**).

Do not implement every proposal in one rewrite. Section 8 provides a dependency-ordered sequence and release gates.

### Evidence and priority labels

| Label | Meaning | How an implementing agent should use it |
|---|---|---|
| **C — source-confirmed** | The implementation demonstrably violates an invariant, or a deterministic sequence follows directly from the inspected code. | Implement a focused regression check, then correct it. “Confirmed” does not mean an in-game reproduction was run here. |
| **R — runtime validation required** | A missing guard or hazardous interaction is visible, but occurrence or impact depends on Minecraft/Forge, another mod, lifecycle timing, or a specific inventory path. | Reproduce in the target environment before asserting the impact or shipping a broad behavioral change. |
| **D — design refinement** | Current behavior may be intentional, but its tradeoffs or inconsistencies warrant an explicit product decision. | Follow the recommended default unless existing pack behavior requires an opt-in migration. |
| **P0** | Trust-boundary or remotely reachable stability work to address before the next multiplayer release. | Small, separately reviewed fixes; do not postpone behind enhancements. |
| **P1** | Data loss, incorrect protection, broken item transactions, or important functionality. | Fix in the next corrective release or immediately following migration release. |
| **P2** | Compatibility, configuration, performance, usability, or maintainability problems with narrower impact. | Schedule by reproduction and installed-pack relevance. |
| **P3** | Optional polish or longer-term product direction. | Do after reliability work. |

Mixed labels within a finding identify different levels of certainty; they are not a license to describe all suspected consequences as reproduced bugs.

## 2. Scope, baseline, and limitations

### What was inspected

The review covered the repository's main Java implementation, nine test classes, Gradle and CI configuration, mixin declarations, built-in item definitions, recipes, tags, loot injection resources, models, sound definitions, localization, and the current and historical Markdown guidance. The snapshot contains **133 main Java files, approximately 10,961 Java source lines, nine JUnit test files with 71 `@Test` annotations, 129 JSON resources, and 52 PNG assets**.

All JSON resources parsed successfully. PNG files passed image-file integrity checks. Internal model/texture references, model overrides, and declared sound resource paths checked during the audit resolved. These checks establish resource consistency, not correct visual appearance or successful Minecraft resource loading.

The GitHub issue history was cross-checked against current source. Historical reports were not automatically relabeled as current defects.

### Build evidence

The local command attempted was:

```bash
bash gradlew test build --no-daemon --console=plain
```

It stopped before Gradle startup because this environment could not download the Gradle 8.1.1 distribution from `services.gradle.org`. A local JRE was present, but a usable `javac` was not available for a separate Java probe. No local JUnit pass, dedicated-server run, or interactive client test is claimed.

The repository's [GitHub Actions run for the audited commit](https://github.com/otectus/locks-reforged/actions/runs/33647246032) did complete `compileJava`, `test`, and the build successfully. Its log also explicitly reports that the Carry On jar was absent and compilation proceeded **without Carry On compatibility**. A green build therefore does not validate that integration. The audit did not inspect a separately downloaded CurseForge or Modrinth release jar; do not infer that every distributed jar has the same omission.

### Coverage map

| Area | Principal implementation | Reviewed concerns |
|---|---|---|
| Initialization and definitions | `Locks`, `LocksModEvents`, `LockTypeRegistry`, `LocksItems`, config classes | Registration, reload, schema validation, optional dependencies |
| Lock state and identity | `Lock`, `Lockable`, `LockableHandler`, `LocksSavedData` | Credentials, secrets, identity collisions, persistence, observers |
| Chunk lifecycle and generation | `LockableStorage`, `LockChestsFeature`, `ChestPlacement`, chunk/structure mixins | Worker threads, canonical records, load order, generation, templates |
| Interactions and protection | `LocksForgeEvents`, `LockItem`, `LocksUtil`, block and inventory mixins | Access policy, placement, removal, redstone, automation |
| Picking and networking | Picking policies/container/screen and all six packets | Authority, stale messages, bounds, durability, enchantments |
| Keys and crafting | Key item classes, `KeyRecipe`, `KeyPairing`, ring inventory/container | Credentials, remainders, capability contracts, menu identity |
| Integrations | Curios, Carry On, Lootr handling, Respawning Structures | Lifecycle, partial transfers, targeting, optional compilation |
| Loot and materials | `LootValueCalculator`, steel policy and recipes | Estimation, caching, crafting reachability, tag integration |
| Client and resources | Client events, renderer, screens, sprites, assets | Idle rendering, scaling, input, resource consistency, wording |
| Quality infrastructure | JUnit suite, build workflow, repository documentation | Existing coverage, missing runtime gates, contradictory claims |

All source links below are pinned to the audited commit. Short paths in prose are relative to `src/main/java/melonslise/locks/` unless they explicitly begin with another directory. A named method is the search anchor; proposed class names are explicitly identified as proposals.

## 3. Corrective findings

### F01 — Public data reproduces the supposedly secret combination

**P0 · C · Areas: lock state, networking, migration**

**Evidence:** [`Lock`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Lock.java), especially both constructors, `shuffle`, `fromBuf`, and `toBuf`; [`LockTest`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/test/java/melonslise/locks/common/util/LockTest.java).

A newly created lock seeds `Random` with its integer credential ID and shuffles the pin order with that RNG. The network sends the same ID and length. The client calls the same constructor to create what the comment calls a dummy combination. For ordinary freshly generated locks, this is the actual combination. Saved explicitly different combinations are an exception; this does not make the ordinary path safe. The existing deterministic-ID test preserves the problematic relationship.

**Correction:** generate combinations from server-only entropy independent of public identifiers. Persist the resulting permutation. Introduce a client view containing only rendering and permitted gameplay information; it must not construct a functional server `Lock`. Audit networked item NBT and menu payloads as well as explicit `Lock.toBuf` so another representation cannot reveal the secret. Keep record identity, key credential, and combination as separate concepts. Do not treat the credential itself as a cryptographic proof supplied by the client: the server must inspect the player's actual eligible item.

**Migration:** legacy ID-derived combinations remain predictable if merely saved into a new field. Recommended migration: reroll the combination once for such records, retain their credential and locked state, version the migration, and communicate that unfinished picking progress resets. Preserve explicitly stored combinations only where their provenance can be established; otherwise choose and document a one-time reroll policy. Never rotate all key IDs as a shortcut.

**Acceptance:** server persistence restores a permutation exactly; the public view has no combination or combination seed; locks sharing a key credential can have independent combinations and locked states; the deterministic-public-ID test is replaced with tests of these properties. Avoid probabilistic tests asserting that two short random permutations must differ.

### F02 — Packet directions and decoded bounds are not enforced

**P0 · C for absent restrictions and unsafe constructors; R for dedicated-server failure mode**

**Evidence:** [`LocksNetwork.register`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LocksNetwork.java), [`Lock.fromBuf/fromNbt`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Lock.java), all [`network/toclient`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/network/toclient/AddLockablePacket.java) handlers.

All six messages use registration without an explicit direction. Client-bound handlers directly reference client classes. A message type should not be callable in the opposite direction; the current registration provides no such declaration. Separately, `Lock.fromBuf` accepts an arbitrary length and allocates an array. The shuffle loop uses a `byte` induction variable; at length 128 it wraps and indexes negatively. Huge or negative lengths also fail before meaningful validation. NBT accepts an unvalidated combination array or a signed legacy length.

**Correction:** register `TryPinPacket` as server-bound and the other five as client-bound using the appropriate Forge 1.20.1 API. Confirm that rejection occurs before an unsafe decoder or client-only handler can run. Bound every collection, item payload, enum, coordinate region, and pin count. Adopt a shared supported pin range, recommended **1–20**, with separate legacy repair rules. Validate a stored combination as a permutation of `0..length-1`, clone it on ingestion, and reject or quarantine invalid records rather than allocating from unchecked values. Use `int` loops regardless of the small valid range. Keep client implementation behind the physical client boundary.

**Acceptance:** a dedicated server rejects wrong-direction messages without loading client classes; malformed lengths and permutations fail cleanly with bounded memory; no packet causes chunk loading from an arbitrary supplied coordinate. Test malformed inputs in a local harness; no public exploit tool is needed. Bump the exact-match channel version when changing the wire format.

### F03 — Picking results can crash after closing a menu or update the wrong pin

**P1 · C · Areas: client, protocol**

**Evidence:** [`TryPinResultPacket.handle`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/network/toclient/TryPinResultPacket.java), [`TryPinPacket`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/network/toserver/TryPinPacket.java), [`LockPickingScreen`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/gui/LockPickingScreen.java).

The result handler dereferences the client player and calls `container.getType()` before establishing that this is a picking menu. The vanilla inventory menu has no ordinary registered menu type, so that is an unsafe check after a late reply. The server-bound handler already uses a safer `instanceof` check; that fix was not carried through to the result path.

A result contains only two booleans. It identifies neither the session nor the selected pin. The screen keeps a mutable current-pin field and waits for a short animation rather than for the corresponding reply. With sufficient latency, a later selection can replace the state to which an earlier result is applied. Closing and reopening a different lock presents another stale-message path.

**Correction:** carry menu ID, server-issued session nonce, request sequence, attempted pin, and target revision. Echo the identifiers in a result containing authoritative progress and a reason/result enum. Allow one outstanding client action initially; disable new attempts until acknowledgement or a bounded timeout/resync. Validate responses with null-safe `instanceof`, exact session identity, and expected sequence. Merely adding `instanceof` fixes only the crash component.

**Acceptance:** close immediately after attempting, disconnect while awaiting a reply, reopen a different lock, delay a response by one second, and send repeated local inputs. No crash, cross-session update, free extra wear, or wrong-pin animation occurs. Duplicate requests produce at most one state mutation.

### F04 — Picking sessions do not fully revalidate their target at commit

**P1 · C for missing checks; R for individual lifecycle reproductions**

**Evidence:** [`LockPickingContainer.canAttempt`, `tryPin`, `removed`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/container/LockPickingContainer.java).

Validation checks mode, distance, spectator state, held tool, and the captured lock's boolean state. It does not establish that the captured object is still the canonical lock in the original dimension, at the original host, with the same revision. Unlocking is deferred to menu removal after success and uses the player's current world. A removed, carried, replaced, rekeyed, or otherwise superseded target can leave a stale menu alive.

**Correction:** store immutable session identity and resolve the current server record for every attempt. Require a living eligible player, original dimension, loaded target, current menu/session, valid interaction range, and matching record revision. On the final correct pin, commit the unlock atomically and mark the session terminal. `removed` should release session resources, not become the authority that unlocks a stale object. Define whether two simultaneous pickers can coexist; the smallest safe default is independent progress with all sessions invalidated when the record changes.

**Acceptance:** exercise target removal/replacement, Carry On movement, another player unlocking/relocking, rekeying, death, teleport, dimension change, and disconnect between the final attempt and menu close. The session cannot modify another record, and success happens exactly once.

### F05 — An idle, freshly synchronized lock can receive a NaN rotation

**P1 · C · Area: rendering**

**Evidence:** [`Lockable` swing fields](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Lockable.java), [`AddLockableToChunkPacket`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/network/toclient/AddLockableToChunkPacket.java), [`LocksClientForgeEvents.renderLocks`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/event/LocksClientForgeEvents.java).

Swing duration starts at zero. Chunk synchronization does not necessarily start a swing. The renderer divides by the maximum swing duration before applying a sine/rotation, so an idle record can yield `0/0` and a non-finite transform. This explains a concrete visibility risk on reload even though direct placement may trigger a swing.

**Correction:** give the idle state an explicit zero angle; calculate normalized progress only for a positive duration, clamp it, and never pass a non-finite transform to rendering. Do not manufacture a placement animation just to avoid the division. Also null-check `getLockState(...)` before HUD code accesses its position during host changes or teardown.

**Acceptance:** first chunk watch, reconnect, dimension return, resource reload, and a lock that has never swung all render normally. Validate finite transforms for idle, active, completed, and zero-duration animations. An absent host suppresses the HUD safely.

### F06 — Multi-chunk saved copies have no authoritative revision

**P1 · C · Area: world persistence**

**Evidence:** [`LockableHandler.registerChunkStorage`, `markDirty`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LockableHandler.java), [`LockableStorage`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LockableStorage.java).

The same full record can be serialized in each intersected chunk. Mutations mark loaded storage dirty; an unloaded chunk retains an older copy. Registration adopts an already-loaded record or the first copy encountered, with no persisted revision comparison.

**Reproduction to implement:** create a lock spanning chunks A and B; unload B; change the lock through A; save and unload A; reload B before A. The older state can become canonical. Include locked state, stack NBT, and combination changes, not only deletion. The existing effort to reach all chunks during removal does not solve stale copies after ordinary updates.

**Correction:** use an authoritative record store with immutable record identity, monotonically increasing revision, chunk-membership references, and deletion tombstones. Chunk payloads become references or explicitly versioned caches. If a smaller initial patch retains replicated full records, it still needs an authoritative version/tombstone journal that survives unloading and restart; “highest currently loaded copy wins” is insufficient when a newer copy is still unloaded.

**Acceptance:** all load orders converge to the latest committed revision; deletion never resurrects from an old chunk; saves during a mutation are consistent; crash recovery is defined. Do not fix this by force-loading every neighboring chunk on every interaction. See Section 5 for migration and write-order requirements.

### F07 — Record ID allocation can collide and mutate saved data off-thread

**P1 · C for code paths; R for contention-dependent outcomes**

**Evidence:** [`LockableHandler.savedData`, `persistLastId`, `nextId`, `advanceLastId`, `add`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LockableHandler.java), [`LocksSavedData`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LocksSavedData.java), [`LockableHandlerIdTest`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/test/java/melonslise/locks/common/capability/LockableHandlerIdTest.java).

The cached `savedData` return occurs before the thread guard, and `persistLastId` does not independently confine writes to the server thread. World-generation allocation can therefore mutate the cached saved-data object from a worker. A bootstrap `set` can also race increments. Advancing the counter when an old record is loaded cannot repair an ID already handed to a different new record. A legacy world with high IDs in unloaded chunks is a particularly important migration case. `add` also does not establish a general duplicate-ID rejection before inserting into the global map. Cross-dimension Carry On movement reuses IDs allocated in a different dimension.

**Correction:** distinguish the record ID from `Lock.id`, which is the key credential. Prefer a new UUID record ID for new and migrated records. Keep old integer IDs as migration aliases where needed. Confine persistent-store mutation to the server thread; worldgen should create provisional immutable records or use an explicitly safe allocation mechanism whose durable reservation is performed on the owner thread. Reject inconsistent duplicate identities instead of overwriting an unrelated map entry.

**Acceptance:** worker allocation after the saved-data cache is initialized, simultaneous bootstrap/allocation, legacy high IDs loaded late, cross-dimension moves, and two records with the same numeric ID but different hosts. No lost record, counter rollback, or worker-owned saved-data mutation. Existing key matching must survive record-ID changes.

### F08 — Async chunk handoff still has lifecycle and snapshot gaps

**P1 · R, with source-confirmed weak guards**

**Evidence:** [`LocksThreadUtil`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LocksThreadUtil.java), [`LocksForgeEvents` chunk events](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), [`LockChestsFeature`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/worldgen/LockChestsFeature.java), [`ProtoChunkMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/ProtoChunkMixin.java), [`LevelChunkMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/LevelChunkMixin.java).

Several recent thread fixes are present and should be retained. Remaining concerns include queued registration that checks only whether coordinates are loaded, rather than whether the queued chunk object/generation is current; registration dropped if the chunk is not yet in the required state; unload code copying raw map values rather than using the storage snapshot API; and worldgen paths that touch chunk-local storage without a uniform authoritative commit and watcher synchronization. A synchronized pending list alone does not prove a one-time proto-to-full handoff cannot miss a late append. Shallow snapshots still reference mutable `Lock` and `ItemStack` objects. The null-server fallback in `LocksThreadUtil` can run work on the caller thread without a proven owner.

**Correction:** formalize ownership. Workers produce immutable pending records only. Server-thread commit validates chunk identity and lifecycle generation, deduplicates records, records a revision, and publishes to watchers. Use a bounded reconciliation queue when a legitimate chunk is not ready; never silently discard the only registration. Serialization must receive immutable snapshots or run under the same ownership guarantee as mutation. Remove fallbacks that pretend an unknown thread is safe; explicitly distinguish worldgen-local work from live-world work.

**Acceptance:** controlled load/unload/reload before queued registration, simultaneous generation at chunk borders, save during state mutation, server shutdown with pending work, and supported async-generation-mod runs. Instrument owner-thread violations in development. Do not describe closed historical C2ME crashes as reopened without a reproduction on this commit.

### F09 — Structure templates share mutable lock state with their source and copies

**P1 · C · Area: structure capture and placement**

**Evidence:** [`StructureTemplateMixin.fillFromWorld` and `placeInWorld`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java), [`Lock` array constructor](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Lock.java).

Template capture retains references to the original `Lock` and stack. With randomization disabled, placement reuses those mutable objects. Distinct placed records can therefore observe the same locked boolean and item state; later changes can also mutate an in-memory template. Sharing a key credential can be intentional. Sharing mutable lock state is a different behavior and should not follow implicitly.

**Correction:** capture a deep immutable snapshot, and instantiate an independent lock, combination array, and stack for every placement. Keep the credential when “preserve keys” is selected; assign a new record ID. Defensive-copy arrays at construction. Prefer explicit change notification over cross-instance `Observable` sharing.

**Acceptance:** save one template, place it twice without randomization, unlock or rename one copy, and confirm the other copy and template remain unchanged. A key intentionally shared by the template still opens both. Repeat after structure NBT save/reload.

### F10 — Template lock placement can be silently rejected or misplaced

**P1 · C for ignored failure; R for lifecycle/transform cases**

**Evidence:** [`StructureTemplateMixin.placeInWorld`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java), [`LockableHandler.add`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LockableHandler.java).

The placement hook does not handle an unsuccessful `handler.add`. A template placement during generation may not have the FULL chunks required by that method. The ordinary player volume limit can also reject a template record. The hook's return-site ordinal and its treatment of placement bounding boxes deserve explicit compatibility tests. Randomization must handle an empty eligible generated-lock set before attempting to construct a lock.

**Correction:** separate validated template staging from player placement. Preserve pending template records until the correct lifecycle commit, with a clear bounded failure report. Respect actual placement success, clipping bounds, transformed hosts, and intended template policy. Do not attach locks to blocks outside a clipped placement. Use a robust injection condition after inspecting the target method in the supported mappings.

**Acceptance:** all four rotations, each mirror, negative origins, chunk-border hosts, clipped templates, failed placement, generation-time placement, no eligible randomized tier, and saved-template reload. Every intended record is either committed once or reported as rejected with its cause; none silently disappears.

### F11 — Carry On discards failed restorations and lacks a complete transfer transaction

**P1 · C for lost payload/identity/translation-only behavior; R for cancellation and exception paths**

**Evidence:** [`CarriedLockTransfer.capture`, `restore`, `movedCopy`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/CarriedLockTransfer.java), [`CarryOnCompat`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/CarryOnCompat.java), the [`Carry On mixins`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/carryon/CarryOnDataMixin.java).

`restore` removes the carried lock list and origin after iterating even if `handler.add` rejects one or more records. The associated failure message uses optional compatibility logging. Rejection therefore destroys the only recoverable lock payload in this path. Restoration also reuses the original record ID across dimensions and translates the bounding box without adapting the transform to a changed block orientation.

Allowing partial movement of a multi-block protected region can move protection away from neighbors that were not carried. HEAD/RETURN-scoped bypass markers also need examination for exceptions, nesting, and actor/dimension identity; RETURN cleanup is not exception cleanup. The capture hook is intended to be after normal cancellation checks, so do not assert routine cancellation loss without testing the supported Carry On version.

**Correction:** persist a transfer UUID and explicit pending/committed status. Validate all destination records before consuming payloads; retain failed entries for a retry or administrator recovery. Make retries idempotent and do not simultaneously drop and retain a spendable duplicate. Use destination-safe record identities while preserving key credentials. Add orientation mapping through a tested adapter. Keep partial multi-block pickup denied unless the integration actually moves the entire supported host group. Scope temporary bypasses by actor, dimension, position, and operation, with guaranteed cleanup.

**Acceptance:** rejected overlap, unloaded destination chunk, lower destination volume policy, cross-dimension collision, rotation, two-lock payload with one rejection, reconnect while carrying, and repeated restore callback. Every lock has exactly one durable owner: world, transfer, or explicit recovery record.

### F12 — Compatibility packaging depends on a local, absent Carry On jar

**P1 · C for audited CI; R for actual published jar and MixinExtras runtime availability**

**Evidence:** [`build.gradle`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/build.gradle), [CI workflow](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/.github/workflows/build.yml), [`CarryOnCompat.init`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/CarryOnCompat.java), [audited CI run](https://github.com/otectus/locks-reforged/actions/runs/33647246032).

The build checks for a gitignored `libs/carryon-forge-1.20.1-2.1.2.7.jar`. Without it, the Carry On mixins/config are excluded. The audited CI build took that branch. Runtime compatibility logging can still say integration will work when Carry On is present because it is based on mod presence rather than compiled integration availability. Documentation describes a broader supported Carry On range than the single explicit compile target demonstrates. A compile-only MixinExtras dependency also needs a production runtime check; a source comment about Forge bundling is not a release gate.

**Correction:** make the release build deterministic with a resolvable, pinned integration compile dependency or a documented CI-provided artifact with checksum and retrieval provenance. Keep optional mixins gated safely when the mod is absent. Expose actual compiled adapter availability and accurate diagnostics. Inspect the final reobfuscated jar and run it with the minimum supported Forge and each claimed adapter version. Package or declare runtime libraries according to their actual availability and licensing; do not guess a newer dependency range.

**Acceptance:** clean CI without a developer's `libs` directory produces the intended integration; the production jar starts without optional mods and operates correctly with the supported Carry On target. A missing adapter cannot log a success claim. Update the public compatibility range to verified versions.

### F13 — Key-ring storage accepts invalid contents and has fragile mutation semantics

**P1 · C for validation gaps; R for specific inventory duplication paths**

**Evidence:** [`KeyRingInventory`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/KeyRingInventory.java), [`KeyRingItem.containsId`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/KeyRingItem.java), [`CuriosCompat`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/CuriosCompat.java), [`KeyRingContainer.quickMoveStack`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/container/KeyRingContainer.java).

`insertItem` does not call `isItemValid`, so capability users can insert arbitrary items, including nested rings. It calculates capacity from the incoming item's stack size without incorporating the handler's slot limit. The slot-to-NBT index is invalidated by this handler's setter but not by external replacement of the parent stack's NBT. `getStackInSlot` reconstructs a new stack on every read, while menu quick-move has a partial-transfer path that calls only `setChanged` on the source slot. That combination needs a reproduction for stale contents or duplication when the destination accepts only part of a stack.

Credential lookup scans raw stored tags rather than validating canonical ring slots and eligible key items. Curios lookup also needs the same qualified, read-only credential check. Arbitrary item NBT containing an ID must not become a key just because it is in the ring. Negative extraction amounts are outside normal caller expectations, but the implementation can increase stored counts for them; reject them defensively.

**Correction:** make one normalized inventory representation authoritative and write through it consistently. Honor insertion validity, item and slot limits, simulation without mutation, and nonpositive extraction handling. Prevent recursive ring storage. Use an explicit mutation/version mechanism when external NBT is replaced. Make every credential path call a common validator that checks item eligibility, valid slot, and typed existing credential without manufacturing IDs. Decide how malformed legacy contents are recovered; do not silently delete players' items while normalizing.

**Acceptance:** invalid and nested insertion, simulated insertion/extraction, partial merge, full inventory, quick-move both directions, parent NBT replacement, duplicate/out-of-range slots, and third-party tagged stackable keys. Total item counts and NBT are conserved except for intentional crafting consumption. Invalid contents grant no access.

### F14 — An open key-ring menu is not bound to a ring the player still possesses

**P1 · C for weak identity checks; R for loss/desync consequences**

**Evidence:** [`KeyRingContainer.stillValid`, `FACTORY`, `CurioWriter`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/container/KeyRingContainer.java).

`stillValid` only tests that the captured stack is nonempty. The player can manipulate ordinary inventory/hotbar slots, while the menu keeps a capability tied to the old stack object. A Curios menu sends only a boolean and independently finds “any” ring on the client. Multiple rings or synchronization timing can select a different ring or throw because the resolved stack has no inventory capability.

**Correction:** open the menu against an exact server-selected source: hand/inventory slot or Curios slot identifier and index, plus a stable ring identity. Either lock that source slot against every relevant click type while editing or follow the exact ring identity under explicitly supported movement. Validate continued possession, eligibility, and session ownership. Use the server's selected source in the client factory and handle delayed/missing client data gracefully.

**Acceptance:** number-key swap, offhand swap, throw, drag, double-click collection, shift-click, death, Curios unequip, two rings, and client equip synchronization delayed behind menu opening. Contents cannot continue to be edited through a detached object, be lost, or appear in another ring.

### F15 — Key copying returns an entire stacked source, and placement can snapshot too early

**P1 · C for full-stack remainder; R for fresh-stack placement timing**

**Evidence:** [`KeyRecipe.getRemainingItems`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/recipe/KeyRecipe.java), [`KeyPairing`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/recipe/KeyPairing.java), [`LockItem.useOn`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockItem.java).

The key-copying recipe returns a copy of the entire source stack as its remainder. Native source items are normally unstackable, which hides the error, but tag-based eligibility admits stackable integration items. In a standard crafting transaction, consuming one source and returning the original count increases the source count when that count exceeds one.

Placement also copies the carried lock item before constructing the `Lock` from the original stack. For a fresh stack whose ID/length has not yet been initialized, the placed record's copied item can lack the values just assigned to the original. That matters when the lock is later dropped and reused.

**Correction:** the source remainder must contain exactly one source item, preserving its complete NBT. Assign missing server credentials before constructing both the result and the returned source. In placement, construct a singleton authoritative stack first, initialize it, and derive the placed `Lock` from that same snapshot. Consume the player's item only after successful authoritative placement.

**Acceptance:** one and multiple blanks in 2×2 and crafting-table grids, shift-crafting, stackable tagged key/lock sources, custom names/enchantments/owner data, and immediate placement of an uninitialized `/give` or creative stack. Copying consumes one blank and zero net source items; placing, removing, and replacing preserves the paired credential.

### F16 — Empty-hand Curios opening listens to the wrong interaction event

**P1 · C · Area: Curios usability/networking**

**Evidence:** [`LocksForgeEvents.onEmptyHandRightClick`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java). The official [Forge `PlayerInteractEvent` source](https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/src/main/java/net/minecraftforge/event/entity/player/PlayerInteractEvent.java) documents `RightClickEmpty` as client-only and explains that the server needs a packet for empty-hand air interaction.

The handler subscribes to `RightClickItem` while requiring an empty hand and server-side execution. This is not the normal empty-hand air-click route, so the advertised gesture cannot be relied on.

**Correction:** observe the proper client input and send a narrowly scoped “open equipped key ring” request. The server must independently verify the player's state, sneaking/gesture policy, eligible empty hand, equipped ring, and absence of a conflicting menu. Do not send arbitrary item NBT or accept a client-chosen capability object. A dedicated configurable key binding can be an additional convenience, but should use the same server action.

**Acceptance:** empty-hand air click with and without Curios, nonempty main/offhand, multiple rings, nonsneaking input, repeated request, and a dedicated server. The exact intended ring opens once; ordinary air interaction remains functional.

### F17 — Equipped-ring targeting creates an unlock/relock interaction trap

**P2 · C for targeting behavior; D for preferred interaction policy**

**Evidence:** [`CuriosHelper.findMatchingKeyRing`, `isAimingAtLock`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/CuriosHelper.java), [`LocksForgeEvents.onRightClickBlock`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java).

The helper intentionally restricts equipped-ring use to aiming at a lock model. This prevents unconditional toggling on every container click, but still means repeating a natural center click can unlock and then relock rather than open the container. This is **not** a universal inability to open chests: aiming away from the lock model can avoid the toggle. The helper also searches all loaded locks for a matching credential instead of checking only the interaction's exact target, potentially confusing distinct records that intentionally share a key. Ray/occlusion behavior should be checked in-game.

**Correction:** make the gesture policy explicit. Recommended: normal block use with a valid equipped credential authorizes that actor's interaction; an intentional lock-model/sneak gesture toggles or removes the lock. Alternatively retain legacy toggling behind an option and clearly teach the different gesture. Resolve the target first and ask whether the ring matches that target; do not search by credential across the world. Decide deliberately whether an authorized use changes global lock state or grants only that actor temporary access.

**Acceptance:** chest center versus edge, double chests, doors, two nearby locks sharing a credential, a lock behind an obstruction, and a nonowner nearby. No accidental toggle loop and no authorization against the wrong record.

### F18 — Awareness relocking guidance conflicts with preserved unlocked item state

**P2 · C for the inconsistency; D for replacement behavior**

**Evidence:** [`LocksForgeEvents` unlocked-lock branch](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), [`LockItem.use/useOn`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockItem.java), [`Lock.from`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Lock.java).

A comment advises an Awareness owner to pick up and replace a lock to relock it. Removed unlocked locks retain `Open=true`, and placement derives the new state from that flag. Replacing it alone therefore preserves the unlocked state. The item's air-use behavior can clear that flag, but the instruction omits that step. Existing owner passthrough behavior is intentional and should not be discarded while fixing the wording.

**Correction:** provide one explicit, discoverable relock action available to an authorized Awareness owner, or document the actual item-closing step. Choose and consistently implement whether ordinary item placement preserves open state or always closes; recommended compatibility default is preservation plus an explicit close gesture. Carry On movement should preserve state regardless of that item-placement choice.

**Acceptance:** owner use of a locked door, unlocked removal/replacement, air-use closing, explicit relock, and nonowner use. Documentation and actual state transitions agree.

### F19 — Configuration and datapack validation can create invalid or partial live state

**P1 · C · Areas: configuration, reload, generation**

**Evidence:** [`LocksConfig`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/config/LocksConfig.java), [`LockTypeRegistry`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LockTypeRegistry.java), [`LockStatsReloadListener`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LockStatsReloadListener.java).

Built-in definition loading clamps some values, but TOML and datapack overrides do not consistently share those validations. Length options described as 1–20 allow zero through their `-1..20` range; override application accepts zero. Datapack lengths and other fields can bypass the original clamps. Malformed JSON is not consistently caught where only I/O errors are handled. Stats are reset and mutated live instead of preparing a complete replacement first.

Generation weights accept negative values, zero totals, and integer overflow. Duplicate cumulative keys can replace choices. Item identifiers and eligible item types need validation. Value/rarity/strength data need explicit finite-number checks. Lists of thresholds currently have representation and duplicate-value pitfalls, including reliance on `Double` rather than accepting ordinary numeric TOML values. Multiple override files targeting one item need defined precedence.

**Correction:** implement typed shared schemas for every source. Resolve sentinels before validating effective values. Recommended constraints: pins 1–20; finite positive strength; wear/durability bounds consistent with documented zero-as-unbreakable or zero-wear policies; nonnegative finite loot values; strictly ordered unique tier thresholds; valid registered lock items; positive weights with checked accumulation. Decide whether zero weight means disabled and filter it deliberately. Parse and validate into an immutable candidate snapshot, then swap atomically. A bad reload retains the last good snapshot and reports resource/file/key context once. Handle an empty generated-lock set by safely skipping generation with a clear diagnostic.

**Acceptance:** malformed JSON, wrong primitive types, missing fields, unknown item, NaN/infinity where parsing allows them, negative/zero/overflowed weights, duplicate thresholds, zero/128 pin count, two overrides for one item, and reload failure midway. No partial registry, crash, or malformed generated lock results.

### F20 — Effective gameplay stats are not synchronized and reload invalidation is incomplete

**P1 · C · Areas: multiplayer configuration, caches**

**Evidence:** [`Locks` config registration](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/Locks.java), [`LocksModEvents`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksModEvents.java), [`LockTypeRegistry`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LockTypeRegistry.java), [`LootValueCalculator`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LootValueCalculator.java). Forge explains the distinction between [COMMON and SERVER configuration](https://docs.minecraftforge.net/en/1.20.1/misc/config/).

COMMON config is not a substitute for server-synchronized rules. Effective stat maps are process-local, while datapacks are authoritative on the server. Client eligibility checks and tooltips can disagree with server picking rules. Registration-time item properties such as maximum durability cannot simply be changed by a server datapack after registration. Config-event handling also resets stats without a complete model of load/reload/unload ordering, potentially discarding datapack overrides. Loot-value cache invalidation covers world lifecycle but not every relevant resource/tag/value reload.

**Correction:** separate registry-time definitions, effective server gameplay rules, and client preferences. Synchronize an immutable rules snapshot and epoch to clients; use it for displayed effective stats and nonauthoritative UI gating. Publish a definition fingerprint at login for properties that require matching installations, with an actionable mismatch error. Rebuild precedence deterministically: shipped definitions → configured definitions/overrides → ordered datapack overrides, documenting which fields are restart-only. Invalidate dependent caches by epoch after successful reload. Never let the client decide whether a server action is authorized.

**Acceptance:** deliberately different client COMMON settings, server-only datapack override, `/reload`, config reload, integrated-server exit/rejoin, and mismatched custom item definitions. The client displays authoritative values or a clear incompatibility message; no stale loot tiers survive a successful reload.

### F21 — Loot valuation presents a rough JSON heuristic without enough uncertainty handling

**P2 · C for approximation semantics; R for worker-thread integration behavior**

**Evidence:** [`LootValueCalculator`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LootValueCalculator.java), [`LocksForgeEvents` cache preparation](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java).

The implementation usefully avoids opening containers or consuming their actual loot RNG; preserve that property. Its estimate nevertheless treats constructs differently from actual loot evaluation: bonus rolls are not modeled through the proper luck context; conditions, quality, and some pool/table functions are omitted; alternatives are averaged rather than respecting ordered conditions; group/sequence and tag expansion semantics are simplified; and stripping a type namespace can interpret a custom type as a vanilla one. Unsupported or recursive data can collapse into zero or partial cached results rather than “unknown.” Integer-form limits and nested functions deserve explicit fixtures.

Fallback evaluation can read resources and query item behavior such as rarity during generation. Modded item callbacks are not guaranteed safe merely because this code is a calculator. Cache preparation may do unnecessary work when lock generation is disabled, and unresolved values need negative caching within the current epoch.

**Correction:** call the result an estimate and attach confidence/status: known estimate, conservative fallback, unsupported, or cycle-limited. Support vanilla constructs with documented approximations; preserve fully namespaced type identifiers. Use recursion/depth/node budgets and deterministic cycle handling. Prepare immutable resource and registry metadata on appropriate threads, then allow pure worker evaluation. Skip preparation when unused. Give packs explicit per-table values/tier overrides and a configurable fallback for unknown data instead of silently treating it as worthless. Do not resolve actual chest loot early to obtain a more accurate number.

**Acceptance:** nested tables, cycles, alternatives with conditions, expanded tags, custom namespace/type, table/pool functions, luck, reload, and unsupported dynamic loot. Estimates are deterministic for a fixed snapshot, bounded in cost, and carry honest uncertainty. Loot contents and RNG remain unchanged.

### F22 — Lootr presence changes all double-chest behavior instead of only Lootr hosts

**P1 · C for global branch; R for supported Lootr variants**

**Evidence:** [`ChestPlacement`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java), [`LocksUtil.createChestLockable`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LocksUtil.java), [`LootValueCalculator`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LootValueCalculator.java).

The code uses global mod presence to decide that double chests should be treated as independent single blocks. Installing Lootr can therefore change coverage for an ordinary vanilla double chest even if that specific host was not converted. Lootr identification and loot-table access also include heuristic implementation-class handling rather than one explicit supported adapter.

**Correction:** classify the actual block entity/host through a versioned adapter, with vanilla fallback for ordinary chests. Resolve physical host coverage and loot ownership separately. Document the current intended global physical-lock behavior when underlying loot is per player; per-player lock progress would be a separate feature, not an incidental fix.

**Acceptance:** vanilla single/double chest in a Lootr installation, converted Lootr containers, different orientations, one converted half if possible, unloaded neighboring half, and two players with separate loot inventories. Neither half gains unintended access or an invisible duplicate lock.

### F23 — Generated-host coverage and placement rules need an explicit contract

**P2 · C for current scope; D for expansion**

**Evidence:** [`ChestPlacement`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java), [`LockChestsFeature`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/worldgen/LockChestsFeature.java), [`LocksUtil`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LocksUtil.java).

Generation focuses on chest-shaped hosts and randomizable containers with a loot table. This is narrower than general modded-container compatibility or the set of manually lockable blocks. Generation paths also do not uniformly use the player's whitelist/volume validator. Independent passes need a shared idempotency rule, and global/thread-local randomness makes reproducibility harder than an explicit worldgen-derived stream.

**Correction:** specify separate policies for manual placement and generated locks. Use a host adapter with known coverage and a generation provenance marker. Support additional container families only with actual host/loot access tests. Keep player-placed containers out of retroactive generation by default. Define whether identical seeds and configuration should yield identical generated lock placement; if yes, use a position/worldgen-derived RNG distinct from secret combination generation. Deduplicate all generation and template passes by authoritative host identity.

**Acceptance:** supported chests, unsupported barrel/mod container, manually placed chest, repeated generation callback, neighboring chunk callback, disabled generation, and pack whitelist changes. The declared host contract matches behavior; unsupported hosts are skipped explicitly rather than half-supported.

### F24 — Protection at capability lookup does not cover cached handlers or already-open menus

**P1 · R · Areas: automation, inventory access**

**Evidence:** [`BaseContainerBlockEntityMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/BaseContainerBlockEntityMixin.java), [`ChestBlockEntityMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/ChestBlockEntityMixin.java), [`AbstractFurnaceBlockEntityMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/AbstractFurnaceBlockEntityMixin.java), [`HopperBlockEntityMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/HopperBlockEntityMixin.java), [`LocksForgeEvents`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java).

Returning an empty item capability while locked protects a new lookup. It does not, by itself, prevent an already-acquired handler from inserting/extracting after relocking, or ensure a cached empty result is refreshed after unlocking. Direct container APIs and mod-specific overrides may bypass these mixins. Similarly, cancelling initial block interaction does not establish that an already-open chest menu stops permitting transactions when another player relocks the host.

**Correction:** use policy-aware handler wrappers whose mutations consult current lock state, with correct capability invalidation/recreation on lifecycle and relevant state transitions. Inspect integration handlers before assuming a base-class injection covers them. Bind protected player menus to the host and revalidate or close them when authorization changes. Preserve legitimate actor-specific access, such as Awareness, without making the automated handler globally available. Use Forge's [capability lifecycle guidance](https://docs.minecraftforge.net/en/1.20.1/datastorage/capabilities/) when designing invalidation.

**Acceptance:** a test consumer caches a handler while unlocked, then the lock closes; repeat starting locked then unlocking. Test hopper pull/push, furnace sides, double chests, an existing player menu, and one real supported mod inventory. Count conservation and access denial must hold at transaction time. Report adapters separately; do not claim universal protection for arbitrary direct mod mutations.

### F25 — Physical protection and redstone behavior are inconsistent across host types

**P1 · C for limited closure logic; R/D for broader protection guarantees**

**Evidence:** [`LocksUtil.closeDoors`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LocksUtil.java), [`LevelMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/LevelMixin.java), [`DoorBlockMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/DoorBlockMixin.java), [`PistonStructureResolverMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/PistonStructureResolverMixin.java), [`ExplosionDamageCalculatorMixin`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/ExplosionDamageCalculatorMixin.java).

The shared closure path handles `DoorBlock`, not every lockable openable host such as trapdoors or fence gates. Suppressing a redstone query is not the same as updating already-powered block state when a lock changes. Multi-block doors and partially selected hosts require exact coverage. The broad `Level` signal interception is also a compatibility surface worth narrowing.

Player break cancellation and finite blast-resistance increases are not complete environmental destruction prevention. Fire, support loss, mob door breaking, piston edge cases, and other mods' direct block changes need individual semantics. The phrase “locked implies closed” also has a deliberate Awareness-owner exception in current interaction behavior.

**Correction:** define supported host adapters with close/open/redstone behavior and canonical multi-block coverage. On a state transition, issue only the necessary host updates and neighbor notifications. Test powered-at-placement and powered-at-relock states. Write down which destructive channels are blocked, resisted, or allowed with cleanup. If stronger protection is desired, add specific server-side checks; do not advertise absolute immunity from arbitrary mods. Preserve intentional owner use and avoid a tick loop that immediately slams the door on an authorized owner.

**Acceptance:** each door half, trapdoors, fence gates, pressure plates/levers, signal already on, signal transitions while locked, piston push/pull, explosion, fire/support removal, and mob interaction. Each outcome matches a documented policy and leaves no stale lock.

### F26 — Multi-block placement validates too little of the protected region

**P1 · C for incomplete selection validation; R for claim integrations**

**Evidence:** [`LockItem.useOn`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockItem.java), [`Selection`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/Selection.java), [`LocksUtil.canLock`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/LocksUtil.java), [`LockableHandler.add`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/capability/LockableHandler.java).

A clicked block or the two free-selection endpoints do not prove every included host is valid and authorized. Interior blocks can fall outside the allowed block policy; simple adjacency by block type is not a complete double-host identity check. The selection stores coordinates without a durable dimension/session/held-stack binding, so carrying a selection through a dimension change can interpret old coordinates in a new world. A failed placement returning PASS can also leak into the block's normal action and produce misleading feedback.

**Correction:** resolve actual supported hosts, then validate all covered blocks for bounds, loaded state, whitelist policy, overlap, distance, and the player's applicable placement/claim permissions. Bind a pending selection to dimension, item identity, creation time, and mode; clear it on relevant changes. Adventure-mode support is intentional in this repository: do not blindly require `mayBuild` and break that feature. Provide a policy hook that can authorize intended adventure placement while respecting server protection integrations. Return a structured success/rejection reason and consume only on success.

**Acceptance:** invalid interior block, neighboring unrelated chest, cross-claim double host, unloaded edge, world border, dimension change between clicks, item swap, adventure mode, and rejected placement. Preview and server result agree on the same validator; no item is lost and no unrelated block action is accidentally triggered.

### F27 — Bounding-box arithmetic and selection previews disagree

**P2 · C · Area: geometry utilities and client preview**

**Evidence:** [`Cuboid6i.volume`, `intersection`, `isLoaded`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/Cuboid6i.java), [`LocksClientForgeEvents` selection preview](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/event/LocksClientForgeEvents.java).

Volume is an `int` product and can overflow for large or corrupt bounds. The preview's endpoint-difference product omits the inclusive block count, so a flat selection can have a displayed/tested volume of zero even when it exceeds the allowed volume. `intersection` constructs a normalized box even for disjoint inputs, producing a gap-shaped box instead of an empty intersection unless the caller has already checked. Upper-exclusive versus inclusive bounds also need consistent use in loaded-area checks; not every utility concern is proven reachable in normal play.

**Correction:** document the box convention, calculate extents and products with checked `long` arithmetic, and reject unreasonable per-axis/chunk spans before iteration. Return an explicit empty intersection for disjoint boxes or enforce an unambiguous checked API. Share one block-count/placement validator with the preview. Validate serialized geometry, including dimension height and origin/anchor consistency; missing tags should not silently create a valid origin record.

**Acceptance:** one block, flat 2D selection, boundary volume, negative coordinates, disjoint intersection, chunk-edge box, reversed endpoints, and extreme serialized bounds. No overflow bypasses a limit or triggers an unbounded traversal.

### F28 — Stackable damageable picks need complete inventory and repair invariants

**P1 · R, with source-confirmed unconditional stack limit**

**Evidence:** [`LockPickItem.getMaxStackSize`, `damagePick`, `isBookEnchantable`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockPickItem.java), [`LockPickWearPolicy`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/container/LockPickWearPolicy.java).

Keeping pristine picks stackable is an intentional recent feature. The override also reports a stack size of 64 for damaged picks, while wear handling assumes the remainder of a split stack is pristine. Vanilla avoids some damaged-item merges, but automation and other mod menus may not. A multi-count damaged stack can therefore enter a path that resets remainder damage. The anvil guard is specific to book enchanting; it does not establish correct behavior for pick-to-pick combining, grindstone operations, other repair menus, or Mending.

**Correction:** define a canonical invariant: a pristine compatible stack may contain up to 64 picks, while an independently worn pick is a singleton. Enforce it at the item limit and every custom mutation boundary. Decide whether pristine enchanted picks may stack; preserve the existing intended behavior if possible, but prevent one paid enchantment/repair operation from benefiting an entire stack accidentally. Validate actual vanilla and Forge menu behavior before adding narrowly targeted hooks. Handle malformed legacy multi-count damaged stacks by preserving their aggregate condition or quarantining for safe normalization, not by free healing.

**Acceptance:** full/partial inventory, offhand, creative, Unbreaking, last durability point, replacement selection, stack of pristine enchanted picks, forced multi-count damaged input, anvil book and pick combining, grindstone, smithing, Mending, and a capability transfer. Exactly one active pick takes wear and no item or enchantment is duplicated. Keep the existing tested deterministic-wear behavior and unbreakable-pick option.

### F29 — Smithing upgrades can preserve obsolete tier-derived NBT

**P1 · R · Area: item upgrades**

**Evidence:** [`netherite_lock.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/data/locks/recipes/netherite_lock.json), [`netherite_lock_pick.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/data/locks/recipes/netherite_lock_pick.json), [`LockItem.getOrSetLength`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockItem.java), [`LockPickItem`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockPickItem.java).

The recipes use smithing transformation while the items cache tier-related values in NBT. Validate Minecraft 1.20.1's resulting stack carefully: preserving a diamond lock's initialized `Length` can make the netherite output retain diamond pin count instead of taking its new tier's default. Legacy pick strength overrides create a similar distinction between a deliberate per-item override and an obsolete cached tier value. This needs a real smithing transaction; recipe JSON alone does not establish all output NBT behavior.

**Correction:** define which properties are intrinsic identity/customization and which are derived from the item tier. Preserve credential, owner, custom name, compatible enchantments, and deliberately supported overrides. Recompute or remove stale derived values through a supported recipe/output hook. For pick damage, choose and document whether remaining durability fraction or absolute damage is preserved. Do not blindly strip all NBT.

**Acceptance:** initialized and fresh diamond bases, custom names, owner, copied key, enchantments, damaged pick, custom stat overrides, and shift interaction with stacked pristine picks. The upgraded item has intended netherite mechanics and retains its legitimate identity/customization.

### F30 — Shock mitigation is evaluated after the attempted pick may have been replaced

**P2 · C for ordering and ignored damage result; D for trigger semantics**

**Evidence:** [`LockPickingContainer.tryPin`, `wearPick`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/container/LockPickingContainer.java), [`ShockingHelper.tryShock`, `getGroundedLevel`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/util/ShockingHelper.java).

Wear can break a pick and auto-equip another before shock mitigation reads the current hands. Grounded on the pick that made the attempt can disappear from the calculation, or a replacement can supply protection it did not have during the attempt. `tryShock` does not use the boolean result of `player.hurt`, so its return value/effects can describe successful damage even when another system rejected it. Pick-break and wrong-pin triggers are mutually exclusive in the caller; enabling wrong-pin shock while disabling pick-break shock can suppress shock on a wrong pin that happens to break the tool.

**Correction:** capture an immutable attempt context before consuming/replacing the pick, including relevant enchantments. Define whether Grounded is protection from the attempted tool or from equipment at damage time; recommended behavior for this sequence is attempted-tool protection. Distinguish “trigger considered,” “effect emitted,” and “damage applied.” Define cooldown behavior on cancelled damage and combine enabled triggers into one decision so there is no accidental gap or double hit. Revalidate enchantment/config epochs during long-lived sessions.

**Acceptance:** Grounded tool breaks with unenchanted replacement; inverse case; both hands; cancelled damage; each trigger-toggle combination; cooldown; and itemless picking. At most one intended shock occurs per action and feedback matches the chosen policy.

### F31 — Auto Pick gives repeated free rerolls through menu reopening

**P2 · C for repeated roll; D for balance**

**Evidence:** [`LocksForgeEvents` Auto Pick branch](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), [`AutoPickEnchantment`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/enchantment/AutoPickEnchantment.java).

The chance is rolled on eligible interaction/menu opening with no persistent attempt window or cost. Repeatedly reopening can make a small nominal chance approach certainty. For a 30% roll, ten independent tries yield `1 - 0.7^10 ≈ 97.2%` chance of at least one success. Auto Pick is currently an enchantment read from the lock stack; changing it to a pick enchantment would be a separate balance redesign.

**Correction:** decide the intended benefit. Recommended conservative option: one roll per player/lock revision within a documented cooldown, with bounded persisted or expiring state as appropriate. Another option is one roll after a meaningful paid attempt. Keep retries from becoming a zero-cost substitute for the entire minigame while preserving the enchantment's intended usefulness.

**Acceptance:** opening/closing rapidly, reconnecting, two players, rekey/relock, and cooldown expiry. The rule is visible in the enchantment description and cannot be reset by a trivial client action.

### F32 — Copper mechanisms have no standalone recipe path without a copper-nugget provider

**P1 · C for an installation without that external tag provider**

**Evidence:** [`copper_lock_mechanism.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/data/locks/recipes/copper_lock_mechanism.json), [item registration](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LocksItems.java), built-in material tags/recipes.

The mechanism requires `forge:nuggets/copper`. Vanilla copper has no nugget item, and this repository does not supply a copper nugget or an alternate mechanism recipe for an empty nugget tag. A standalone installation can therefore lose the copper crafting path even though copper is a built-in tier.

**Correction:** provide a conditional fallback recipe using obtainable vanilla materials, with a deliberate cost equivalent to the intended progression. Use the nugget recipe when an external provider exists. Adding a new native nugget is possible but expands registry/assets/migration work unnecessarily if a conditional ingot recipe satisfies the design.

**Acceptance:** a clean Forge + Locks installation crafts every advertised built-in tier; a pack with copper nuggets gets the intended normal recipe; exactly the chosen recipe paths appear in the recipe viewer, with no duplicate or exploitative conversion.

### F33 — Independent steel-form fallback does not ensure a complete crafting economy

**P1 · C for recipe conditions; R for individual external providers**

**Evidence:** [`NativeSteelPolicy`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/steel/NativeSteelPolicy.java), [`NativeSteelState`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/steel/NativeSteelState.java), [`steel_nugget.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/data/locks/recipes/steel_nugget.json), [`steel_ingot_from_nuggets.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/data/locks/recipes/steel_ingot_from_nuggets.json), steel-dependent recipes.

AUTO decides ingot, nugget, and ore fallback independently. With external ingots but no external nuggets, it can allow conversion to native nuggets while disabling native ingot recombination; whether the reverse works now depends on the external mod accepting those nuggets. The inverse provider combination has a similar asymmetry. Under EXTERNAL_ONLY, an ingot provider alone can make “steel available” while recipes still require missing nuggets, and fallback higher-tier recipes may be disabled. Existing native ore also needs a usable fate when a pack later adds an external provider and native production recipes become inactive. Tag membership establishes that an item exists, not that the required conversion path is obtainable.

**Correction:** model crafting reachability separately from material presence. Validate both ingot and nugget requirements for dependent mechanisms. Preserve safe conversion/recovery for existing native materials. Where output must be a particular external ingot, require an explicit pack-selected provider or an actual supported conversion; do not choose an arbitrary tag member and create material multiplication. Keep AUTO, FORCE_NATIVE, and EXTERNAL_ONLY semantics transparent in diagnostics.

**Acceptance:** all combinations of no/ingot-only/nugget-only/ore-only/complete external providers, both mode changes, provider added/removed on an existing world, and nine-to-one round trips. Every enabled recipe is obtainable under its declared prerequisites and no conversion loop increases material value.

### F34 — Loot injection loses the target namespace and uses collision-prone pool names

**P2 · C for lookup construction; R for pool collision/first-load effects**

**Evidence:** [`LocksForgeEvents.onLootTableLoad`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), `src/main/resources/data/locks/loot_tables/inject/`, injection config in [`LocksServerConfig`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/config/LocksServerConfig.java).

Configurable target prefixes are broader than the actual resource lookup, which constructs an injection location from the target path without retaining its namespace. Adding a mod namespace to configuration does not automatically provide an injection resource for every table in it. Generic pool names such as `main`/`pool1` also risk collision with existing or other injected pools. First-load ordering of configuration and loot loading deserves a dedicated check rather than assuming reload behavior proves startup behavior.

**Correction:** define explicit target-to-injection mappings or use an appropriate Forge global loot modifier for the intended broad behavior. Preserve namespaces, use unique Locks-owned pool identifiers, and make repeated application idempotent. Document whether unmatched tables are skipped or use a generic fallback. Validate config availability at initial resource load.

**Acceptance:** vanilla target, same-path tables in two namespaces, mod target with no matching injection resource, another mod's pool names, initial server startup, and repeated `/reload`. No duplicate rewards, collision exception, or misleading “prefix enables everything” documentation.

### F35 — Every block-type update schedules lock cleanup before checking relevance

**P2 · C for broad scheduling and cleanup ordering; R for measured performance impact**

**Evidence:** [`ServerLevelMixin.sendBlockUpdated`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/mixin/ServerLevelMixin.java).

Every block-type change queues a task before establishing that a lock exists nearby. The task rereads the world and checks generic lockability rather than whether the original host identity was replaced. Replacing a container with another lockable block can leave a stale record, while an invalid block anywhere in a multi-block region removes the whole lock. The code creates a dropped item from the record's stack before successful authoritative removal, and it passes the mutable stack rather than a defensive copy.

**Correction:** first check an already-loaded local lock index without loading chunks. Capture the expected record identity/revision and host change, deduplicate cleanup per record, and revalidate at execution. Distinguish structural host removal from harmless state changes or intended host conversion. Commit removal/tombstone before producing exactly one copied drop, with a defined no-drop policy where appropriate. Avoid world reads that can load a chunk after it has unloaded.

**Acceptance:** large unrelated block update batch, lock host replaced by another lockable block, two blocks of one host removed in a tick, chunk unload before task execution, and repeated callbacks. No redundant drops, stale protection, or work proportional to all world updates when no locks are present. Profile before assigning a specific performance improvement percentage.

### F36 — Structure respawn clears unrelated locks across the whole structure bounds

**P1 · C for broad deletion; R for exact external respawn footprint**

**Evidence:** [`RespawningStructuresCompat.relock`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java).

The integration removes every loaded lock intersecting the structure bounding box, then regenerates chest locks. It does not distinguish generated locks from player-placed door/area locks or know which blocks the external operation actually replaced. It only discovers records in the loaded index. A bounding box is not necessarily the precise successful respawn footprint, and new random locks can invalidate previously useful keys.

**Correction:** use a verified completion/changed-host signal from the supported external API and persisted lock provenance. Reset only generated records whose hosts were replaced, unless the server explicitly opts into a broader destructive reset. Reconcile unloaded records through the authoritative store rather than assuming the loaded index is complete. Process large regions in bounded jobs and define key/combination reset policy separately from host cleanup.

**Acceptance:** player door inside bounds, partial/cancelled respawn where the API permits it, unloaded portion, repeated respawn, double chest, and a key to an unaffected player lock. Unchanged player property survives; changed generated hosts get one intended lock.

### F37 — Client registry work runs directly in the parallel setup event

**P2 · C for unsafe registration pattern; R for observable race**

**Evidence:** [`LocksClientModEvents.onSetup`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/event/LocksClientModEvents.java), [`LocksScreens`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/init/LocksScreens.java), [`LocksItemModelsProperties`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/init/LocksItemModelsProperties.java). Official Forge guidance identifies both [item-property registration](https://docs.minecraftforge.net/en/1.20.1/resources/client/models/itemproperties/) and [menu-screen registration](https://docs.minecraftforge.net/en/1.20.1/gui/screens/) as work requiring `enqueueWork` because the target registries are not thread-safe.

**Correction:** enqueue those registrations from client setup, preserving client-only loading. Review nearby registration code for the same lifecycle rule, especially custom serializers, without moving already-safe registry event operations arbitrarily.

**Acceptance:** production client startup alone and in a modpack with parallel setup; all menu factories and pick model predicates exist when first used. A dedicated server never initializes client classes. This is a small lifecycle fix and does not justify a large new test framework.

### F38 — Picking UI scaling, input, and render-state handling need refinement

**P2 · C for fixed geometry/input implementation; R for particular display/render interactions**

**Evidence:** [`LockPickingScreen`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/gui/LockPickingScreen.java), [`LocksClientForgeEvents`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/client/event/LocksClientForgeEvents.java), sprite/action classes under `client/gui/sprite/`.

The picking screen assumes fixed scaling even though configuration permits up to 20 pins; the resulting long layout and handle can exceed the available scaled viewport. The main width does not fully communicate the handle's occupied extent. The UI lacks direct pin selection/narrated state and clear live key-binding prompts. Raw key-value comparisons need testing with mouse-bound and scancode inputs. Handled keys still falling through to superclass behavior, and release events during frozen animation, can create binding conflicts or lingering movement.

Client rendering should explicitly restore state it changes. Selection rendering changes depth behavior, and shape caching needs invalidation for host/neighbor-dependent shapes rather than only a coarse identity hash. World lock rendering and Curios targeting also perform broader loaded-record scans than the local operation requires.

**Correction:** use available GUI dimensions to fit the complete interaction area; clamp and center it. Add mouse and keyboard parity, current binding labels, a pending-response state from F03, and narrated outcomes. Always clear held input on release/focus loss/close, even during animations. Bound pose/render-state scopes and cache by the actual dependencies of host geometry. Use spatial candidate selection and cheap distance/frustum culling before expensive shape work; profile before building a more elaborate index.

**Acceptance:** 1, 5, 14, and 20 pins; small window and high GUI scale; long translations; keyboard, mouse-bound actions, focus loss, reduced motion, and a chunk with many locks. The entire UI remains usable, inputs stop reliably, and selection rendering does not disturb later rendering.

### F39 — Custom item definitions are not a complete user-facing extension contract

**P2 · C/D · Areas: registration, datapacks, creative tab**

**Evidence:** [`LockTypeRegistry.scanDirectory`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LockTypeRegistry.java), [`LocksItems`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LocksItems.java), [`LocksCreativeTabs`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LocksCreativeTabs.java), [`LocksTagHelper`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/init/LocksTagHelper.java).

Configuration-defined items can be registered, but the creative tab enumerates built-in tiers and the rest of the model/name/recipe contract is not generated automatically. Invalid names or collisions with built-in item IDs need preflight checks before deferred registration. Directory enumeration should be sorted for a reproducible definition manifest. Tagged third-party items can take generic stat fallbacks and emit repeated warnings; accepting a pick tag does not automatically provide a coherent durability/enchantment model. Non-damageable third-party picks may intentionally be unbreakable, so do not label that supported option a bug without policy context.

**Correction:** validate the complete custom-definition namespace before registering anything, including collisions between locks, picks, and fixed items. Expose valid registered definitions in the creative tab deterministically. Document required resource-pack assets, recipe/tag files, and restart requirements; provide a small complete example. Add an explicit adapter/override registry for tagged third-party items, with one-time diagnostics for missing stats. Synchronize definition fingerprints as in F20.

**Acceptance:** valid custom lock/pick, missing assets, invalid filename, duplicate reserved ID, client/server definition mismatch, and a tagged third-party item without a definition. Failures are actionable and do not produce partial registries or log spam.

### F40 — Metadata and several descriptions contradict the fork or current mechanics

**P2 · C · Areas: documentation, localization, packaging**

**Evidence:** [`mods.toml`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/META-INF/mods.toml), [`gradle.properties`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/gradle.properties), [`en_us.json`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/resources/assets/locks/lang/en_us.json), [`README`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/README.md), [`KNOWN_ISSUES`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/KNOWN_ISSUES.md), [`CLAUDE`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/CLAUDE.md), implementation specs and changelog.

Issue/source metadata still points at the original upstream in places rather than this maintained fork. Keep original author/license attribution, but route current support to the repository that accepts these fixes. The configured Minecraft and Forge ranges are broader than the specific compiled/tested target; they should express verified compatibility, not an assumed minor-version promise.

Some enchantment text describes older random-break or strength-reduction behavior while the current code uses deterministic wear, pin-length/gating rules, and changed break handling. Review Sturdy, Finesse, and Last Catch especially. Shock death-message wording assumes a narrower cause than configurable unauthorized-interaction damage permits. Picking success and key-turn sound/wording also deserve consistency checks. “Locked implies closed,” relock instructions, compatibility promises, and older not-yet-run QA notes need reconciliation with actual behavior and the fixes in this document.

**Correction:** create a concise mechanics matrix sourced from the current policies, then update all public prose, lang keys, tooltips, QA checklists, and agent instructions from it. Mark historical specs as historical. Narrow or verify compatibility ranges. Do not remove original attribution or change the license as part of metadata cleanup.

**Acceptance:** public descriptions correctly identify the maintained fork, supported runtime, default gestures, durability model, enchantment effects, and optional integrations. Existing localized keys remain stable where possible. Simple wording fixes need review, not invented unit tests.

### F41 — Random 32-bit credentials can accidentally make unrelated keys interchangeable

**P2 · C for collision space; D for migration scope**

**Evidence:** [`LockingItem.getOrSetId`, `readId`, `hasId`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/src/main/java/melonslise/locks/common/item/LockingItem.java), all credential comparisons.

New credentials use an unconstrained random Java `int`. Intentional key copying and accidental collision are indistinguishable. Assuming independent uniform draws, 10,000 independently created credentials have approximately a **1.16%** chance of at least one collision: `1 - exp(-n(n-1)/(2 × 2^32))`. This is separate from the record-ID collision in F07 and the predictable combination in F01. Typed NBT checks also need tightening: mere presence of `Id` does not guarantee an integer; reading a wrong-typed value can collapse to a default.

**Correction:** use a much larger credential identifier for newly created items, preferably UUID-sized, with explicit typed serialization and a legacy credential variant. Preserve intended copied-key relationships. Legacy equal integers cannot safely be split automatically because the system cannot tell deliberate sharing from accidental collision; provide rekey tooling for those records. Do not expose raw credentials in ordinary diagnostics or accept a client assertion of one as proof of possession.

**Acceptance:** legacy keys continue matching legacy locks, new credential round trips preserve type and value, malformed ID types do not become credential zero, key copies remain equivalent, and record migration does not accidentally rotate credentials. Include a rekey path for users who need to separate a legacy collision.

## 4. Preserve these intentional mechanics while fixing defects

### Built-in numeric baseline

These are shipped definition values, before configuration, per-item data, or enchantments. They are a regression baseline, not proposed rebalancing. Sources: `src/main/resources/data/locks/lock_types/` and `lockpick_types/`.

| Tier | Lock pins | Lock wear per ordinary miss | Lock blast resistance value | Pick strength | Pick durability |
|---|---:|---:|---:|---:|---:|
| Wood | 5 | 1 | 4 | 0.20 | 32 |
| Copper | 6 | 2 | 8 | 0.28 | 48 |
| Iron | 7 | 3 | 12 | 0.35 | 96 |
| Steel | 9 | 6 | 20 | 0.70 | 192 |
| Gold | 6 | 2 | 6 | 0.25 | 40 |
| Diamond | 11 | 12 | 100 | 0.85 | 384 |
| Netherite | 14 | 24 | 200 | 0.95 | 768 |

Gold is not simply the next strength step after steel: its low strength and high enchantability are an intentional specialization. Netherite definitions are fire resistant. Blast-resistance numbers should not be described as absolute destruction immunity.

### Behavioral baseline

| Mechanic | Current intended behavior to preserve unless explicitly redesigned |
|---|---|
| Ordinary correct pin | Advances progress without pick wear. |
| Ordinary wrong pin with surviving pick | Costs deterministic durability and retains solved progress. |
| Actual pick break | Resets progress; replacement picks may be selected. Break determination respects the actual item damage result. |
| Itemless mode | Optional; wrong pin resets progress, with no invented pick wear, break event, or replacement search. |
| Finesse/Sturdy/near miss | Modify deterministic wear; the ordinary wear floor is one. They are not the former random pick-deletion mechanic. |
| Last Catch | Can save durability; it does not randomly break a pick. |
| Unbreakable option | Zero-durability/non-damageable integration picks and the configured netherite exception require deliberate support. |
| Pristine pick stacking | Convenience feature to retain while repairing damaged-stack and external-menu invariants. |
| Awareness owner use | Actor-specific owner access is intentional; a universal “locked implies nobody can open” rewrite would remove a feature. |
| Key copying | Consumes a blank and preserves the source, including legitimate NBT. |
| Carry On | Moving a lock should preserve its credential, enchantments, and state; relocation is not rekeying or relocking. |
| Loot estimation | Must not open chests early, consume their actual loot RNG, or alter loot outcomes. |
| Optional mods | Absence must not cause classloading failure; presence must not imply an adapter is compiled and verified. |

Do not use old implementation specs as authority over these current policy classes without checking the code and release history.

## 5. Proposed reliability design

This is a target decomposition, not a requirement to replace the entire codebase before shipping any fixes. Introduce small seams behind existing entry points and migrate consumers incrementally.

### 5.1 Separate five concepts currently coupled together

| Concept | Proposed representation | Key invariant |
|---|---|---|
| World record identity | UUID `recordId` | Identifies one physical lock record through updates; never used as a key credential or combination seed. |
| Key credential | Typed `LegacyIntCredential` or new UUID credential | Shared deliberately by keys/locks; checked only against eligible server-owned items or explicit access policy. |
| Secret combination | Server-only immutable permutation | Independent entropy; persisted; absent from client snapshots and ordinary diagnostics. |
| Mutable state | Versioned record snapshot | Locked state, host geometry, item data, access policy, and provenance change atomically under one owner. |
| Picking session | Session nonce + target record/revision + player + menu | Grants permission to attempt against one current target, not a durable capability to mutate arbitrary future state. |

### 5.2 Small service boundaries

The following names are proposals. Existing pure classes such as `LockPickingPolicy`, `LockPickWearPolicy`, and `NativeSteelPolicy` should remain useful.

| Proposed component | Responsibility | Existing callers to adapt first |
|---|---|---|
| `LockTargetResolver` | Resolve clicked block/model, canonical host group, exact record, and loaded-state status. | `LocksForgeEvents`, `LockItem`, `CuriosHelper`, admin commands |
| `LockAccessService` | Evaluate action + actor + credential/equipment + server policy; return a structured decision. | Player interactions, removal, Carry On, automation wrappers |
| `LockMutationService` | Validate expected revision and commit place/unlock/relock/remove/rekey/move exactly once. | `LockableHandler`, picking completion, cleanup, compatibility callbacks |
| `LockRepository` | Authoritative records, revisions, chunk membership, tombstones, migration/recovery. | Chunk storage, generation commits, structure placement, transfer restore |
| `PickingSessionService` | Session lifecycle, request deduplication, current target validation, authoritative results. | Picking container and packets |
| `LockRulesSnapshot` | Immutable effective rules, definition hash, epoch, validation diagnostics. | Config reload, client sync, eligibility, loot estimates |
| `LockHostAdapter` / integration adapters | Host shape/coverage and optional-mod operations with declared support. | Vanilla doors/containers, Lootr, Carry On, respawn integration |
| `LockRenderView` | Minimal nonsecret client state, interpolated animation, safe host lookup. | Client packets, render/HUD, picking UI |

Avoid a single enormous “manager” or a generic event framework with no immediate consumer. First route one complete action, such as explicit relock, through resolve → authorize → mutate → publish. Then move the other paths without changing their intended behavior.

### 5.3 Action policy should be explicit

The table below is the recommended direction, with pack compatibility options where behavior changes. It is not a statement that all columns already exist.

| Action | Required decision | Typical successful result | Important exception |
|---|---|---|---|
| Open/use protected host | Actor currently authorized, or record unlocked | Allow host interaction | Awareness/credential access may be actor-specific without globally unlocking. |
| Toggle lock | Valid matching credential, owner permission, or operator action | Atomic locked-state transition | Ordinary equipped-ring use should not accidentally become toggle spam. |
| Remove lock | Explicit removal gesture plus removal authorization | One record removed, one intended item returned | Failed/cancelled removal returns no item and preserves the record. |
| Attempt pin | Valid live session, target revision, tool/mode, cooldown | One progress/wear transaction | Session state never substitutes for target existence. |
| Automate inventory | Current policy permits automation | Handler mutation allowed | Actor-specific owner access does not authorize anonymous automation. |
| Carry host | Pickup policy and supported complete host group | Durable transfer prepared and committed | No partial region move without a tested group adapter. |
| Destroy host | Channel-specific protection policy | Prevent, resist, or clean up | Environmental behavior must be documented per channel. |
| Admin recovery | Command permission and explicit record/region | Bounded diagnostic or mutation operation | Normal output does not disclose combinations or credential secrets. |

Represent denials as stable reason codes with localized player messages. Examples: `TARGET_CHANGED`, `OUT_OF_REACH`, `HOST_UNLOADED`, `CLAIM_DENIED`, `WRONG_CREDENTIAL`, `TOOL_INELIGIBLE`, `TRANSFER_PENDING`. Diagnostic detail belongs in operator output, not raw exception text shown to players.

### 5.4 Persistent schema and migration

An illustrative new server record contains:

```text
schemaVersion
recordId: UUID
revision: long
state: active | pending_transfer | removed
sourceDimension
hostAnchor + hostAdapterId + validated covered bounds/positions
credential: { kind, value }
combination: server-only permutation
locked
lockItemSnapshot: normalized singleton item data
provenance: player | generated | template | migrated_unknown
optional owner/accessPolicy
optional transferId / migrationAlias
```

This is a field checklist, not a final NBT encoding or a new network payload. Keep derived render data out of persistent authority where it can be recomputed. Preserve unknown item NBT needed by other mods, while excluding secrets from client projections.

**Required migration properties:**

1. Back up world data before enabling the new persistent schema; provide a dry-run diagnostic of loaded records and clearly label its coverage. A migration tool that does not visit all chunks must not claim all records were scanned.
2. Parse old records with typed, bounded validators. Preserve valid credentials, owner data, item NBT, and locked state. Decide and document F01's legacy combination reroll separately.
3. Assign record identities consistently across old replicated copies. Do not simply generate a fresh UUID independently in each chunk; that creates duplicates. Use a migration journal keyed by dimension and a carefully validated legacy identity/host fingerprint, with collision detection when one old ID refers to different physical records.
4. Preserve an alias sufficient to reconcile unloaded legacy copies later. Tombstones must also reject those aliases so deletion cannot resurrect an old chunk payload.
5. Pick an authoritative store strategy whose durability order is explicit. An in-memory `SavedData.setDirty` call is not a multi-file crash transaction. Use recoverable revisions/journal records and idempotent replay, or another documented approach that remains correct when chunk and level files are written in different orders.
6. Quarantine malformed/conflicting records with enough original payload for recovery. Do not silently “repair” an invalid credential to zero, delete it, or unlock it without an administrator-visible record.
7. Make migration and recovery idempotent. Repeat startup, callback, and chunk loading without creating a new identity each time.
8. Define rollback honestly. Once new-schema mutations occur, an old mod version may not understand them. Offer backup-based rollback or a tested export conversion; do not promise arbitrary downgrade compatibility.

**Transfer durability invariant:** exactly one system owns a usable record at a time: world store, pending transfer, or recovery quarantine. A destination retry may consult an existing committed transfer result, but may not create another item/record. Copying a payload is not committing a move.

### 5.5 Thread ownership rules

- Live world record mutation, player inventory mutation, authorization, packet effects, and authoritative saved-data updates run on the server's owning thread.
- Worker worldgen code may inspect its supported local generation context and create immutable proposals. It does not call arbitrary loaded-world capability registration or global mutation as a fallback.
- Queued work captures immutable data and a lifecycle token; it revalidates that the relevant chunk/world is still the intended one when executed.
- Save/read views are immutable snapshots or are created under the same owner-thread guarantee. A concurrent map does not make mutable values or multi-record transactions safe.
- Shutdown stops accepting new proposals and resolves or durably preserves pending work. “Server reference missing” is not permission to execute live-world code on any thread.
- Reconciliation is bounded by a per-tick budget and uses already-loaded chunks for normal operations. Explicit operator scans may load chunks under separately visible limits.

### 5.6 Picking protocol and transaction contract

Suggested request fields: `menuId`, `sessionNonce`, `sequence`, `pinIndex`. Bind record ID, revision, dimension, mode, and hand on the server when opening the menu rather than accepting a new target supplied on every attempt.

Suggested result fields: the same session/sequence identity, attempted pin, result enum, authoritative progress, terminal state, and any nonsecret wear feedback needed by the UI. A full combination must never be included. Returning the next correct pin as “helpful state” would recreate F01 through another route.

Process an attempt in this order:

1. Reject wrong direction/invalid framing and bound decoding.
2. Resolve player and session on the server thread.
3. Validate exact session, sequence, current target/revision, player state, tool, and timing.
4. Snapshot relevant tool/enchantment context.
5. Compute the outcome and inventory mutation once.
6. Commit progress or final unlock with the expected revision; make duplicates replay the same outcome without another mutation.
7. Send the authoritative result; invalidate other stale sessions and publish state changes.

Use a bounded attempt rate independent of client animation. Select the rate to preserve the intended interaction cadence and accessibility; do not rely on the UI's animation timer as an antispam control. Bump protocol `3` to a new exact-match value after the wire change and verify both old-client/new-server and new-client/old-server rejection messages. Forge's [SimpleImpl guidance](https://docs.minecraftforge.net/en/1.20.1/networking/simpleimpl/) is the relevant framework reference; confirm exact APIs against the locked 1.20.1 dependencies.

## 6. Worthwhile enhancements

These are proposed features, not preexisting bugs or promises of compatibility with untested mods. Reliability prerequisites are listed so a coding agent can build a bounded first version.

### E01 — Coordinate-based operator commands and recovery tools

**Priority: P1 enhancement · Prerequisites: F06/F07 identity and F26 targeting, or a deliberately loaded-only initial implementation.**

This directly addresses [open issue #13](https://github.com/otectus/locks-reforged/issues/13). Add Brigadier commands for inspecting, locking, unlocking, and removing a record at coordinates, with an explicit dimension form. Suggested shape:

```text
/locks inspect <pos>
/locks in <dimension> inspect <pos>
/locks in <dimension> set <pos> locked|unlocked
/locks in <dimension> remove <pos> drop|discard
/locks diagnose loaded
/locks recovery list
/locks recovery retry <recoveryId>
```

Finalize syntax against existing conventions before implementation. Default mutation permission: operator level 2 or the server's supported permission hook; ordinary players do not gain remote unlocking. If multiple records overlap a target in a legacy world, list stable record IDs and require disambiguation. Do not force-load arbitrary areas during ordinary inspection. A later bounded scan can expose `loaded-only` versus explicit chunk-load behavior and progress/cancellation.

**Acceptance:** console, command block under server policy, operator player, denied ordinary player, unloaded target, invalid dimension, multiple records, recovery retry, and exact affected-count output. Inspect shows state, host, provenance, revision, and recovery status but no secret combination.

### E02 — Rekeying and a small locksmith workbench

**Priority: P2 · Prerequisites: F13–F15 and F41.**

Add a controlled way to retire a lost key without replacing a decorative/enhanced lock. First version can be a command or recipe-backed interaction for a removed lock; a workbench GUI can follow. Require the lock plus a valid existing credential or an explicit operator recovery action, consume the chosen blank/material, issue a new credential, and invalidate previous keys for that lock. Preserve enchantments, owner, name, and physical state. Rekeying one member of a keyed group should split that member intentionally; group rekey is a separate explicit action.

**Acceptance:** old key stops matching, new copies match, cancelled operation consumes nothing, stale sessions close, and a key-ring reference updates only if the player actually receives the new key. No global world scan is required to revoke a single lock's old credential.

### E03 — Key-ring organization and nonsecret labels

**Priority: P2 · Prerequisites: F13/F14.**

Add names/colors, sort by label, search, and a “matches targeted lock” indicator. Keep an optional local note such as “Workshop” distinct from a credential. Show how many valid keys are stored and identify malformed/recoverable contents without deleting them. Do not reveal every protected location that shares a credential or publish secret IDs to ordinary observers.

**First version:** rename/color plus stable sorting and targeted-match feedback; defer automatic global location tracking. **Acceptance:** contents conserved through sort/search, duplicate credentials handled intentionally, localization works, and labels survive moves/reconnects.

### E04 — Explicit access modes and optional trusted groups

**Priority: P2 · Prerequisites: F17 and a central access service.**

Offer clearly named policies such as `key toggles globally`, `key permits personal use`, and `owner use allowed`, preserving the legacy option. Later, allow an owner-managed trusted-player list or a verified team adapter. Separate permission to use, relock, remove, and rekey; a guest who may open a chest should not automatically take its lock.

**First version:** documented per-server gesture/access mode with no new social data model. **Acceptance:** two players see consistent global state, guest permissions do not escalate, anonymous automation remains governed separately, and offline-name changes do not change UUID-based ownership.

### E05 — Optional auto-relock with clear pending state

**Priority: P2 · Prerequisites: F04/F06/F24/F25.**

Allow a lock to relock after a configured delay or after a supported door closes. Default off for compatibility. Define what happens while a container menu is open, a doorway is occupied, or a block is being carried. Recommended first version: defer relock while an authorized protected menu is actively open, then use a short grace period; never silently close an unrelated screen or trap a player through an untested host adapter.

Persist an expiry policy across unloading and restart, and choose game-time versus wall-time explicitly. **Acceptance:** unload/reload, server restart, two users, open menu, owner passage, and pending transfer. Relock happens once and the HUD explains the pending timer.

### E06 — Accessible and teachable picking

**Priority: P2 · Prerequisites: F03/F38.**

Provide direct pin selection, remappable actions, narration of selected pin and result, a high-contrast palette, reduced motion, and textual equivalents of audio feedback. A short first-use instruction should show the user's actual bindings. Keep accessibility input changes independent from optional difficulty assists.

**First version:** mouse/keyboard parity, proper scaling, current binding labels, and narrated status. Optional relaxed timing or additional hints belong to server-controlled rules where they affect multiplayer difficulty. **Acceptance:** complete a lock without relying solely on sound or color, with a small viewport and keyboard-only input.

### E07 — Practice lock and honest difficulty feedback

**Priority: P3 · Prerequisites: F01/F03/F19.**

Add a reusable practice object or tutorial mode that uses the same picking logic but grants no loot, progression reward, or normal-world unlock. Let players learn wear, near misses, and tool replacement with optional explanations. In ordinary tooltips, expose pin count, effective wear, and tool eligibility as configured; do not claim a precise success probability for a player-driven puzzle.

**Acceptance:** practice actions cannot trigger real locks or farm future skill integrations; moving from practice to a real session does not retain target/session authority. Explanations match the actual deterministic-wear model.

### E08 — Bounded tamper history and owner feedback

**Priority: P3 · Prerequisites: mutation service and F30.**

Optionally record a small ring buffer of failed attempts, unauthorized interaction, and state changes. Default retention and size limits prevent unbounded world data. Owners can inspect a physical “tampered” indicator without necessarily learning an intruder's identity; detailed actor identity can remain an operator-only server setting. Rate-limit repeated failed interactions into summarized events.

**First version:** last-tampered time/counter and operator diagnostic, default off. **Acceptance:** spam does not grow records indefinitely, chunk migration preserves the bounded history, and normal clients do not receive unnecessary player identifiers.

### E09 — Data-driven dungeon lock profiles

**Priority: P2 · Prerequisites: F19–F23/F36.**

Let packs select generation by dimension, biome/structure tag, loot-table identifier, host adapter, tier weights, and enchantment policy. Add explicit loot-value overrides and fallback confidence behavior. Keep profile evaluation pure and deterministic for a fixed rules snapshot. Provide a preview/diagnostic explaining why a particular generated lock was chosen.

**First version:** loot-table ID/tag rules plus explicit tier, chance, and optional enchantment set; defer arbitrary scripting. **Acceptance:** reload changes future generation only unless a bounded operator migration is requested, unknown rule targets produce diagnostics, and existing player locks remain untouched.

### E10 — Stable integration events and host adapters

**Priority: P2 · Prerequisites: central mutation/access boundaries.**

Expose a small documented Forge-facing API for authorized attempt start, successful unlock, failed attempt, rekey, removal, and host replacement. Distinguish cancellable pre-events from immutable post-commit notifications. Include stable record IDs and nonsecret context; listeners should not mutate internal arrays or maps. Add a registration path for container/host adapters and declared capabilities.

This enables future skill/progression, NPC locksmith, claim/team, quest, and storage integrations without more ad hoc reflection. MCA Reborn-style NPC services or a lockpicking skill mod are **candidate projects**, not integrations verified by this audit. Verify each target's API/version before promising support.

**Acceptance:** listener cancellation has no partial wear/consumption, post-events fire once, exceptions are contained according to a documented policy, and practice/duplicate actions cannot farm rewards.

### E11 — Operator diagnostics and a representative performance fixture

**Priority: P2 · Prerequisites: F06/F08/F20/F35.**

Expose counters for loaded records, pending commits/transfers, quarantined records, rejected decodes, reconciliation time, loot-cache hits/misses/unknowns, and effective configuration epoch. Keep expensive tracing opt-in. Add a repeatable fixture containing many locks, chunk-border records, and supported container types, with a documented route for loading, unloading, and interaction.

**First version:** `/locks diagnose loaded` plus one summarized log line on lifecycle/config changes. **Acceptance:** ordinary operation is quiet; diagnostics are bounded and omit combinations; the fixture can compare before/after latency and allocations without inventing universal benchmark targets.

### E12 — Plan a 1.21.1/NeoForge port as a separate workstream

**Priority: P3 · Prerequisites: stable data/protocol boundaries and an explicit target decision.**

The repository has [open issue #12](https://github.com/otectus/locks-reforged/issues/12) and [closed issue #11](https://github.com/otectus/locks-reforged/issues/11) requesting a newer-version port. Do not expand compatibility metadata on the existing jar to satisfy this request. Create a separate branch/module or repository after choosing the target runtime. Reuse pure policies and a documented persistent schema, then adapt item data, registries, networking, recipes, rendering, and every mixin against the new version's actual APIs.

**First deliverable:** a port feasibility matrix and minimal startup/placed-lock/picking/save-reload vertical slice, not a simultaneous multi-loader abstraction rewrite. **Acceptance:** old-world conversion is explicitly tested or declared unsupported with an import plan; optional integrations are reverified independently for that runtime. Keep 1.20.1 corrective releases available while porting.

## 7. Validation plan for the implementing agent

### 7.1 Use the existing test boundary honestly

[`CLAUDE.md`](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/CLAUDE.md) specifies plain JUnit 5 tests for pure data/logic and manual QA for behavior requiring `ItemStack`, registries, config, tags, `Level`, or a Minecraft client. It explicitly says there is no GameTest setup. Do not add tests that pretend those runtime objects work in the current unbootstrapped test task. Extract pure validation/state-transition logic where useful; run actual item/menu/mixin behavior in a controlled game fixture. If a future runtime harness is introduced, make that a separate infrastructure change with updated repository instructions.

| Existing test class | Useful existing boundary | Additional meaningful coverage |
|---|---|---|
| `LockTest` | Combination data and serialization | Valid permutations, defensive copies, independent secret generation, bounded malformed legacy input; remove public-ID determinism as a requirement. |
| `LockableHandlerIdTest` | Counter behavior | Supplement with migration/identity model tests; the pure counter test cannot establish chunk or saved-data thread safety. |
| `Cuboid6iTest` | Geometry | Inclusive extent, overflow, disjoint intersection, chunk boundaries, invalid serialized bounds. |
| `LockPickingModeTest` | Mode encoding/selection | Invalid mode framing where supported by the decoder boundary. |
| `LockPickingPolicyTest` | Pure eligibility/outcomes | Explicit alive/dimension/target-revision inputs if extracted, terminal state, duplicate sequence behavior. |
| `LockPickWearPolicyTest` | Deterministic wear arithmetic | Validated extremes and rounding; actual `ItemStack` break/Unbreaking remains runtime QA. |
| `PassiveLockPolicyTest` | Pure access policy | Exact action/actor matrix, guest versus removal rights, legacy gesture mode. |
| `KeyPairingTest` | Recipe classification | Eligible versus malformed credential variants; full crafting consumption/remainder requires runtime QA. |
| `NativeSteelPolicyTest` | Provider/mode decision | Crafting availability model for partial providers; verify actual conditional recipes separately. |

Do not add tests that merely duplicate constant declarations, formatting, or wording changes. Add regression tests where they protect a real invariant or reproduce a defect.

### 7.2 Required runtime scenarios

These are **acceptance tests to execute**, not results obtained during this audit. Record commit, Java/Forge versions, mod list, config/datapack, scenario steps, observed result, and a concise log/screenshot when helpful.

| Test ID | Scenario | Expected result / related findings |
|---|---|---|
| Q01 | Dedicated server + client with only Locks and required dependencies | Clean startup, menus, place/pick/remove/save/reload; no accidental client classloading. F02/F12/F37 |
| Q02 | Wrong-direction and malformed messages in a controlled harness | Bounded rejection before unsafe handler behavior; no arbitrary chunk load. F02 |
| Q03 | One-second latency, repeated input, close/reopen another lock | Correct request/result identity; no crash or duplicate mutation. F03/F04 |
| Q04 | Remove, move, rekey, or relock target while picking | Session invalidates safely; final success commits once against current target. F04 |
| Q05 | Die, teleport, change dimension, disconnect while a picking reply is pending | No stale mutation and clean client/menu teardown. F03/F04 |
| Q06 | Lock spanning A/B; mutate with B unloaded; save/restart; load B first | Latest authoritative revision wins. F06 |
| Q07 | Remove cross-chunk lock; load old chunk copy after restart | Tombstone/legacy alias prevents resurrection. F06/F07 |
| Q08 | Conflicting old numeric IDs in distinct hosts/dimensions | Records preserved or quarantined; no unrelated overwrite. F07/F41 |
| Q09 | Chunk unload/reload before queued registration; worker generation at borders | Current lifecycle token wins; pending records commit once. F08 |
| Q10 | Capture one template, place twice, mutate one copy | No shared mutable state; intended copied credential still works. F09 |
| Q11 | Template rotations/mirrors/clipping and generation-time placement | Exact supported hosts and transforms, no silent rejected lock. F10 |
| Q12 | Carry On overlap rejection, partial failure, reconnect, retry | Payload retained durably until one successful commit. F11 |
| Q13 | Carry On rotation/cross-dimension/multi-block host | Correct coverage and transform, no ID collision or partial-region theft. F11 |
| Q14 | Two key rings; move/drop/swap/unequip the open one | Exact identity maintained or menu closes; contents conserved. F14 |
| Q15 | Partial quick-move with almost-full destination; automation inserts invalid key-ring item | Counts conserved; invalid item rejected and cannot authorize. F13 |
| Q16 | Key crafting with stackable tagged source and many blanks | One blank consumed per key; source net count unchanged. F15 |
| Q17 | Immediate placement of an uninitialized lock, then removal/replacement | Same initialized credential and intended length/state retained. F15 |
| Q18 | Curios empty-hand air gesture and center/edge chest use | Correct ring opens; no unintended toggle loop. F16/F17 |
| Q19 | Bad datapack reload followed by good reload; mismatched client config | Last good snapshot retained, then synchronized new epoch. F19/F20 |
| Q20 | Nested/cyclic/custom loot tables with unknown constructs | Bounded deterministic estimate/fallback; actual loot unchanged. F21 |
| Q21 | Vanilla double chest with Lootr installed and actual Lootr host | Correct per-host coverage and intended two-player behavior. F22 |
| Q22 | Cache inventory handler, change lock state, use old handler; keep menu open while relocking | Protection enforced at transaction time; refresh works on unlock. F24 |
| Q23 | Powered door/trapdoor/gate at placement and relock; support/fire/piston/explosion changes | Declared protection and cleanup policy holds for each host/channel. F25 |
| Q24 | Multi-block region crosses invalid block/claim/chunk boundary | Entire placement validated and rejected without item loss when invalid. F26/F27 |
| Q25 | Pick stack wear, replacement, full inventory, anvil/grindstone/Mending paths | One active pick wears; no repair/enchantment amplification or free healing. F28 |
| Q26 | Smithing initialized diamond lock/pick with NBT into netherite | Intended upgraded stats and preserved identity/customization. F29 |
| Q27 | Grounded pick breaks; replacement differs; shock cancelled by a test listener | Mitigation and feedback use defined context; one intended trigger. F30 |
| Q28 | Repeated Auto Pick reopening/reconnect | Bounded roll policy; no trivial cooldown reset. F31 |
| Q29 | Clean installation crafts all tiers; partial steel/copper providers | Complete advertised recipe paths and conserved conversions. F32/F33 |
| Q30 | Loot injection first load and repeated reload with another injector | Correct namespace routing and no pool/reward duplication. F34 |
| Q31 | Many unrelated block changes; double host removed twice in one tick | Bounded cleanup, exactly one drop, no forced load. F35 |
| Q32 | Structure respawn with player locks inside and unloaded sections | Only intended changed generated records reset. F36 |
| Q33 | Idle locks after reconnect; small-window 20-pin screen; focus/input release | Finite rendering and usable complete layout/input. F05/F38 |
| Q34 | Custom definition collision/missing assets/mismatched installation | Clear deterministic diagnostic; no partial registration. F39 |
| Q35 | Migration interrupted between record/chunk saves, then restarted twice | Idempotent recovery; no record/item duplication, loss, or downgrade promise. F06/F07/F11 |
| Q36 | Old/new protocol pairings in both directions | Early understandable version mismatch, not decoder failure. F02/F03/F20 |

### 7.3 Integration matrix

Do not run the full power set of every mod. Start with isolated adapters, then use combined cases only where a concrete interaction risk exists. Pin actual versions and keep the final production jar, not just the development classpath, in the matrix.

| Environment | Main purpose | Minimum focused scenarios |
|---|---|---|
| Forge 1.20.1 baseline, dedicated server | Authority, packaging, standard hosts | Q01–Q07, Q14–Q17, Q19, Q22–Q29, Q33/Q36 |
| Curios + Locks | Equipped-ring identity and gesture | Q14/Q15/Q18, multiple slot instances and delayed sync |
| Carry On compile/runtime target | Optional mixins and transactional movement | Jar inspection plus Q12/Q13; absence startup separately |
| Lootr supported version | Actual host detection and per-player loot | Q20/Q21, ordinary vanilla chest in same installation |
| Respawning Structures supported version | Provenance-aware reset and callback timing | Q32 plus repeated/partial operation if API permits |
| Supported async worldgen configuration, including reported C2ME context | Chunk ownership and generation handoff | Q06–Q11/Q31; record exact loader/compat bridge combination |
| One capability-caching automation/storage mod | Real handler lifecycle behavior | Q22 plus sided insertion/extraction |
| One claim/protection integration | Cross-host placement and action authorization | Q24 and owner/guest/remove distinctions |
| Partial material provider fixture/datapack | Tag conditions and conversion economy | Q29 across all steel modes and copper fallback |
| Combined high-risk pack | Carry + Lootr or async generation + structures | Only combinations supported individually first; record any unsupported combination explicitly |

Named candidate storage, claim, or progression mods are not automatically supported just because they use Forge tags or capabilities. Verify their APIs and tested versions when selecting a concrete adapter.

### 7.4 Release gates

- The normal JUnit suite and clean Gradle build pass on the exact release commit.
- The **reobfuscated production jar** starts on a dedicated server and client with optional mods absent, and with every integration advertised in that release.
- F01–F04 trust/session cases pass; changed protocol/config snapshots have mismatch coverage.
- Any persistent-schema change passes Q06/Q07/Q08/Q35 and has a backup/recovery guide.
- Inventory/crafting changes pass count/NBT conservation scenarios, not only pure-policy tests.
- No active P1 data-loss issue is represented as fixed based solely on code review or a green compile.
- Resource and metadata checks run once for changed assets/ranges. Visual QA is targeted to changed screens/rendering.
- Each runtime risk is recorded as reproduced-and-fixed, not reproduced under a named setup, or still untested. “Not reproduced” is not “impossible.”

## 8. Implementation sequence and coding-agent handoff

### 8.1 Suggested work packages

Effort sizes below are relative engineering scope, not time promises: **S** localized correction, **M** several coordinated paths, **L** lifecycle/protocol or integration work, **XL** persistence migration. Runtime reproduction may change the estimate.

| Wave | Work package | Findings / enhancements | Scope | Completion condition |
|---|---|---|---|---|
| 0 | Freeze baseline and reproduce priority paths | Build/CI artifact inspection, Q01–Q05, Q12/Q15 | M | Exact dependency environment and initial failure evidence recorded. |
| 1A | Secret separation and defensive decoding | F01/F02, typed inputs from F19/F41 | L | Secret absent from public state; wrong-direction/bounds tests pass; explicit legacy policy. |
| 1B | Picking sessions and safe renderer | F03/F04/F05 | M–L | Stale results/targets cannot mutate state; reload rendering finite. |
| 1C | Immediate integration/data-loss containment | F11 payload retention, F12 packaging, F37 setup | M–L | Failed carry restore recoverable; compiled adapters reflected in final jar. |
| 2A | Authoritative records and migration | F06/F07/F08, identity part of F41 | XL | Load-order/crash/replay migration gates pass. |
| 2B | Template/transfer/respawn consumers | F09/F10/F11/F36 | L | All lifecycle consumers use one identity/revision/commit model. |
| 3A | Key-ring and crafting transactions | F13/F14/F15/F28/F29 | L | Count/NBT conservation and menu/source identity verified in game. |
| 3B | Access, targeting, host behavior | F16/F17/F18/F24/F25/F26/F27 | L | One documented action policy; tested host adapters and protected transactions. |
| 4A | Rules, reload, and definition contract | F19/F20/F39 | L | Atomic snapshots, sync/fingerprint, actionable invalid data handling. |
| 4B | Loot/material generation | F21/F22/F23/F32/F33/F34 | M–L | Obtainable recipes, bounded honest estimates, correct host/injection policy. |
| 4C | Cleanup/performance and effects | F30/F31/F35/F38 | M | Targeted reproductions fixed and representative performance measured. |
| 5 | Documentation and operator usability | F40, E01/E03/E06/E11 | M | Support claims match production validation; useful diagnostics and controls. |
| 6 | Optional gameplay expansion | E02/E04/E05/E07/E08/E09/E10 | Feature-specific | Separate opt-in specs and tests; no coupling to emergency patch. |
| 7 | New runtime port | E12 | Separate project | Chosen target and vertical slice validated independently. |

These waves are dependency guidance, not rigid serialization. F09 deep copying, F32's copper fallback, F37 enqueueing, and some F40 wording can ship independently once verified. A persistence migration should receive its own review and release note. Keep behavioral redesign toggles separate from bug fixes wherever users would otherwise experience unexpected access changes.

### 8.2 Definition of done for an individual ticket

1. Cite the relevant finding and inspect the current implementation again, because the repository may have advanced since the pinned audit.
2. For an R finding, reproduce the actual integration behavior first and narrow or dismiss the hypothesis if evidence contradicts it.
3. State the invariant being fixed and the smallest change that establishes it across all affected entry points.
4. Add a focused pure test or record runtime QA as appropriate to the repository's test boundary.
5. Address saved-data, item-NBT, wire-protocol, config, and optional-mod compatibility only where that change actually affects them.
6. Update the associated tooltip/documentation/diagnostic when behavior changes. Do not claim a fix in `KNOWN_ISSUES.md` before its required validation runs.
7. Record test results and residual limitations in the change description. Keep unrelated cleanup out of the same patch unless required by the correction.

### 8.3 Ready-to-use assignment for a coding agent

> Work against the current Locks Reforged repository, using this audit's pinned commit as the evidence baseline. Start with waves 0 and 1. Recheck each finding against current source, preserve the intentional mechanics in Section 4, and implement focused commits for independent corrections. Do not treat runtime hypotheses as proven failures. Use the existing pure JUnit boundary and execute the specified client/dedicated-server/manual integration cases for stateful behavior. Separate record identity, key credential, and server-only combination. Any persistence change must include typed migration, idempotent recovery, stale-copy/tombstone handling, and the documented rollback limit. Inspect the final production jar for optional integration content. Update documentation to match verified behavior. Defer optional gameplay redesigns and a newer-runtime port to separate work packages.

### 8.4 Decisions already recommended by this review

These defaults let implementation proceed without repeatedly reopening routine design choices. If the maintainer deliberately selects another policy, document it and adjust acceptance tests.

| Decision | Recommended default |
|---|---|
| Secret generation | Independent server-only entropy; no publicly seeded permutation. |
| Legacy combination exposure | Explicit one-time migration reroll where predictability cannot be excluded, preserving key credentials. |
| Record identity | UUID record identity plus revision and legacy aliases; credentials remain separate. |
| Invalid stored data | Preserve original payload in bounded recoverable quarantine; never silently map to credential zero. |
| Invalid reload | Keep last good effective snapshot; one actionable diagnostic per resource/key. |
| Concurrent picking | Separate progress permitted initially; any target mutation invalidates stale sessions. |
| Client requests | One pending action in the UI; server sequence/deduplication/rate guard regardless of client behavior. |
| Failed Carry On restore | Keep durable pending payload and expose recovery; no automatic deletion or duplicate drop. |
| Partial multi-block carry | Deny until a complete-host transaction is explicitly supported. |
| Damaged pick stacks | Single active damaged pick; retain pristine stacking convenience. |
| Equipped-ring normal use | Prefer actor-specific host access with a distinct toggle gesture; retain a documented legacy mode. |
| Ordinary lock-item re-placement | Preserve state unless the player explicitly closes it; carrying always preserves state. |
| New timers/tamper history/trust mechanics | Default off or separate feature configuration where existing gameplay changes. |
| Operator commands | Bounded, permission-checked, exact target, no ordinary secret disclosure. |
| Porting | Separate runtime workstream after core boundaries stabilize. |

## 9. Issue-history reconciliation and evidence index

### Public issue history at review time

| Issue | Observed status | Treatment in this review |
|---|---|---|
| [#13 — command request](https://github.com/otectus/locks-reforged/issues/13) | Open | Address with E01; validate exact requested command behavior during implementation. |
| [#12 — 1.21.1 port](https://github.com/otectus/locks-reforged/issues/12) | Open | Separate E12 feasibility/port project. |
| [#11 — 1.21.1 request](https://github.com/otectus/locks-reforged/issues/11) | Closed | Historical related request, not evidence a port exists. |
| [#10 — C2ME chunk-loading crash](https://github.com/otectus/locks-reforged/issues/10) | Closed | Preserve recent fixes; validate remaining lifecycle risks in F07/F08 rather than asserting the old crash still occurs. |
| [#9 — worldgen lag/freezes](https://github.com/otectus/locks-reforged/issues/9) | Closed | Current boundedness/cache/cleanup concerns are F08/F21/F35; profile them separately. |
| [#8 — Modrinth distribution update](https://github.com/otectus/locks-reforged/issues/8) | Closed | Distribution maintenance, not a source-level runtime defect. |
| [#7 — pick animation](https://github.com/otectus/locks-reforged/issues/7) | Closed | Retain existing fixes; validate new latency/scaling paths separately. |
| [#5 — broken pick texture](https://github.com/otectus/locks-reforged/issues/5) | Closed | Resource references currently resolve; do not recreate the old texture fix without evidence. |
| [#4 — relocking chest](https://github.com/otectus/locks-reforged/issues/4) | Closed | Relock branches exist. F17/F18 concern remaining gesture/documentation inconsistencies. |
| [#2 — main-thread-only loading](https://github.com/otectus/locks-reforged/issues/2) | Closed | Thread confinement remains a validation theme, not proof the exact old report remains active. |
| [#1 — dedicated-server failure](https://github.com/otectus/locks-reforged/issues/1) | Closed | Dedicated-server release QA still needed; do not label the historical failure unresolved. |
| [#3](https://github.com/otectus/locks-reforged/pull/3), [#6](https://github.com/otectus/locks-reforged/pull/6) | Closed pull requests | Release rollups returned by the issues endpoint; not additional open bugs. |

### Repository evidence anchors

- [Pinned source tree](https://github.com/otectus/locks-reforged/tree/6254dccce6c32aba70dade1b04f3baedd0cbe704) — authoritative code snapshot for every finding.
- [Build configuration](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/build.gradle), [version/range properties](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/gradle.properties), [workflow](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/.github/workflows/build.yml), and [exact-commit CI run](https://github.com/otectus/locks-reforged/actions/runs/33647246032) — build and packaging evidence.
- [README](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/README.md), [known issues/QA status](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/KNOWN_ISSUES.md), [changelog](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/CHANGELOG.md), [agent guidance](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/CLAUDE.md) — documented intent, historical context, and current test boundary.
- [1.7.2 specification](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/LOCKS_REFORGED_1.7.2_IMPLEMENTATION_SPEC.md) and [1.7.3 specification](https://github.com/otectus/locks-reforged/blob/6254dccce6c32aba70dade1b04f3baedd0cbe704/LOCKS_REFORGED_1.7.3_IMPLEMENTATION_SPEC.md) — useful historical design context; current source wins where mechanics have changed.
- [Forge 1.20.1 networking](https://docs.minecraftforge.net/en/1.20.1/networking/simpleimpl/), [capabilities](https://docs.minecraftforge.net/en/1.20.1/datastorage/capabilities/), and [config types](https://docs.minecraftforge.net/en/1.20.1/misc/config/) — framework constraints used in the proposed fixes.

### Remaining evidence limits

The source evidence is strongest for deterministic data-flow errors, missing validation, mutable aliasing, configuration/remainder construction, and build exclusion. Timing-dependent worldgen behavior, cached third-party handlers, particular vanilla inventory-menu paths, and optional-mod callbacks still require the runtime cases specified above. The repository's green CI is valuable evidence of its existing compile/test boundary, not evidence that those scenarios passed. A coding agent should resolve those uncertainties as part of implementation and update this document's statuses rather than silently promoting hypotheses to confirmed regressions.
