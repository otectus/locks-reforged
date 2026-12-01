# Locks Reforged: Macaw’s Doors and Multi-Block Door Compatibility

**Coding-agent implementation instructions · Investigation date: October 30, 2026**

Repository: [otectus/locks-reforged](https://github.com/otectus/locks-reforged)  
Reviewed revision: `51b7a7d93fffbeab4ee49883dc19b727c1b4273b` (`main`)  
Baseline: **Minecraft 1.20.1, Forge 47, Java 17; Locks Reforged 1.7.5**, according to `gradle.properties`. `CLAUDE.md` still says 1.7.4; follow the build properties and actual implementation.

**Deliverable scope:** implement compatibility in this Forge 1.20.1 codebase. Keep the door mods optional. The instructions below distinguish verified source/bytecode behavior, proposed implementation choices, and runtime acceptance tests that remain to be executed. Recheck the repository head before implementation and reconcile any intervening changes instead of blindly applying these instructions to another version.

## 1. Objective and answer to the report

> “Locks doesn’t work with Macaw’s garage door properly since it can be any size when closed, any way to fix this in the config or something?”

Implement door-aware lock targeting and operation enforcement. One lock should secure the actual connected door, survive ordinary opening and closing, and work with keys, key rings, lockpicking, Awareness, redstone, AI, and supported linked-door features.

**This is a real compatibility gap. Increasing the configured volume does not fully fix it.** Current automatic selection recognizes double chests and vanilla-style two-block doors. Macaw’s garage doors use a different structure and activation path. Its 1.1.5 release also creates lower panels when closing and removes them when opening. Current Locks cleanup can interpret that removal as destruction of the locked object.

The reporting player’s exact versions, geometry, and installed companion mods are unknown. The causes below are established by code inspection, including the released Macaw’s Forge jars; the player’s particular sequence has not been reproduced in Minecraft. Treat the reproduction and multiplayer matrix below as implementation acceptance work, not tests already passed.

### Existing config: limited workaround, with boundaries

For an **older, persistent-panel garage door such as Macaw’s 1.1.2**, manual selection can address the immediate problem of locking only one panel:

1. Back up the world and edit its active server config while the server is stopped. Forge normally stores this at `<world>/serverconfig/locks-server.toml`; for single-player, look beneath `saves/<world>/serverconfig/`. `defaultconfigs` supplies defaults for new worlds and is not the active existing-world config.
2. Set the existing root-level options:

   ```toml
   "Easy Lock" = false
   "Max Lockable Volume" = 20
   ```

3. Close the door, then sneak-right-click with the lock on opposite corners of its complete connected structure. `freeLock` stores the first click and creates the selection on the second. A 5-wide × 4-high × 1-deep rectangle needs volume **20**; a 3 × 3 × 1 door needs **9**, above the default **6**. Use the actual inclusive cuboid volume, including any enclosed gaps.
4. Preserve existing allowlist entries. Garage IDs already match the default `.*door` expression. Portcullises need eligibility added, for example by appending `mcwdoors:.*_portcullis` to `"Lockable Blocks"`, or adding `mcwdoors:portcullis` to `"Lockable Tags"` on versions that supply that tag.
5. Remove and replace a previously undersized lock; changing the config does not expand existing locks.

This is a **candidate direct-click workaround**, not a complete protection guarantee. Connected blocks outside the selection, indirect activation, and signal queries outside the covered positions still need testing. Do not recommend this as a reliable 1.1.5 fix: retracting panels can remove the lock, and locking only the top row still misses clicks on lower panels and indirect toggles. Do not suggest allowing `minecraft:air` as a workaround.

## 2. Evidence and confirmed failure paths

### 2.1 Locks Reforged findings

| Finding | Evidence in the reviewed revision | Consequence |
|---|---|---|
| Automatic selection has no extensible door resolver | `LockItem.easyLock`, lines 154–198: special-cases chest type and `DOUBLE_BLOCK_HALF`; otherwise uses the clicked position | A Macaw garage panel becomes a one-block lock target |
| Default size is six blocks | `LocksServerConfig`, lines 108–125; `LockableHandler.add`, lines 152–175 | Manual selections above six blocks are rejected unless configured otherwise |
| Protection queries use the clicked coordinate’s cuboid intersection | `LocksForgeEvents.onRightClick`, starting line 374; `LocksUtil.intersecting` / `locked` | An uncovered member can activate covered members indirectly |
| AI guard only injects into vanilla `DoorBlock.setOpen` | `mixin/DoorBlockMixin.java` | Custom block classes and overriding methods that do not call `super` bypass that injection |
| Locking closes only `DoorBlock` instances | `LocksUtil.closeDoors` / `setLocked` | Garage doors and other custom door classes can remain physically open under a locked record |
| Cleanup removes locks when a covered coordinate changes to a non-lockable block | `ServerLevelMixin.sendBlockUpdated`, lines 25–55 | Normal garage-panel retraction can drop and delete a lock |
| A lock has one immutable cuboid and no assembly identity | `Lockable`: `bb`, NBT and buffer codecs, `getLockState` | Moving/retracting geometry and stable render attachment cannot be represented explicitly |
| Automatic double-door pairing checks only matching block type after locating a neighbor | `LockItem.easyLock`, lines 168–176 | Harden pairing to validate facing, opposite hinges, corresponding part, and complete leaves |
| Redstone suppression is position-based | `LevelMixin.hasNeighborSignal` | It does not authorize a whole multi-door operation or catch direct state writes |

These mechanisms already protect many ordinary doors. Preserve those successes and the repository’s recent persistence, chunk-threading, picking-session, and secret-redaction fixes. [L1], [L2], [L3], [L4], [L5], [L6], [L7], [L8]

### 2.2 Released Macaw’s jars were inspected

Do not implement against the public `1.20.4 Forge` source folder alone. Its garage code reflects the older design. This investigation downloaded the following official CurseForge artifacts through Curse Maven and inspected selected classes with CFR 0.152:

| Artifact | CurseForge file | SHA-256 |
|---|---|---|
| `mcw-doors-1.1.2-mc1.20.1forge.jar` | `6146379` | `ca3f93a513f692b28456d1df0bb562ff27564539307618602462ef0d262384a0` |
| `mcw-doors-1.1.5-mc1.20.1forge.jar` | `7618714` | `e975bdd5ed1d680e37fb2a6cda4f4eb5c42a837fa24b0cddabe7688df42c10af` |

Decompiled Minecraft methods retain SRG names and are evidence of behavior, not source to paste into the project. Confirm mapped signatures through ForgeGradle before writing mixins. [M1], [M2], [M3], [M4]

Both release jars were independently fetched and their hashes matched during the final source recheck. The reviewed public source is useful for the older algorithm, but it does not contain the 1.1.5 retracting implementation. Do not equate a repository's newest visible source folder with the binary installed in the reporting player's pack.

**Macaw’s 1.1.2:** `GarageDoor extends Block`; the door keeps its panels and changes their open state. Private `garageDoor(Level, BlockPos, boolean, Direction)` recursively visits the surrounding 3 × 3 × 3 neighborhood, matching block identity, facing, and a changed open state. That includes diagonal connections. Public `openDoor` can update one panel. `use` and `neighborChanged` have their own writes around the recursive call.

**Macaw’s 1.1.5:** private `toggleDoor(Level, BlockPos, boolean, Direction)` climbs a same-block column, updates its top, fills air below when closing, and replaces lower same-block panels with air when opening. It then visits horizontal neighbors. The neighbor test does **not** require equal facing. `neighborChanged` calls the toggle and subsequently writes its incoming state with an updated power value. These details rule out a generic coplanar flood-fill and a fix that only cancels the recursive helper. [M1], [M2], [M3]

The 1.1.5 registry and tag resources confirm:

- All four garage variants and both `wooden_portcullis` / `iron_portcullis` use `GarageDoor`.
- `mcwdoors:garage_doors` contains the four garage variants; `mcwdoors:portcullis` contains both portcullises.
- `sliding_glass_door` uses `JapaneseDoors`; `store_door` uses vanilla `DoorBlock`.
- `JapaneseDoors` overrides `use`, `neighborChanged`, and `setOpen` in this released jar. Its `setOpen` does not delegate to the superclass. `StableDoor` derives from it.

Therefore “it extends DoorBlock” is insufficient evidence that the existing Locks mixin protects it. [M1]

### 2.3 Reproduction cases to establish before changing code

Record the exact loader, jar hashes, enabled options, and observed outcome for each:

1. **Uncovered panel:** build a multi-column garage, place an automatic lock on one panel, and interact with another panel from either side.
2. **Retraction cleanup:** on 1.1.5, manually cover the closed door, unlock it, open it, and wait for deferred cleanup. Check whether the lock drops or disappears. Repeat with an automatic lock on a lower panel and on a persistent top block.
3. **Open placement / relock:** attach a lock to an open garage; also unlock, open, and relock with the matching key. Check physical closure and lock state separately.
4. **Redstone:** power different columns, panels, and the positions queried by the native door. Test a steady signal as well as rising/falling edges.
5. **Portcullis eligibility:** try both portcullises with untouched Locks defaults.
6. **Custom AI setter:** test a Japanese/sliding door through its overriding `setOpen` with a locked record.
7. **Linked-door bypass:** operate an unlocked linked neighbor using Quark, Double Doors, Dramatic Doors’ own coupling, and Create’s sliding-door pair.

A static failure path is enough to justify implementing a guard; do not fabricate runtime reproduction results.

## 3. Compatibility scope and order

Use the following as work packages. A package is complete only after its stated behavior is verified on the pinned release jars.

| Priority | Target | Implementation requirement |
|---|---|---|
| P0 | Macaw’s Doors 1.1.5, Forge 1.20.1 | All registered door families, both portcullises, retracting geometry, custom setters, paired operations, persistent lock identity |
| P0 | Macaw’s Doors 1.1.2, Forge 1.20.1 | Separate persistent-panel adapter and its distinct traversal / mutation paths |
| P1 | Ordinary vanilla-style modded doors | Generic validated two-half resolver, correct pair detection, inherited APIs, explicit checks for overridden methods |
| P1 | Dramatic Doors 1.20.1–3.3.3 | One-block and three-block doors, custom AI APIs, built-in coupling, Macaw-derived variants |
| P1 | Serilum Double Doors and Quark | Every indirectly affected locked leaf remains protected; gates/trapdoors when those features are enabled |
| P1 | ManyIdeas Doors 1.2.4 and its matching Core | Native multi-block origin/dimensions, paired structures, redstone and player-sensor activation |
| P1 | Create’s stationary sliding/folding doors | Native pairing, overridden setters, redstone and station/elevator controls |
| P2 | Create doors carried on contraptions | Durable lock transfer into contraption-local coordinates, interaction, rendering, save/load and disassembly; see §9.5 |

The inspected Create branch reports 6.0.8; pin an actual matching release and dependencies. The inspected Double Doors 1.20.1 branch is a source snapshot, not proof of the version in every published jar. Reconfirm the distributed 7.4 jar before promising that release. Do not infer support for old Create 0.5.1, Macaw’s 1.1.0/1.1.1, or other loaders from these checks.

Generated wood variants and additional decorative door mods should inherit supported behavior through classes and validated state contracts, with smoke tests. Do not maintain hundreds of hardcoded texture/material IDs. Future custom controller or animated-entity doors require an adapter and an explicit support entry. “All door mods supported” is not an appropriate release claim.

## 4. Core design: resolve a door, authorize an operation

Introduce a small compatibility layer beneath the existing item/event code. Suggested new package:

`melonslise.locks.common.compat.door`

Suggested responsibilities, not mandatory class names:

| Component | Responsibility |
|---|---|
| `DoorAdapterRegistry` | Select the most specific supported adapter; generic vanilla handling is last |
| `DoorAdapter` | Resolve identity, members and native behavior; plan opening/closing and identify expected topology changes |
| `DoorAssembly` | Immutable description of durable anchors, present parts, provider identity, and geometry revision |
| `DoorOperationPlan` | Exact affected assemblies and state changes for one request, including native coupling |
| `DoorLockService` | Find all relevant existing locks, apply current authorization policy, close-before-lock, and report results |
| `DoorOperationContext` | Short-lived server-side scope for an authorized native operation and its expected replacements |
| `DoorBinding` | Versioned optional target metadata on a `Lockable`; legacy cuboids remain supported |

### 4.1 Keep three concepts distinct

1. **Door assembly:** the durable object that owns one lock. For a retracting garage this includes its retained top controls and its associated columns.
2. **Current members:** the actual panel/control blocks present now. Air where the door once stood is not generally a locked block.
3. **Operation effects:** every assembly, control, panel, and destination that a particular native action will touch. A coupled neighbor may have its own lock even if it is not part of the clicked assembly.

This separation prevents a stale fixed cuboid from claiming unrelated blocks and prevents an unlocked neighbor from driving a locked target.

### 4.2 Resolution rules

- Resolve on the logical server using loaded chunks only. Return explicit outcomes: `RESOLVED`, `NOT_APPLICABLE`, `UNSUPPORTED_VERSION`, `INCOMPLETE`, `TOO_LARGE`, or `CONFLICT`.
- `NOT_APPLICABLE` may fall back to existing cuboid behavior. A recognized but unresolved custom door must **not** silently fall back to a one-panel lock.
- Use upstream controller/origin data where available. Otherwise follow the adapter’s verified topology. A property called `open`, a `door` substring, or a tag alone does not prove assembly behavior.
- Use bounded iterative traversal, immutable positions and a visited set. Check build height, loaded chunks, member count, operation size and elapsed-work budget.
- Derive identity independently of temporary `OPEN`, `POWERED`, and animation state. Keep the chosen durable anchor stable across normal transitions and ordinary expansion.
- Do not cache unresolved results indefinitely. Invalidate on relevant placement/removal, neighbor topology changes, chunk lifecycle, tag reload and adapter changes.
- New placement requires a complete assembly and a complete lock check. No truncation to the first N blocks.

Resolve identity and effects with different predicates. A neighboring panel that is already in the requested open state may stop native propagation for that request; it does not necessarily establish a permanent ownership boundary. Conversely, a decorative block that merely shares an enclosing box is not a member. Cache stable structural facts by revision, then derive the request's actual writes from fresh states. Where native writes influence subsequent traversal, the planner must model those state changes or use a proven conservative preflight that checks every possibly affected lock without applying extra changes.

### 4.3 Authorization policy

Reuse existing lock identity, keys, key rings, Curios, Master Key, picking and enchantment rules. Do not create a second ownership system.

- A closed ordinary lock vetoes opening of any of its door members.
- For a verified player interaction, preserve `ownsAwareness` behavior: an owner may operate their own Awareness lock without unlocking it. Other locks in the operation still apply.
- Redstone, sensors, scheduled behavior and mobs have no player authorization merely because a player built or powered the mechanism. They continue to treat Awareness locks as locked.
- A key in someone’s inventory is not a new passive authorization feature. Preserve the current explicit key/key-ring interaction semantics.
- Allow safe closing under a lock, while still validating destinations and the complete affected structure.
- Do not add a general creative opening bypass unless the existing opening policy provides one. Preserve the separate creative destruction behavior.
- Normalize and deduplicate lock IDs. Evaluate **every** affected lock; one unlocked or owner-authorized record must not hide another locked record.

For mechanically indivisible operations, preflight the whole operation and reject it before the first mutation if any required lock denies access. For loosely coupled independent doors, it is acceptable to operate the unlocked leaf while leaving a locked leaf closed, if the upstream behavior can do that without a partial multi-block door. Document and test which policy each adapter uses.

### 4.4 Entry-point contract

Implement each adapter against an explicit list of callers; a resolver alone is not protection. Use the following pipeline for each protected operation:

1. Validate its origin and actor on the server, using the live dimension, loaded positions and applicable interaction reach. A client-supplied position or an entity remembered by a sensor is not sufficient authorization.
2. Resolve the relevant binding and derive the complete effect plan, including coupled doors, generated panels, removals and deferred changes.
3. Evaluate all existing locks and ensure the plan still matches the current geometry revision and relevant states.
4. Execute one bounded native operation under a narrowly scoped context. Nested calls may reuse only the already authorized portion of this plan. An unexpected target invalidates an indivisible plan: stop and use the adapter's recovery path instead of discovering a locked neighbor after opening half the assembly.
5. Verify the actual resulting members and states, reconcile indexes once, and send success feedback only when the requested action succeeded.

Do not introduce a global `Level.setBlock` veto as the primary solution: blocking one write in the middle of another mod's operation can leave half a door, stale controllers or repeated callbacks. Prefer the operation boundaries and small lower-level backstops identified below. Keep independent claim/region protections authoritative as well; Locks authorization must not grant permission another installed protection system denies.

## 5. Lock targeting, persistence and rendering

### 5.1 Preserve legacy saves

Add an optional versioned `DoorBinding` to the existing lock record. Missing binding means the existing cuboid semantics. Retain the existing lock ID, key/combination data, item stack, enchantments, Awareness owner, lock state and transform.

A binding should contain a provider ID/schema, stable anchor information, a bounded exact member/control description or reconstructible descriptor, and a revision. Keep `bb` as a broad-phase bound where useful; it must not remain the sole exact membership check for bound doors.

Do not register one independent lock per panel. Do not regenerate the combination during resizing, chunk reload, migration or contraption transfer.

Keep the existing identities distinct: `Lockable.id` identifies the placed record; `Lock.id` is used for key matching; the pin combination is separate server-only data in 1.7.5. A binding revision or moved anchor is not a new credential. Template copies need independent placed-record identities and independent mutable objects, while preserving or deliberately regenerating credentials according to the established template behavior.

### 5.2 Unify queries and geometry updates

Route all relevant paths through one binding-aware query service:

- Right-click handling and its chunk/index reconciliation.
- Lock placement and overlap detection.
- `LocksUtil.intersecting`, `locked`, `lockedAgainst` and closure.
- Player break checks, explosion and piston checks.
- Any container/automation check that might query a bound position.
- Cleanup, rendering/hit testing, lockpicking reach/session validation.
- Carry On and structure-template serialization/transform handling.

Search all `lkb.bb`, `.intersects(...)`, `getContainedPos()` and contained-chunk uses before editing. A new helper is insufficient if direct old queries remain in these paths.

Provide a deliberate `updateBinding` / `updateGeometry` operation on `LockableHandler`. Atomically update the canonical record, old/new chunk indexes, observers, dirty state and client geometry. Do not use repeated remove/add as a routine animation update: current server `remove` synchronously loads all covered chunks. Preserve its anti-resurrection guarantee for actual deletion.

For unresolved/unloaded portions of an existing locked assembly, retain persisted identity and protection. Reject affected operations until resolution is complete; do not interpret “not loaded” as “door gone.” If geometry changes would leave stale copies in unloaded chunks, implement durable revision/tombstone handling before permitting that change, or defer it. Never lose deletion information merely to avoid loading a chunk.

### 5.3 Dynamic geometry and cleanup

`ServerLevelMixin` must distinguish an expected door transition from actual destruction:

- Normal removal of retracting panels preserves the binding, lock item and durable top anchor.
- Do not exempt all air changes or all blocks from `mcwdoors`. Exemption is tied to an identified binding and a verified transition.
- The current cleanup is deferred. A thread-local flag that has ended before the queued task runs will not work. Carry the binding ID, revision and expected transition evidence into reconciliation, then revalidate the durable controls.
- Coalesce the many panel updates into one binding reconciliation. A lock can drop at most once.
- Actual destruction of the durable attachment removes/drops the lock according to existing protection rules. A surviving unrelated lockable block at the old coordinate must not inherit the old door’s identity.
- Keep ordinary cuboid/container cleanup behavior intact.

When a new panel, top control, or coupled extension is added, invalidate affected bindings before an operation can use the changed topology. Derive current native operation effects and enforce all old bindings it intersects. Do not silently merge owners, duplicate locks, or leave a new route around an existing lock. Reject ambiguous expansion while locked with a clear “unlock before modifying this door” message.

### 5.4 Render and interact with a stable attachment

Separate the durable logical anchor from the visible attachment. Render one lock at a sensible accessible frame/control attachment; a high saved top anchor must not force lockpicking to occur out of reach. For a closed door, a validated reachable panel may supply the visible position while the persistent identity remains on the top control. Define the open-state attachment on a retained control or suitable frame, and make key/removal interaction work there. Validate placement if no usable interaction location exists. Keep membership geometry separate from render geometry, and keep all reach checks server-authoritative rather than granting unlimited range.

Refresh render caches on binding/anchor revision. Synchronize only bounded display geometry and public lock state; preserve the current secret-redaction policy. An unloaded remote part must not make a loaded visible attachment permanently unpickable.

### 5.5 Migration and networking

- Read old NBT unchanged. Only adopt an old lock into a door binding when its association is unambiguous; never absorb a deliberately mixed manual cuboid silently.
- If several old locks touch one assembly, preserve all identities until a documented repair/migration resolves them. Any blocking lock must still veto operation.
- Include new metadata in chunk saves, add/full-sync packets, picking snapshots, structure templates and any transfer representation.
- The reviewed network protocol is **4**. Bump it when changing the wire layout and keep exact version negotiation.
- Bound all decoded collections, coordinates and extents; reject malformed metadata without deleting valid unrelated records.
- Unknown/missing adapters retain opaque data and an explicit unresolved state. Do not silently discard the binding or advertise normal protection. Keep verified enforcement active for existing bindings even when new compatible placement is disabled. A dependency version with missing protection hooks is an unsupported combination: emit a clear server compatibility error, refuse new bindings, and document recovery by returning to a supported version or removing/migrating the bindings there. Do not claim that a retained static footprint alone provides full protection for an unsupported dynamic door.

Version changes between Macaw's persistent-panel and retracting families need their own migration fixture. Store the provider schema separately from the detected mod version. Resolve and migrate an existing binding only after proving the surviving controls and affected locks have an unambiguous association; preserve the same credentials and owner. An ambiguous old manual selection must remain recoverable and must not be deleted as a side effect of the first retracting operation. Test installation into an existing world, dependency upgrades with open and closed doors, and removal/reinstallation of the dependency. Document that a backup may be required to return to an older save schema; do not promise downgrade compatibility.

## 6. Closing and relocking must report success

Replace the current fire-and-forget closure contract with a result-bearing operation, such as `trySetLocked(...) -> LockStateResult`.

For **new placement**:

1. Validate eligibility, complete resolution, overlap, size and all required loaded chunks.
2. Plan closure and its destinations without consuming the lock or creating a locked record.
3. Establish a narrowly scoped provisional reservation so callbacks cannot open the target during closure.
4. Execute through the adapter/native door logic and verify every required part is physically closed.
5. Commit the lock/binding and consume exactly one item only on success.
6. On failure, clear the reservation, preserve the item, and return a specific failure message. Avoid success sounds from the optimistic client path.

For **relocking**: leave the existing lock open until closure succeeds; then change the lock state and synchronize. Update every caller so it does not claim success or run success-only side effects after a failed close. Repeated requests must be idempotent.

For a retracting door, a top block with `OPEN=false` is not by itself proof of closure. Verify the expected generated footprint against the native stopping predicate and all relevant existing controls. Return a structured result such as `SUCCESS`, `ALREADY_CLOSED`, `INCOMPLETE`, `OBSTRUCTED`, `CONFLICT` or `UNSUPPORTED`; distinguish an already closed valid assembly from an unresolved assembly whose visible top happens to report closed.

Preflight is not a database transaction: native neighbor callbacks can mutate the world during execution. Revalidate the planned state before each affected assembly, keep an adapter-owned recovery strategy for unexpected partial changes, and unwind reservations on every exit. Never consume an item or commit a newly locked record after an unverified partial close. Recovery must not overwrite unrelated changes or replay item drops. If a provider cannot supply a safe bounded operation/recovery path, refuse that placement or relock with a clear result.

Preserve native sound, game events, collision, animation, waterlogging and paired-door behavior. Do not generically write `OPEN=false` across arbitrary states. When native code cannot safely complete an operation, reject before mutation or use a bounded adapter-owned implementation with equivalent behavior and tests.

Account for synchronous neighbor callbacks. The operation context must identify dimension, assembly, action, actor and permitted changes, and always unwind in `finally`. A global “ignore locks” boolean is unacceptable. Redstone firing during an authorized close must not inherit the player’s permission to reopen the door.

**Awareness nuance:** authorized owners can intentionally open a door while its Awareness lock remains locked. Do not introduce a periodic “locked implies closed” sweep that immediately closes those doors. Close on explicit placement/relock; preserve the owner’s established direct-interaction behavior.

## 7. Macaw’s adapter instructions

### 7.1 Register version-specific behavior

Use `mcwdoors` as the mod ID. Support the inspected 1.1.2 and 1.1.5 Forge jars with separate implementations; their shared class name does not imply shared topology.

| Target | Relevant entry points | Required handling |
|---|---|---|
| 1.1.2 `com.mcwdoors.kikoz.objects.GarageDoor` | `use`, `neighborChanged`, `openDoor`, private `garageDoor` | Persistent panels; diagonal-capable propagation; guard caller and helper paths |
| 1.1.5 `GarageDoor` | `use`, `neighborChanged`, private `toggleDoor`, removal lifecycle | Persistent top controls; temporary lower panels; native connected-column traversal |
| 1.1.5 `JapaneseDoors` | Overridden `use`, `neighborChanged`, `setOpen` | Two-half identity plus explicit protection at overriding mutation paths |
| `StableDoor` | Inherited JapaneseDoors behavior and native shapes | Use verified inheritance; do not invent independent-half semantics based on its appearance |
| Vanilla `DoorBlock` registrations | Vanilla APIs | Generic resolver/guards; retain native hand-opening versus redstone restrictions |

Instrument opening requests before sounds or writes. Keep lower-level guards as backstops for external callers. **Canceling only `garageDoor` or `toggleDoor` is insufficient:** callers can still perform later writes, update power state, or play success sounds. Test native callbacks after a denied request as well as the immediate result.

### 7.2 Resolve 1.1.2 persistent assemblies

Use a bounded iterative equivalent of the native matching/neighbor rules for operation planning. Include diagonal neighbors when the native algorithm would include them. Do not substitute a six-face flood-fill or join all blocks whose registry names contain `garage`.

Maintain a stable selected attachment on a persistent member. Track every actual member, not the filled bounding cuboid. Preserve gaps and nearby unrelated containers. For malformed mixed-state structures, compute the operation from actual current states; deny if the complete resulting action cannot be established safely.

Guard `openDoor` even though it only updates one block: external code may call it directly. Closing all members through this method is only acceptable if testing establishes equivalent shape, sound and synchronization behavior; otherwise provide the correct native group operation.

### 7.3 Resolve 1.1.5 retracting assemblies

For the clicked panel, locate the native top control, associate it with the persistent binding, and discover the full affected control network. Match the actual released logic:

- Column ascent compares block identity, not merely `part=top` or facing.
- Horizontal propagation is across the four horizontal directions and can cross a corner or a facing change when the block identity and target-state conditions match.
- Individual columns can encounter different obstructions and therefore have different heights.
- Generated members use `part=middle`; this version does not have the legacy `bottom` enum value.

Its native redstone probes also differ from the older version: 1.1.2 checks the queried position and the block above, whereas 1.1.5 checks that position and the block below. Cover the exact probe and write paths for each jar. The 1.1.5 `neighborChanged` method writes the original incoming state after `toggleDoor`; if a lower panel was just removed or the top's open state changed, that write can reintroduce stale state. Include this in the operation plan and regression fixtures rather than assuming the helper is the final state writer.

Use the complete potential control graph for identity and the request-specific graph for effects. Account for asymmetric/stepped relationships instead of assuming every reachable set is a rectangular, undirected component. If a physically unusual arrangement cannot be represented without ambiguity, return an explicit unsupported-shape result and leave its current lock intact.

On closing, precompute the bounded destination columns. Inspect actual air/obstruction behavior instead of translating the changelog’s “solid block” wording into a different predicate. On opening, list the temporary members that will disappear. Preserve each column’s facing and native state values.

The inspected downward loop has no explicit build-height/work bound. Do not invoke it on an unbounded air column after an unsuccessful preflight. Refuse such an operation with an actionable message, or implement a narrowly scoped bounded equivalent for bound doors. Likewise, prevent native recursive or neighbor-update loops from re-entering indefinitely. Do not use recursive world scans in Locks’ resolver.

Prefer one lock for the mechanically connected door, with a stable chosen top attachment. The lock must cover every current panel and every control through binding-aware queries, including when a click starts on a distant column. Geometry may expand only through verified native changes or an explicitly validated edit.

### 7.4 Eligibility data

Add optional references to the existing `data/locks/tags/blocks/lockable.json`, preserving its existing contents:

```json
{
  "replace": false,
  "values": [
    { "id": "#mcwdoors:garage_doors", "required": false },
    { "id": "#mcwdoors:portcullis", "required": false }
  ]
}
```

This is an **addition fragment**, not a replacement for the current chest/barrel entries. Add other verified door tags or exact fallback IDs only when needed. Keep eligibility separate from behavior selection. For older releases without a tag, use verified explicit IDs or class registration; do not assign an unfamiliar block a provider solely because a datapack tags it as a door.

Do not add portcullises to vanilla wooden-door tags to obtain AI behavior. Use Locks’ own eligibility tag and the adapter.

### 7.5 Cover the entire Macaw’s registry

Generate a registry-based QA inventory from the pinned jar and categorize every block by actual implementation class. Test at least one per behavior family and verify that all color/wood/material variants resolve to the intended adapter. Include garage colors, wooden/iron portcullises, Japanese/shoji variants, sliding glass, store, jail, stable/stable-head, western, ordinary wooden and metal doors.

The inspected 1.1.5 `BlockInit` contains **245 block registrations**, all assigned to these four implementation classes. Use this as a reproducible coverage baseline for that exact jar; regenerate the inventory for other versions. [M1]

| Implementation class | Registered blocks | Coverage expectation |
|---|---:|---|
| Vanilla `DoorBlock` | 193 | Validated two-half selection, pairing and native material rules |
| `GarageDoor` | 6 | Four garage colors and two portcullises; retracting binding and all mutation paths |
| `JapaneseDoors` | 24 | Shoji/Japanese variants and sliding glass; explicit overrides guarded |
| `StableDoor` | 22 | Stable and stable-head variants; inherited JapaneseDoors paths and their native shapes |

Add a registry assertion that every expected ID selects its intended adapter. This is separate from the runtime behavior fixtures: passing the inventory proves dispatch coverage, not redstone, persistence or multiplayer correctness.

Preserve intended native distinctions: a lock does not make a redstone-only metal door manually operable, change sounds, or turn a stable-head model into a different type of door.

## 8. Additional door adapters

### 8.1 Generic vanilla-style doors

Validate both halves: same supported block identity, complementary part values, consistent facing/hinge and contiguous positions. Correct double-door pairing must also verify opposite hinges and matching facing at the same height. Do not pair merely adjacent same-type doors facing different directions.

Support known subclasses through the class/state contract, and explicitly audit overrides. A mixin injected into a base method does not automatically guard a subclass’s replacement implementation. A narrow `BlockState.use` guard can cover calls through that dispatcher, but it does not replace guards for direct custom setters or scheduled state writes.

Keep ordinary chests, double chests, manual cuboids, trapdoors and fence gates working as before.

### 8.2 Dramatic Doors

Inspected source: `Kitteh6660/DramaticDoors`, `1.20.1-quifabrge`, commit `f2aaa3e7440393fa854b2df574f6ebe1fd9b298f`, version `1.20.1-3.3.3`. [D1], [D2], [D3]

Both `TallDoorBlock` and `ShortDoorBlock` extend `Block`, not vanilla `DoorBlock`. Tall doors use `THIRD` / `TripleBlockPart` with lower, middle and upper members. They have their own `setOpen`, `toggleDoor`, `use`, redstone and coupling logic.

Implement:

- A three-part resolver that canonicalizes from **any** third, validates all three parts, and handles both leaves of a supported tall pair.
- A single-block short-door resolver, including its own supported coupling behavior.
- Guards on custom AI setters and direct mutation helpers, not only player events.
- Protection of the indirect neighbor in `tryOpenDoubleDoor`. That method directly writes a neighbor when a coupling mod/module is present.
- Verification of closure from the canonical lower member. Do not blindly call every part’s setter: native coupling can run repeatedly and undo a preceding change.
- Tests for native waterlogging and special variants, including scheduled behavior where present.

Two concrete details in the inspected `TallDoorBlock` need dedicated fixtures. Its `toggleDoor` upper-third path writes the captured **middle** state into the bottom position, and its double-door helper subtracts only one block for every non-lower third. Treat these as source-level hazards to validate, not as already reproduced game failures. Normalize all Locks-owned closure calls to the correct canonical part, preserve each part's `THIRD`, and test interaction from the upper third of a pair. Use a narrow corrected adapter operation or a supported upstream fix if testing confirms corruption; do not invoke the problematic helper on every third.

The Blueprint tooth-door variant's scheduled `tick` directly cycles `OPEN`. A tick scheduled while unlocked must re-check the current lock state before reopening after relock. This is an explicit scheduled-writer test, not covered by guarding `use` and `setOpen`. [D1]

Macaw-derived tall doors are Dramatic Doors blocks. Select the adapter by the actual class/contract, not the visual style or material name.

### 8.3 Quark and Serilum Double Doors

**Quark:** the reviewed `DoubleDoorOpeningModule.tryOpen` calls the neighbor’s `BlockState.use` directly. Its server `DoubleDoorMessage` dispatches into `openBlock`. This does not re-run Locks’ ordinary Forge click event for the neighbor. Guard the affected target at the server-side operation and preserve validated player context for Awareness. Do not rely solely on client event cancellation, event priority, or the original clicked leaf being locked. [Q1], [Q2]

The inspected `DoubleDoorMessage.receive` forwards the supplied position without a local reach or loaded-chunk check in that method. Verify any surrounding network validation, then ensure the compatibility entry point validates the sender, dimension, loaded target and allowed interaction distance before resolving a bound door. Never force-load a remote target or grant Awareness access merely because the sender UUID is an owner. Validate the real clicked/source position; a synthetic hit result for the neighboring leaf is not a separate player interaction.

**Double Doors:** the reviewed 1.20.1 `Util.processDoor` calls `DoorBlock.setOpen` for doors, but writes trapdoor and fence-gate states directly. The existing Locks base-door mixin therefore provides some protection for ordinary doors, while custom overrides and enabled gate/trapdoor groups need additional handling. The opening hook can run after the initial clicked block has already changed. [B1], [B2], [B3]

Implement per-target authorization before each mutation, with complete-assembly planning for multi-block targets. If selecting whole-group rejection, move preflight before the initial mutation; canceling a post-use helper cannot make the whole action atomic retroactively. Preserve crouching behavior and native recursion/config limits.

Do not rewrite another mod’s configuration as a Locks compatibility strategy. Test Quark alone, Double Doors alone, and both together with their actual conflict settings. Avoid double toggles, duplicate sounds and duplicate key actions. A blocked automatic/mob request should not spam chat or repeatedly shock a player.

### 8.4 ManyIdeas Doors

Inspected `ManyIdeasDoors` commit `d63b22dd28c8645f870dc4a361dd8553c21ee91e` reports **1.2.4**. The behavior is substantially in `ManyIdeasCore`, not only the Doors repository. The inspected Core commit is `92be71ae2dcd0e42d9a5a5769cbfe1c157f29af3`. [I1], [I2], [I3], [I4]

`BigDoor extends MultiBlock implements RedstoneKeyable`. It resolves an origin with `getZeroPos`, iterates native geometry with `runForBlocks`, and writes members directly in `use` and `neighborChanged`, including a neighboring large door. The Core’s dimensions/origin/iteration methods are protected; use a narrow accessor/invoker or upstream extension point rather than assuming a public API.

Implement origin/shape-based binding and whole-operation preflight. Respect its redstone-key modes and guard changes to those modes where they could bypass an active lock. Include doors whose occupied shape is not a filled rectangular box. Inspect the base and specialized small-door implementations before assigning them generic support.

The player door sensor changes its own power state and notifies neighbors; test the resulting door operation as automation, without giving it the detected player’s Awareness rights. Include matching Core and Recipes Library versions in the test profile. The inspected [1.2.4 changelog](https://github.com/GeheimagentNr1/ManyIdeasDoors/blob/d63b22dd28c8645f870dc4a361dd8553c21ee91e/CHANGELOG.md) fixes a dedicated-server startup problem on Forge 47.4.16 and newer, so use it rather than accidentally diagnosing the older startup issue as a Locks regression.

The inspected Doors build declares ManyIdeas Core **1.4.2** and Recipes Library **2.0.1** as its dependency baselines. Pin a reproducible compatible trio. Core's `MultiBlock.onRemove` can remove the remaining structure when one member is replaced, so destruction/transform preflight must run before that cascading removal begins. Canceling a later single-block write or dropping a lock on the first removed member is not an adequate lifecycle policy. [I1], [I3]

### 8.5 Create stationary doors

Inspected source: Create `mc1.20.1/dev`, commit `588124239141029c5321afd38d20c2eaf872b32b`, build version **6.0.8**. [C1], [C2]

`SlidingDoorBlock` overrides `setOpen`, `use` and `neighborChanged`, changes `OPEN` / `VISIBLE`, and operates a matching paired door. Its override does not call the base `setOpen` implementation. Protect every native path and the full pair while retaining its visibility, animation and collision behavior.

Inspect `SlidingDoorMovementBehaviour` as well: station/elevator behavior can call a world door’s setter, and moving doors use contraption-local state. Test world-mounted station doors even when the lock itself never moves.

Wrench removal/rotation and assembly require explicit handling. Reject an unsupported transformation of a bound door before it leaves the world; preserve the lock and explain the restriction. This is an interim safeguard, not a claim of full moving-contraption compatibility.

## 9. Movement, world edits and lifecycle boundaries

### 9.1 Breaks and replacement

Protect the complete door according to `Protect Lockables`, including critical supports if their removal would destroy the bound assembly through native survival updates. Distinguish essential supports from arbitrary nearby walls. Do not turn the entire potential travel space into a protected region.

The repository already documents that zombie door breaking is a separate gap from player `BreakEvent`. For the supported door profiles, inspect and cover applicable entity destruction paths. Do not claim “unbreakable” based solely on player-event tests. Preserve intentional explosions/pistons/config behavior rather than applying a blanket indestructibility policy.

Administrative block replacement and structure operations must reconcile the binding correctly. These instructions do not attempt to prevent server operators from deliberately editing the world.

### 9.2 Redstone state and scheduled callbacks

Block the unauthorized **operation**, not just one power probe. Keep `POWERED` bookkeeping coherent after denied operations. When unlocking a door under sustained power, perform a bounded native re-evaluation if that provider requires it; do not require an unexplained lever double-toggle.

Test a close/relock under continuous power, neighbor callbacks during generated-panel creation, scheduled reopening, and repeated sensor activation. A previously authorized delayed task must re-check the current lock state when it executes. The Macaw’s native caller writes after `toggleDoor`; the adapter must handle that entire path.

### 9.3 Chunk borders, restart and removal

Extend the existing chunk-local save/global index model carefully. Keep parsing chunk-local on worker threads and mutate the shared handler on the server thread. Retain the non-blocking lookup discipline established by the C2ME fixes.

Exercise reverse chunk load order, anchor-first/member-first unload, locked and unlocked restarts, dimension separation, deletion with an unloaded neighboring chunk, and stale saved revisions. No duplicated items, resurrected locks, invisible blocking records, or new forced scans during chunk loading.

### 9.4 Carry On and structure templates

Preserve the existing partial-multi-block pickup rejection. A single panel cannot carry away an entire door’s binding. Until complete transfer is implemented, reject carrying a bound door even when only its top control remains visible.

Update structure-template rotation/mirroring and save restoration to transform anchors and exact members along with the existing lock data. If a selected template contains only part of a bound assembly, reject/export without transferring that binding according to a documented policy; never create two valid copies of one live lock identity.

### 9.5 Full moving Create support: separate completion gate

If the release is to claim full Create compatibility, complete the following rather than leaving only the interim assembly veto:

1. Before contraption assembly, identify every intersecting lock and require complete transfer of each bound target. Reject partial capture or unsupported door controllers.
2. Store the complete existing lock record and provider descriptor in durable contraption data, using contraption identity plus local coordinates. Do not store moving bindings only in an in-memory map or continue querying stale world positions.
3. Transfer ownership of the record atomically: world and contraption must not both own usable copies. Account for failed assembly, save/reload and retry.
4. Guard moving-door player interaction, autonomous movement behavior and any local-state mutation. Preserve lockpicking and verified owner interaction with a moving attachment.
5. Render and ray-test the lock using the contraption transform; validate reach and current attachment server-side.
6. On disassembly, validate destination conflicts, restore world geometry and indexes, preserve the same lock/credentials, and remove the transferred representation exactly once.
7. Test trains, elevators, rotation, chunk unload, restart while assembled, failed disassembly and contraption destruction. Document the recovery rule when a complete target cannot be restored.

Until those tests pass, label support **stationary doors only; locked-door assembly refused**. Apply the same distinction to any later mod that turns doors into entities or microblock structures.

## 10. Configuration, optional dependencies and diagnostics

### 10.1 Proposed configuration

Names here are new proposals, not options that already exist. Keep existing options and world configs readable.

| Proposed option | Suggested starting value | Purpose |
|---|---|---|
| `Enable Door Compatibility` | `true` | Enable new automatic door bindings; existing bindings retain mandatory enforcement until removed or migrated |
| Per-provider discovery toggles | `true` for supported installed versions | Disable new bindings for a provider without silently disabling existing protection |
| `Max Door Members` | `1024` | Bound recognized assembly size; count anchors and closed footprint, not only the retracted top row |
| `Max Door Operation Blocks` | `2048` | Bound generated/removed/changed blocks per request |
| `Max Door Span` | `64` blocks per axis | Prevent pathological searches; tune through measured tests |
| `Log Door Compatibility Diagnostics` | `false` | Rate-limited technical diagnostics |

These defaults are starting design choices, subject to the performance tests. Keep the legacy `Max Lockable Volume = 6` limit for arbitrary manual cuboids; recognized door assemblies can use their separately documented limits. Count both present and planned members, use overflow-safe arithmetic, and validate every constraint before traversal or allocation. “Any size” means flexible dimensions within documented server limits, not unlimited work in one tick.

Expose an eligibility/exclusion tag for pack authors if useful, but do not let data alone install arbitrary mutation logic. Lowered limits, disabled adapters or a dependency upgrade must not quietly invalidate existing protection. Preserve the binding, block operations that cannot be resolved safely, and supply recovery instructions.

### 10.2 Dependency and mixin packaging

- All door mods remain optional at runtime. Use pinned development/test dependencies; never bundle their implementation classes into Locks.
- Package every advertised compatibility adapter in the release artifact. Do not silently omit it because a developer lacks a local jar.
- Reuse the repository’s early-bootstrap approach in `CarryOnMixinPlugin`: `LoadingModList`, not the later `ModList`, at mixin selection time.
- Choose adapters by supported version plus actual verified signatures. Missing optional mod means skip its mixins cleanly; missing required target in a supposedly supported installed version means a clear diagnostic and unavailable compatibility, not false success.
- Do not hide critical protection failures with unconditional `require=0` and then advertise support.
- Distinguish remapped Minecraft overrides from non-remapped third-party custom methods. Verify the packaged refmap and production jar, not just a development launch.
- Register any new mixin config in actual resources, build manifest and both client/server development runs. The reviewed primary manifest is `src/main/resources/locks.mixins.json`; root-level lookalikes are not packaged.
- Keep optional/client classes out of unconditional common static initialization. Test a dedicated server with each dependency absent and present.

### 10.3 Player messages and an inspection command

Use translatable, specific messages such as:

- “This lock protects the whole garage door.”
- “Close the door before locking it: a section is obstructed.”
- “The door extends into an unloaded area. Move closer and try again.”
- “This door exceeds the server’s size limit.”
- “Unlock this door before changing its structure.”
- “This version of the door mod is not supported.”

Add an operator diagnostic such as `/locks inspect door` if no existing command provides the same information. Show provider/version, binding ID, anchor, member count, limits, affected lock IDs, loaded/incomplete status and a plain reason for denial. Never print combinations, key secrets or picking answers. Rate-limit repeated automated failures; normal AI retries should be silent.

## 11. File-level implementation map

Paths below are relative to the existing repository.

| Existing area | Required change |
|---|---|
| `common/item/LockItem.java` | Resolve supported doors before legacy selection; validate complete operation; consume only on success; meaningful rejection |
| `common/event/LocksForgeEvents.java` | Binding-aware target lookup; preserve reconciliation and existing gestures; propagate result-bearing relock outcomes |
| `common/util/LocksUtil.java` | Shared lock queries, actor-aware authorization, provider closure and explicit close result |
| `common/util/Lockable.java` | Optional versioned binding; exact target membership; stable render attachment; NBT/buffer updates |
| `common/capability/LockableHandler.java` and `LockableStorage.java` | Canonical binding indexes, safe geometry revisions, persistence/sync without animation-time force-loading |
| `mixin/ServerLevelMixin.java` | Transition-aware cleanup and durable-anchor reconciliation |
| `mixin/DoorBlockMixin.java` and `LevelMixin.java` | Preserve base protection; route through shared queries and avoid relying on them for overridden/custom methods |
| Piston/explosion/container mixins | Audit direct cuboid checks and transform semantics for bound doors |
| `common/init/LocksNetwork.java`, packet codecs, picking snapshots | Protocol bump and bounded binding synchronization while retaining secret redaction |
| Carry On / structure-template integration | Complete-target detection and serialization/transform rules |
| `common/config/LocksServerConfig.java` | Separate bounded door limits and provider diagnostics |
| `src/main/resources/data/locks/tags/blocks/lockable.json` | Optional verified Macaw tag entries |
| `src/main/resources/assets/locks/lang/en_us.json` | Feedback and diagnostics |
| `build.gradle`, packaged mixin configs | Optional dependencies, production selectors and reproducible compatibility profiles |
| `README.md`, `CURSEFORGE_DESCRIPTION.md`, `CHANGELOG.md`, `KNOWN_ISSUES.md`, `CLAUDE.md` | Accurate version support, limitations, migration notes and completed QA |

Java paths in the table are beneath `src/main/java/melonslise/locks/`. Add provider-specific classes beneath the new compatibility package and provider-specific mixins beneath `mixin/compat/door/`, or follow equivalent existing organization.

## 12. Required verification

### 12.1 Pure unit tests

The repository’s tests are plain JUnit 5 without FML bootstrap; `CLAUDE.md` explicitly says **no GameTest**. Keep world-dependent coverage in dedicated-server/manual fixtures unless deliberately adding a separate, justified integration harness.

Extract testable pure planning logic behind a small read-only world-view interface. Cover:

- Two-half / three-third normalization, valid/invalid paired leaves, diagonal and stepped control graphs.
- Exact members versus enclosing bounds, deterministic identity, and operation closure across multiple existing locks.
- Traversal budgets, build-height termination, unloaded status and integer overflow.
- Authorization combinations, including Awareness owner plus a second foreign lock and actorless automation.
- Lock/binding NBT round trips, old data with no binding, invalid/unknown schemas and bounded codecs.
- Revision replacement and stale-record rejection; delayed cleanup after an authorized retraction versus real anchor destruction.
- Failure propagation: unsuccessful close means no lock commit, no item consumption and no success result.
- Model operation effects separately from persistent membership: mixed open states, already-updated neighbors, recursive coupling and a callback that invalidates the plan before commitment.

These tests must assert invariants and failure cases, not just reproduce the implementation’s loops.

Keep binding geometry and its codec in pure data objects so those tests can run under the existing harness. A complete `Lockable.fromNbt` round trip involves `ItemStack`; put that bootstrap-dependent verification in the runtime fixture instead of quietly violating the no-FML unit-test constraint.

### 12.2 Runtime acceptance matrix

Use disposable worlds on both an integrated client and a dedicated server, with two players. Record actual jar versions and outcomes.

| Area | Cases | Required result |
|---|---|---|
| Core Macaw geometry | 1 × 1, 1 × N, N × 1, 3 × 3, 5 × 4, uneven floors, corner/diagonal/stepped layouts, both facings | Whole intended door resolved; no unrelated blocks included |
| All click targets | Top, middle, bottom, edge/corner panels, each side, each hand, empty hand and ordinary items | Consistent lock enforcement; no offhand bypass |
| Version families | Released Macaw 1.1.2 and 1.1.5 independently | Correct provider and correct native behavior |
| Every Macaw family | Four garage colors; both portcullises; each actual implementation class and variant inventory | Eligibility and behavior coverage are complete |
| Lock lifecycle | Place on closed/open door; unlock/open/close/relock; repeated relock; failed closure | No locked-open result from failed relock; no lost items |
| Normal retraction | Repeated 1.1.5 open/close cycles, including deferred cleanup ticks | Same lock ID, item, key and enchantments; zero unintended drops |
| Credentials | Matching/wrong key, key ring, Curios ring, Master Key, picking modes and Auto-Pick | Existing semantics preserved on any supported member |
| Awareness | Owner, other player, unrelated player, mob, redstone and sensor | Owner direct action works; automatic and foreign actions remain blocked |
| Multiple locks | Separate coupled doors with different credentials/owners; migrated overlapping records | Every affected lock enforced; no silent merge or duplication |
| Redstone | Lever, button, plate, sustained power, every column, external power probe, rapid pulses | No bypass, partial door, stale power lockout or reentrant loop |
| Dramatic Doors | Every third, short doors, tall pairs, AI, waterlogging, Macaw-derived variants | Custom paths protected and native behavior preserved |
| Quark / Double Doors | Each alone; both; unlocked neighbor; gate/trapdoor recursion enabled | Indirect targets stay secure; no duplicate toggles |
| ManyIdeas | Different native shapes/dimensions, paired big doors, redstone-key modes, player sensor | Origin-based protection, no partial structure mutation |
| Create stationary | Singles/pairs, AI setter, redstone, station/elevator signals, wrench | Native animation preserved; all opening paths checked |
| Topology edits | Add/remove column, change floor, join groups, split groups, replace anchor, same-position replacement | No inherited foreign ownership or newly exposed activation route |
| Boundaries | Chunk border, one required chunk unloaded, world height, void below, limit and limit+1 | Bounded refusal when incomplete; no load/generation loop or partial lock |
| Destruction | Player/creative/config variations, applicable mob breaking, explosion, pistons, support removal | Existing intended policy preserved for complete target |
| Persistence | Restart closed/open; reverse chunk load order; unload/reload; cross-dimension coordinates | Same identity and protection; no ghosts or resurrection |
| Dependency migration | Existing manual locks; Macaw 1.1.2-to-1.1.5 binding conversion; missing/unsupported dependency; later reinstall | Credentials retained, ambiguous cases recoverable, no silent protection loss or cleanup drops |
| Deferred/custom callers | Dramatic tooth-door tick queued before relock; Quark remote/invalid request; direct custom setters | Current lock and actor validation enforced at execution; no forced chunk loads |
| Transfer/templates | Partial Carry On pickup; template copy/rotation/mirror; optional moving Create package | No duplicates/loss; unsupported movement refused before mutation |
| Optional mods | Each absent/present, unsupported version, production jar dedicated server | No classloading crash and no false compatibility claim |
| Performance | Large assemblies near configured limit; redstone spam; many independent locked doors | Bounded work and packets; no full-world or per-tick assembly scans |
| Existing systems | Vanilla doors/pairs, chests/double chests, hoppers, old manual locks, all existing unit tests | No regression in ordinary Locks behavior |

For P2 Create moving support, add every case in §9.5. Keep the interim refusal policy until the full transfer matrix passes.

### 12.3 Build and release checks

Run the existing pure tests and full build with Java 17. Verify actual release-jar contents and mixin target application in production mappings. Test the repository’s supported Forge baseline and a current compatible Forge build selected for the dependency set; do not unknowingly mix incompatible loader minima.

Record performance measurements and any unavailable test environment honestly. Compilation alone is not evidence that garage retraction, optional mixins or multiplayer protection works.

## 13. Delivery sequence and completion criteria

1. **Baseline:** reproduce the failure families and capture exact supported jars; preserve current passing behavior.
2. **Foundation:** implement shared target resolution, binding persistence, authoritative operation policy and close results; verify legacy saves and containers.
3. **Macaw’s:** implement both verified garage families and the overriding Japanese/sliding-door paths; complete portcullis eligibility, transition cleanup and stable attachment.
4. **Additional adapters:** Dramatic Doors, Quark/Double Doors, ManyIdeas and stationary Create, with their own versioned regression profiles.
5. **Lifecycle hardening:** topology edits, chunk/restart behavior, Carry On/templates, limits and diagnostics.
6. **Moving doors:** complete the separate contraption transfer package before claiming unrestricted Create compatibility.
7. **Release:** package all advertised adapters, update player documentation and report the exact tested combinations.

Accept the work only when a player can lock a supported complete door from a normal interaction point, every affected activation path respects the lock, ordinary opening/closing preserves its identity, and it remains usable after restart. No silent one-panel fallback, item duplication, lost credentials, unbounded scans, or cosmetic lock that fails to protect the door.

The implementation handoff should include: changed files, supported version table, completed test results, migration behavior, relevant performance measurements, remaining explicitly scoped limitations, and a concise player-facing explanation. Do not mark a target “fully compatible” merely because a lock can be placed on it.

## 14. Source register

All links were consulted for this investigation. Repository links pin inspected commits where available. Released jars are authoritative where Macaw’s public source snapshot differs. No Minecraft runtime test or repository implementation was performed as part of this investigation.

### Locks Reforged

- **L1 — [Lock placement and automatic/manual selection](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockItem.java#L97).**
- **L2 — [Server config and eligibility](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksServerConfig.java#L108).**
- **L3 — [Queries, Awareness and door closure](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/LocksUtil.java).**
- **L4 — [Player interaction and break handling](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java#L374).**
- **L5 — [Deferred block-change cleanup](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/ServerLevelMixin.java#L25).**
- **L6 — [Base door guard](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/DoorBlockMixin.java) and [redstone suppression](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/LevelMixin.java).**
- **L7 — [Lock record and codecs](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lockable.java), [handler](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/LockableHandler.java), and [protocol](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/init/LocksNetwork.java).**
- **L8 — [Build properties](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/gradle.properties), [build configuration](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/build.gradle), [project guidance](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/CLAUDE.md), and [known issues / QA](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/KNOWN_ISSUES.md).**

### Macaw’s Doors

- **M1 — [Released 1.1.5 / Forge 1.20.1 artifact](https://www.curseforge.com/minecraft/mc-mods/macaws-doors/files/7618714).** Inspected `GarageDoor`, `JapaneseDoors`, `StableDoor`, `BlockInit`, `mods.toml` and relevant block tags from this jar. Maven coordinate: `curse.maven:macaws-doors-378646:7618714`.
- **M2 — [Released 1.1.2 / Forge 1.20.1 artifact](https://www.curseforge.com/minecraft/mc-mods/macaws-doors/files/6146379).** Inspected its `GarageDoor` class. Maven coordinate: `curse.maven:macaws-doors-378646:6146379`.
- **M3 — [Official version history](https://github.com/sketchmacaw/MacawsModsIssues/blob/master/changelogs/doors.txt).** Confirms the 1.1.5 topology change, 1.1.2 tags and older behavior changes. The historical garage remote was removed in 1.0.7; do not invent a remote-control integration requirement for the inspected jars.
- **M4 — [Public source snapshot](https://github.com/sketchmacaw/MacawsDoors/tree/24b5b4ae1a93c60774f63bd620c53f009e0be7ae/1.20.4%20Forge).** Useful historical comparison; not an exact source release for the inspected 1.1.5 Forge 1.20.1 jar.

### Other inspected projects

- **D1 — [Dramatic Doors tall-door implementation](https://github.com/Kitteh6660/DramaticDoors/blob/f2aaa3e7440393fa854b2df574f6ebe1fd9b298f/common/src/main/java/com/fizzware/dramaticdoors/blocks/TallDoorBlock.java).**
- **D2 — [Short-door implementation](https://github.com/Kitteh6660/DramaticDoors/blob/f2aaa3e7440393fa854b2df574f6ebe1fd9b298f/common/src/main/java/com/fizzware/dramaticdoors/blocks/ShortDoorBlock.java).**
- **D3 — [Dramatic Doors release listing and feature description](https://www.curseforge.com/minecraft/mc-mods/dramatic-doors).**
- **Q1 — [Quark double-door module](https://github.com/VazkiiMods/Quark/blob/c1bb06230edad49552296444a7b5706463e82252/src/main/java/org/violetmoon/quark/content/tweaks/module/DoubleDoorOpeningModule.java).**
- **Q2 — [Quark server message](https://github.com/VazkiiMods/Quark/blob/c1bb06230edad49552296444a7b5706463e82252/src/main/java/org/violetmoon/quark/base/network/message/DoubleDoorMessage.java).**
- **B1 — [Double Doors operation utility](https://github.com/Serilum/Double-Doors/blob/c0f7d50650142cc6f3e7c24ba2845056d8a83fc0/Common/src/main/java/com/serilum/doubledoors/util/Util.java).**
- **B2 — [Double Doors post-use hook](https://github.com/Serilum/Double-Doors/blob/c0f7d50650142cc6f3e7c24ba2845056d8a83fc0/Common/src/main/java/com/serilum/doubledoors/mixin/BlockStateBaseMixin.java).**
- **B3 — [Double Doors 7.4 / 1.20.1 release](https://www.curseforge.com/minecraft/mc-mods/double-doors/files/9225692).**
- **I1 — [ManyIdeas Doors 1.20.1 source](https://github.com/GeheimagentNr1/ManyIdeasDoors/tree/d63b22dd28c8645f870dc4a361dd8553c21ee91e) and [1.2.4 release](https://www.curseforge.com/minecraft/mc-mods/manyideas-doors/files/9122894).**
- **I2 — [ManyIdeas Core BigDoor](https://github.com/GeheimagentNr1/ManyIdeasCore/blob/92be71ae2dcd0e42d9a5a5769cbfe1c157f29af3/src/main/java/de/geheimagentnr1/manyideas_core/elements/blocks/template_blocks/doors/BigDoor.java).**
- **I3 — [ManyIdeas Core MultiBlock](https://github.com/GeheimagentNr1/ManyIdeasCore/blob/92be71ae2dcd0e42d9a5a5769cbfe1c157f29af3/src/main/java/de/geheimagentnr1/manyideas_core/elements/blocks/template_blocks/multi_block/MultiBlock.java).**
- **I4 — [ManyIdeas player door sensor](https://github.com/GeheimagentNr1/ManyIdeasDoors/blob/d63b22dd28c8645f870dc4a361dd8553c21ee91e/src/main/java/de/geheimagentnr1/manyideas_doors/elements/blocks/player_door_sensor/PlayerDoorSensorEntity.java).**
- **C1 — [Create SlidingDoorBlock](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/decoration/slidingDoor/SlidingDoorBlock.java).**
- **C2 — [Create SlidingDoorMovementBehaviour](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/decoration/slidingDoor/SlidingDoorMovementBehaviour.java).**

[L1]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockItem.java#L97
[L2]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksServerConfig.java#L108
[L3]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/LocksUtil.java
[L4]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java#L374
[L5]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/ServerLevelMixin.java#L25
[L6]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/DoorBlockMixin.java
[L7]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lockable.java
[L8]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/gradle.properties
[M1]: https://www.curseforge.com/minecraft/mc-mods/macaws-doors/files/7618714
[M2]: https://www.curseforge.com/minecraft/mc-mods/macaws-doors/files/6146379
[M3]: https://github.com/sketchmacaw/MacawsModsIssues/blob/master/changelogs/doors.txt
[M4]: https://github.com/sketchmacaw/MacawsDoors/tree/24b5b4ae1a93c60774f63bd620c53f009e0be7ae/1.20.4%20Forge
[D1]: https://github.com/Kitteh6660/DramaticDoors/blob/f2aaa3e7440393fa854b2df574f6ebe1fd9b298f/common/src/main/java/com/fizzware/dramaticdoors/blocks/TallDoorBlock.java
[D2]: https://github.com/Kitteh6660/DramaticDoors/blob/f2aaa3e7440393fa854b2df574f6ebe1fd9b298f/common/src/main/java/com/fizzware/dramaticdoors/blocks/ShortDoorBlock.java
[D3]: https://www.curseforge.com/minecraft/mc-mods/dramatic-doors
[Q1]: https://github.com/VazkiiMods/Quark/blob/c1bb06230edad49552296444a7b5706463e82252/src/main/java/org/violetmoon/quark/content/tweaks/module/DoubleDoorOpeningModule.java
[Q2]: https://github.com/VazkiiMods/Quark/blob/c1bb06230edad49552296444a7b5706463e82252/src/main/java/org/violetmoon/quark/base/network/message/DoubleDoorMessage.java
[B1]: https://github.com/Serilum/Double-Doors/blob/c0f7d50650142cc6f3e7c24ba2845056d8a83fc0/Common/src/main/java/com/serilum/doubledoors/util/Util.java
[B2]: https://github.com/Serilum/Double-Doors/blob/c0f7d50650142cc6f3e7c24ba2845056d8a83fc0/Common/src/main/java/com/serilum/doubledoors/mixin/BlockStateBaseMixin.java
[B3]: https://www.curseforge.com/minecraft/mc-mods/double-doors/files/9225692
[I1]: https://github.com/GeheimagentNr1/ManyIdeasDoors/tree/d63b22dd28c8645f870dc4a361dd8553c21ee91e
[I2]: https://github.com/GeheimagentNr1/ManyIdeasCore/blob/92be71ae2dcd0e42d9a5a5769cbfe1c157f29af3/src/main/java/de/geheimagentnr1/manyideas_core/elements/blocks/template_blocks/doors/BigDoor.java
[I3]: https://github.com/GeheimagentNr1/ManyIdeasCore/blob/92be71ae2dcd0e42d9a5a5769cbfe1c157f29af3/src/main/java/de/geheimagentnr1/manyideas_core/elements/blocks/template_blocks/multi_block/MultiBlock.java
[I4]: https://github.com/GeheimagentNr1/ManyIdeasDoors/blob/d63b22dd28c8645f870dc4a361dd8553c21ee91e/src/main/java/de/geheimagentnr1/manyideas_doors/elements/blocks/player_door_sensor/PlayerDoorSensorEntity.java
[C1]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/decoration/slidingDoor/SlidingDoorBlock.java
[C2]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/decoration/slidingDoor/SlidingDoorMovementBehaviour.java
