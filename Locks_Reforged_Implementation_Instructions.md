# Locks Reforged: automation, enchantment controls, and generated locks

## 1. Mission and scope

Implement a complete update to [otectus/locks-reforged](https://github.com/otectus/locks-reforged) with these player-facing outcomes:

1. Datapack functions, command blocks, server console, and operators can re-lock existing locks by block coordinates and reset a bounded arena area.
2. Server owners can disable all Locks Reforged enchantments or individual enchantments, and control how frequently enabled enchantments appear through the supported acquisition sources.
3. Naturally generated barrels can receive locks, enabled by default.
4. Naturally generated doors can receive locks, disabled by default.
5. These additions preserve existing keys, saved locks, multiplayer synchronization, and ordinary manual locking behavior.

Implement the feature, validation, documentation, and example datapack. Do not stop after producing another plan. Work in the current repository, follow its applicable agent instructions, inspect the current branch before editing, and preserve unrelated changes. Do not publish a release without the maintainer's instruction.

This brief targets the existing **Minecraft 1.20.1 / Forge 47.x / Java 17** codebase. A NeoForge port is outside this task. The user did not choose a release number: confirm the repository's release convention from the working branch and place the changelog under an unreleased heading until the intended version is established.

### Source baseline and limits

Reviewed on **October 22, 2026**, against `main` at commit **`51b7a7d93fffbeab4ee49883dc19b727c1b4273b`**. `gradle.properties` reports **1.7.5**. `CLAUDE.md` and `README.md` still show older versions; use build metadata and actual source as the baseline.

This is a source-grounded implementation brief. No build or in-game verification was performed while preparing it. Proposed command syntax, new configuration keys, and new classes below are requirements for the update, not claims that they already exist. Reconcile them with any changes made after the reviewed commit.

## 2. What already exists

| Area | Observed implementation | Required approach |
| --- | --- | --- |
| Lock data | `Lockable` describes a spatial lock covering a `Cuboid6i`; chunk capabilities store records and `LockableHandler` indexes loaded records. | Query and mutate this system. A chest's vanilla `Lock` NBT string is not a Locks Reforged lock. |
| Identity | `Lockable.id` identifies the placed record; `Lock.id` is the key credential. They are different concepts. | Preserve both during ordinary re-locking. Never identify separate placed records solely by their shared key credential. |
| State transitions | `LocksUtil.setLocked` closes doors when locking and changes the lock state. Observers handle persistence and packets. | Extend this transition path with safe session and container handling. Do not implement commands as direct field assignments. |
| Commands | No lock-management command registration was found in the reviewed source. | Add a server command tree under `/locks`. |
| Enchantment switches | `LocksServerConfig` already defines individual enable switches for all 12 enchantments. Their classes expose discovery/trade/book predicates; several effect consumers read the switches directly. | Preserve the existing keys, consolidate policy, and audit all acquisition and effect paths. Do not add duplicate switches. |
| Generated enchantments | `LocksConfig` already has `Generation Enchant Chance`, default `0.4`, and filters disabled enchantments after enchanting generated lock stacks. | Retain this option and add real source and per-enchantment prevalence controls. Filter candidates before selection. |
| Chest generation | `ChestPlacement` and `LocksUtil.createChestLockable` require a chest-type property and an unresolved loot table. | Generalize candidate resolution so barrels are not rejected by chest-only checks. |
| Doors | Manual placement, closing on re-lock, and an AI opening guard already exist. | Reuse those behaviors; add generation, correct geometry, and regression coverage. |
| Structure respawns | `RespawningStructuresCompat` already recreates chest locks after its optional callback. Its current cleanup removes loaded locks intersecting the structure bounds. | Share the new generation policy and narrow destructive cleanup; do not treat this integration as a new feature. |
| Tests | Existing JUnit tests target pure logic without a running Forge environment. `CLAUDE.md` explicitly describes this boundary. | Add pure policy tests and run actual client/server scenarios for world, item, menu, and mixin behavior. |

The 1.7.5 commit describes persistence and revision work deferred to a later update. Do not assume that work exists. This update must handle its own reset races and persistence requirements without silently taking on an unrelated world-storage rewrite.

## 3. Coordinate commands and datapack automation

### 3.1 Command contract

Register through Forge's server command registration event. Require permission level **2** for the entire administrative tree, including diagnostic queries. Use Brigadier position arguments and standard command-source dimension handling.

Implement this syntax; square brackets indicate optional arguments:

```text
/locks relock <pos> [keep|reroll]
/locks unlock <pos>
/locks query <pos> <exists|locked|unlocked|count>
/locks info <pos>

/locks area relock <from> <to> [keep|reroll]
/locks area unlock <from> <to>
/locks area preview <from> <to>

/locks ensure <pos> <lock_item>
```

| Command | Required behavior | Integer result |
| --- | --- | --- |
| `relock` | Set existing intersecting locks to locked. Default `keep` preserves their pin combination. | Number of distinct records whose persistent state or door state changed. |
| `relock … reroll` | Re-lock and explicitly replace the server-side pin combination while preserving the key credential, tier, pin count, owner, enchantments, and placement. | Number of records processed successfully; a one-pin lock still counts as a processed reset. |
| `unlock` | Set existing intersecting locks to unlocked. Do not open inventories, generate loot, play the minigame, or distribute items. | Number of distinct records changed. |
| `query … exists` | Test whether at least one lock record covers the position. | `1` if present, otherwise `0`. |
| `query … locked` | Test whether any covering record is locked. | `1` if any is locked, otherwise `0`. |
| `query … unlocked` | Test whether records exist and all covering records are unlocked. | `1` if true, otherwise `0`; absence is not an unlocked lock. |
| `query … count` | Count covering records, deduplicating chunk references. | Record count. |
| `info` | Print bounded, operator-facing diagnostics without secrets. | Number of records described. |
| `area relock/unlock` | Operate on distinct records whose complete bounding boxes are contained within the normalized inclusive region. | Sum using the corresponding point-command semantics. |
| `area preview` | Describe how many contained records are locked/unlocked and how many intersect the boundary and will be excluded. | Number of contained records eligible for mutation. |
| `ensure` | Re-lock existing covering locks, or create one plain lock of the specified registered lock-item type if none exists at a supported target. | Number changed/created; `0` when already satisfied. |

`ensure` is the explicit recovery path for arena systems that replace a chest and remove its old lock. Validate `<lock_item>` even when a lock is already present. Accept registered `LockItem` types, including valid custom types; reject air, picks, ordinary items, and malformed identifiers. The existing lock wins: this command must not replace its tier or enchantments. For creation, support a single chest, a verified double chest, a barrel, or a valid door leaf through the shared target resolver. Resolve the complete target footprint before creation; partial overlap with an existing spatial lock is an explicit error, not permission to add a duplicate or silently expand another record. Do not invent arbitrary cuboid placement through this command.

Ordinary `relock` must never create a missing lock, duplicate one, reroll by default, change its key, consume a player's item, refill a chest, or reset a boss. If `ensure` creates a genuinely new lock, it receives a new credential: the command cannot recover the identity or secret of a deleted record. State that limitation explicitly in documentation and feedback.

### 3.2 Coordinate and result semantics

- Support absolute coordinates, `~` coordinates, and normal Brigadier `^` coordinate behavior. Use the command source's level, position, and rotation; do not require `getPlayerOrException()`.
- `execute in <dimension> run locks …` must select that dimension. Identical coordinates in two dimensions must never collide.
- Point commands select records whose protected volume contains the block, so either half of a double chest or door works. A spatial lock covering additional blocks is changed as a whole; `info` must show those bounds.
- Region endpoints are inclusive and order-independent. Convert correctly to the repository's geometry representation; test negative coordinates and chunk edges.
- Deduplicate using placed-record identity, not `Lock.id`. Two different locks paired to the same key are still two targets.
- No matching record is an ordinary zero result. Invalid arguments, permission failures, unloaded required chunks, out-of-bounds coordinates, invalid geometry, and exceeded limits are explicit command errors.
- A zero result is not the same as Brigadier execution failure. `execute store result` records the change count; `execute store success` indicates whether the command ran without an error. Document this distinction.
- Use translatable feedback and command-source success/error channels. Respect vanilla feedback gamerules; do not broadcast a line per target or log every scheduled reset. A redundant `relock keep` should not emit lock sounds or dirty every chunk.

### 3.3 Loaded chunks, budgets, and preflight

The default command contract is **loaded chunks only, with complete preflight**. Do not silently load or generate terrain.

Add server settings for a maximum region volume, maximum intersected chunks, and maximum affected records. Suggested defaults are **1,048,576 blocks**, **64 chunks**, and **1,024 records**. Use checked `long` arithmetic for volume and chunk counts. Enforce a hard sane upper bound on configurable budgets.

Before mutation, require every chunk in the requested region and every chunk occupied by a selected record to be available at the necessary full-chunk state through a verified non-loading lookup. For point commands this includes neighboring chunks covered by the selected lock. Validate before any API that might load a chunk, including existing handler add/remove operations.

If a required chunk is absent, fail without changing any selected lock and report the missing chunk/dimension. Give the operator a concrete remedy: load the arena through their existing system or explicitly manage vanilla chunk tickets. Do not add a persistent force-loading subsystem or quietly leave tickets behind.

Collect candidates from the bounded chunk stores or an appropriate spatial index. Do not iterate every block in an arena to find locks, and do not repeatedly scan every loaded lock in the dimension. Preflight and commit execute synchronously on the server thread so an area command has a meaningful immediate result. Large jobs should be divided into several deliberate functions.

Preflight prevents normal validation failures from causing partial updates. Do not claim crash-atomic transactions across chunk files; normal Minecraft saving does not provide that guarantee. Unexpected commit failures must surface and report any completed changes honestly.

### 3.4 Shared mutation service

Introduce a small server-side service, for example `LockMutationService`, and a target resolver. Commands should only parse, authorize, invoke this service, and format results.

For each mutation:

1. Resolve the canonical current record and validate its bounds, live target blocks, and all occupied chunks. Reuse reconciliation where necessary, without loading neighbors.
2. Apply the reset/session policy before another interaction can commit.
3. Close relevant active inventory menus when newly locking a container, as described below.
4. Use the shared transition function to close doors and set locked state. Supply a nullable source entity for console/functions.
5. Update the lock's stack representation before observers serialize or send it. In the reviewed `Lockable.update`, observers are notified before `LockItem.setOpen`; correct this ordering or make the service publish a fully consistent snapshot.
6. Mark every occupied loaded chunk dirty and send the existing tracking-area update once per changed record. A combination-only reset also requires persistence even when the locked boolean remains unchanged.
7. Return structured counts and reasons for the caller. Keep public diagnostics separate from secret data.

Do not remove and re-add a lock merely to change its state. That can break IDs, keys, observer subscriptions, overlap rules, or inventory contents. Do not use `Lock.from(stack)` to reconstruct an existing lock during `keep`: it generates a new combination. Implement an explicit reroll operation that uses server entropy independent of public IDs, coordinates, and the public world seed. Preserve 1.7.5's secret separation and validation.

For `reroll`, make the permutation differ when more than one valid permutation exists, using bounded logic rather than unbounded retries. With one pin, reset sessions and keep the only valid permutation. Never print or send the permutation, server salt, or key credential in the new diagnostic commands.

### 3.5 Picking and inventory races

An arena reset must take effect even while another player is using it.

**Picking sessions:** invalidate all active sessions targeting an affected record on an explicit `relock`, including when it was already locked. An idempotent re-lock may cancel a session without counting as a persistent state change. Preserve the combination unless `reroll` was requested.

Add a server-side record revision/session generation, or an equivalent explicit invalidation mechanism, and check it before every pin attempt and before final unlock. The existing dimension, container ID, sequence, and object-identity checks remain necessary but are insufficient for an in-place reset of the same record. Ensure close callbacks and delayed packets cannot reopen the reset lock or charge extra durability. Re-locking a record must close every affected player's picking menu, not just the command invoker's. Treat revisions used for live sessions separately from any future persisted record-version scheme.

**Container viewers:** a lock applied after a chest/barrel menu opened must stop that menu from continuing to move items. Track the actual protected inventory position(s) associated with supported server menus. Close affected menus and preserve carried cursor stacks through normal container-close handling. Cover both halves of a double chest and two simultaneous viewers. Do not close every menu in the dimension or use distance as a substitute for inventory identity.

Revalidate access for supported container menus so a stale slot-click packet cannot bypass the reset. Preserve the existing Awareness-owner exemption, while closing the current view during reset is acceptable. Unrelated crafting screens and nearby unprotected inventories must remain open. Do not claim support for arbitrary custom remote menus without an adapter and an actual test.

Relocking an already-open door must physically close it even if its lock already reports locked. Preserve vanilla state updates and sound/game-event behavior. Unlocking only releases the lock; it does not force the door open.

### 3.6 Runnable datapack example

Deliver a small example under `examples/arena_reset_datapack/`, using **Minecraft 1.20.1 data-pack format 15**, plural `functions/` paths, and no leading slash in `.mcfunction` files. Verify the example by loading it in-game.

Include a documented setup function to run once:

```mcfunction
scoreboard objectives add locks_demo dummy
```

Include a reset function with configurable example coordinates:

```mcfunction
# data/locks_demo/functions/reset.mcfunction
# Call after your own boss and loot reset has completed.
execute in minecraft:overworld run locks relock 120 64 -30
execute in minecraft:overworld run locks relock 124 64 -30 reroll
execute in minecraft:overworld store result score #changed locks_demo run locks area relock 112 60 -40 128 72 -24
execute in minecraft:overworld store result score #locked locks_demo run locks query 120 64 -30 locked
```

Also show:

```mcfunction
# Use this deliberately if your reset deleted the old record.
execute in minecraft:overworld run locks ensure 120 64 -30 locks:iron_lock
```

Explain that arena chunks must already be loaded. Ordinary function calls use their command-source context, but scheduled functions do not retain an invoking player's context; use explicit dimensions and coordinates in this example. Show `/schedule function locks_demo:reset 300s replace` as a one-shot five-minute scheduling example, clearly labeling it as one-shot. An optional recurring wrapper must explicitly schedule itself again. Do not install a tick function that resets locks constantly. No fake player, player selector, or held key is required.

## 4. Complete enchantment controls

### 4.1 Preserve and strengthen the existing switches

Retain all existing `Enable …` keys under the server config's enchantment section. Add a master **`Enable Locks Enchantments`**, default `true`. Effective enablement is the master switch AND the existing individual switch.

Disabled means:

- The enchantment does not enter supported random acquisition pools.
- It provides no gameplay effect on existing locks, items, or books applied by commands or other mods.
- Normal enchanting/anvil operations cannot newly add or increase the disabled enchantment.
- Its registry entry remains present and existing item NBT remains intact. Re-enabling restores the saved enchantment; no world-wide inventory cleanup or destructive migration occurs.
- Repairing or renaming an existing disabled-enchanted item is still allowed, preserving its NBT. Do not reject every anvil operation just because the input contains a disabled enchantment.

Introduce one `EnchantmentPolicy` abstraction and route the existing class predicates and all effect lookups through it. Audit `LockPickingContainer`, `LockPickItem`, `LocksForgeEvents`, Awareness ownership checks, explosion resistance, and `ShockingHelper`. Avoid a master toggle that only hides enchantments while old directly-read booleans continue applying effects. The master and Shocking-specific switch must also dominate the optional "all locks shock" behavior.

### 4.2 Separate frequency from strength

Keep acquisition frequency and effect strength separate, and describe each control accurately:

| Control | Meaning | Default |
| --- | --- | --- |
| Existing `Generation Enchant Chance` | Chance that a newly generated lock attempts enchantment selection. Applies equally to eligible generated chest, barrel, and door locks. | Preserve `0.4` and its existing common-config location. |
| New per-source `Appearance Multiplier` | Multiplies the total selection weight of Locks Reforged enchantments relative to other candidates for that source. | `1.0` for each source. |
| New per-enchantment `Acquisition Weight Multiplier` | Adjusts an individual enchantment's weight inside eligible pools. | `1.0` for all 12. |
| New wandering-trader `Lock Enchant Chance` | Whether a newly created lock offer attempts to enchant its item. | `1.0`, retaining the existing enchanted-offer intention. |
| Existing effect tuning | Changes power, damage, wear, or counterplay after an enchantment is present. | Preserve current values. |

Use finite, validated multipliers in `[0.0, 100.0]`; zero excludes that enchantment/group from **random acquisition** without disabling existing effects. A multiplier is not a percentage: with weights 1 and 3, the selections are approximately 25% and 75% among those two eligible candidates. Multiplying every candidate in a pool by the same positive factor does not change relative probabilities. Absolute frequency on generated locks is controlled by the existing chance setting, and trader lock frequency by its new chance setting.

Provide source controls for `enchanting_table`, `random_loot`, `villager_books`, `wandering_trader_locks`, and `generated_locks`. Each source has an `Enabled` switch, default `true`, and the appearance multiplier above. The generated-lock source switch affects enchantments, not whether a lock is placed. The trader enchantment source switch affects enchantment acquisition, not the existing trade-category switch that decides whether locks are sold.

All new enchantment tuning belongs to the authoritative server config except the retained generation probability. Do not duplicate `Generation Enchant Chance` under another file or silently change which existing value wins. Publish a compiled immutable effective policy for generation threads and reset that policy between server/world lifecycles.

### 4.3 Inventory of enchantments

Use these exact registry IDs and preserve their baseline levels and compatibility rules:

| ID | Applied to | Max level | Current rarity |
| --- | --- | --- | --- |
| `locks:shocking` | Lock | 5 | UNCOMMON |
| `locks:sturdy` | Lock | 3 | RARE |
| `locks:complexity` | Lock | 3 | VERY_RARE |
| `locks:silent` | Lock | 1 | UNCOMMON |
| `locks:auto_pick` | Lock | 3 | VERY_RARE |
| `locks:reinforced` | Lock | 3 | RARE |
| `locks:awareness` | Lock | 1 | VERY_RARE |
| `locks:finesse` | Lock pick | 3 | RARE |
| `locks:attunement` | Lock pick | 2 | VERY_RARE |
| `locks:grounded` | Lock pick | 3 | RARE |
| `locks:quiet_hand` | Lock pick | 1 | UNCOMMON |
| `locks:last_catch` | Lock pick | 1 | VERY_RARE |

Keep Silent/Shocking, Auto-Pick/Complexity, and Finesse/Last Catch incompatibilities. Auto-Pick is currently a lock enchantment; do not move it to picks as an incidental redesign.

### 4.4 Acquisition-source audit and implementation

Inspect the exact mapped 1.20.1 implementations before choosing hooks. Changing an enchantment's rarity does not necessarily affect every acquisition source: some use weighted candidates and others choose uniformly. Merely overriding `isDiscoverable`, `isTradeable`, or `isAllowedOnBooks` cannot implement numeric prevalence.

Use a source-aware selection policy with this conceptual weighting:

```text
effectiveWeight = sourceBaselineWeight
                * sourceAppearanceMultiplier
                * enchantmentAcquisitionMultiplier
```

For a source that is uniform in vanilla, its baseline weight is equal for every candidate. For vanilla weighted selection, retain its original weights. Leave other mods' and vanilla enchantment weights unchanged. Remove disabled or zero-weight entries before compatibility filtering/selection rather than rolling them and stripping them afterward. Preserve cost limits, treasure eligibility, item applicability, allowed levels, and mutual exclusions.

| Path | Required behavior |
| --- | --- |
| Generated locks | Replace both duplicated enchantment blocks in `getRandomLock` and `getLockForLootValue` with one policy-aware helper. Apply the existing probability once per lock. |
| Enchanting table | Tune Locks candidates for books, locks, and picks while preserving ordinary enchanting costs, preview consistency, and unrelated enchantments. |
| Random loot enchantments | Cover the relevant random-enchantment and enchant-with-levels paths, including random enchanted books. Preserve the loot context RNG and unrelated table behavior. |
| Librarian books | Apply policy to newly generated random book offers. Do not replace every librarian trade list or mutate existing saved offers. |
| Wandering trader locks | Generate the offer through a source-aware factory instead of assuming the current `EnchantedItemForEmeralds` wrapper applies all new settings. A skipped enchantment produces the intended plain-lock offer with a sensible base price, not an enchanted surcharge. |
| Anvils | Enforce enabled/application policy for new enchantments and level increases, while keeping repair, rename, existing NBT, and the pick-stack protection intact. Frequency weights do not randomly reject a deliberately applied enabled book. |
| Explicit commands or fixed datapack items | Preserve administrator-authored NBT; disabled effects remain inert. Document that frequency controls govern random acquisition, not arbitrary external item creation. |

When no eligible candidate remains, return a valid unenchanted item or an appropriate non-enchanted-book fallback; never produce a zero-enchantment enchanted book, invalid trade, exception, or reroll-until-success loop. Preserve configured currency, count, uses, and XP for trades. Existing offers are not erased; their disabled effects remain inert and normal application restrictions still apply.

Prefer suitable Forge hooks. If a narrow mixin is necessary for a selection path without an event, constrain it to this policy and preserve original behavior when all settings are at defaults. Avoid a broad overwrite of vanilla enchanting logic and avoid changing global enum rarity weights. Do not implement frequency using random booleans in discovery predicates: those predicates may be called repeatedly for preview and selection.

If source context must be propagated through shared enchanting helpers, make it scoped and exception-safe, restore it in `finally`, and prevent worldgen threads or nested calls from leaking context into each other. Defaults should retain each source's baseline distribution. Add debug diagnostics that identify which source and policy rejected a candidate without dumping item secrets or spamming normal play.

### 4.5 Reloading and user-facing clarity

- Handle actual Forge config load/reload events. `/reload` rebuilds datapack-dependent state; it is not a promise that arbitrary TOML edits have been re-read.
- Rebuild effective policies atomically when their inputs change. Do not leave partially updated mutable maps visible to generation threads.
- Invalidate active picking sessions when a reload changes gameplay-effective enchantment behavior; the current menu caches several levels on construction.
- New acquisition settings affect future generation and future offers. They do not reroll explored loot, existing locks, or saved trades.
- Synchronize the presentation data the client needs through existing server-config mechanisms or a small explicit policy packet. Avoid stale client previews and never trust client policy for server decisions.
- Explain disabled enchantments on existing stacks with a concise tooltip, if practical, without deleting them. Honor existing HUD privacy/display toggles.

## 5. Barrels, doors, and common generation policy

### 5.1 Configuration and defaults

Preserve existing generation keys and chest behavior. Put the new target-generation settings beside the existing generation policy in `locks-common.toml`, using the server host's effective values for world generation. Add independent target categories, clearly describing that these switches control **automatic generation**, not manual placement, existing protection, or administrative `ensure`.

| Setting | Default | Semantics |
| --- | --- | --- |
| Generate chest locks | `true` | Preserve current eligible-chest behavior. |
| Generate barrel locks | **`true`** | Include eligible naturally generated loot barrels. |
| Generate door locks | **`false`** | Opt-in locks on qualifying generated structure doors. |
| Existing `Lock Generation Chance` | Preserve configured value; fresh default `1.0` | Base probability for eligible containers. |
| Barrel generation chance override | `-1.0` | `-1` inherits the existing base probability; otherwise `[0,1]`. |
| Barrel requires loot table | `true` | Match chest generation's unresolved-loot eligibility. `false` permits other barrels only during verified generation/respawn passes. |
| Door generation chance | `0.10` | Per canonical door leaf, only when door generation is enabled. |
| Door structure-only eligibility | `true` | Keep automatic locking within verified generated structures. |
| Door generated locks / weights | Wood, copper, iron / `4,3,1` | A modest independent weighted pool because a door has no own loot table. |
| Door structure allow/deny lists | Empty | Empty allowlist means all eligible structures; deny entries win. |
| Generation dimension denylist | Empty | Suppress new automatic generation in excluded dimensions. |
| Container loot-table denylist | Empty | Let pack authors exclude starter/reward tables without disabling manual locks. |
| Automatic generation block blacklist tag | Empty | Exclude specific block types; blacklist wins over category inclusion. |

Use proper namespaced IDs and tags with explicit matching semantics, not substring guesses. Reuse existing generation-list validation infrastructure where possible. Barrel generation enabled does not promise a lock on every barrel: chance, eligible loot table, value threshold, exclusions, and existing locks still apply.

Keep existing configuration values when upgrading. Missing barrel settings initialize to enabled; missing door settings initialize to disabled. Do not relock already-explored areas when a player installs the update or changes a setting. Do not add automatic retro-generation to chunk-load events.

### 5.2 Shared candidate model

Refactor chest-specific creation into a shared resolver/factory that receives the actual generation context, determines target kind and canonical position, calculates protected bounds and presentation transform, and selects a lock according to the relevant policy.

Keep geometry, eligibility, tier choice, enchantment choice, and registration separate enough to test. Carry a reason when a candidate is rejected, such as `disabled_category`, `no_loot_table`, `excluded_table`, `below_value_threshold`, `chance_failed`, `existing_lock`, `unsupported_geometry`, or `unavailable_chunk`.

Use the same rules for ordinary worldgen and supported structure respawns. Commands share geometry and mutation services but are explicit operator actions: `ensure` does not make a random generation roll or require a loot table. Existing manual-placement restrictions and maximum lockable volume still apply to creating a new lock.

Preserve the registered `locks:lock_chests` feature and `locks:chest` placement IDs, or provide compatibility aliases, so existing datapacks continue to work. Internal class names may become more general. The current biome modifier runs at `top_layer_modification`; preserve its intended late placement timing and verify candidate discovery against actual vanilla and modded structure ordering.

### 5.3 Barrel behavior

- Recognize `BarrelBlock` and explicitly supported barrel adapters/tags. A tagged block must also expose the required loot/container interface; a tag alone is not permission to cast an arbitrary block entity.
- Use a barrel's own loot-table reference for the existing loot-value estimator. Do not unpack or replace loot to decide the lock tier. Keep low-value no-lock behavior and the existing fallback when valuation is unavailable.
- Cover all six facing directions. Reuse or correct `Transform` handling so top- and bottom-facing barrels have visible, selectable locks at the appropriate face.
- Use the actual barrel block position as the one-block protected volume. Rendering, picking hitboxes, HUD, and authoritative protection must agree.
- Preserve inventory contents, unresolved loot-table ID, loot seed, custom name, and other block-entity data. A re-lock operation changes none of them.
- Verify access denial from either hand, keys/keyrings, Awareness, hopper operations, already-acquired item-handler capabilities, block breaking, explosions, and Carry On where enabled. The existing `getCapability` veto may not revoke a handler another mod already cached; test that case and fix narrowly if it bypasses protection.
- Lootr containers must retain their own per-player loot semantics. A Locks lock remains shared world state unless a separate integration explicitly implements per-player locks; do not claim that Lootr makes it per-player.

### 5.4 Door behavior

Doors have no block entity. Adding another filter to the chest block-entity stream will not generate any door locks.

Implement a bounded generation-time discovery path for door states. A suitable approach is to inspect generated chunk sections once at the existing late generation stage, skip palettes that contain no eligible door block where the mapped API supports this, and restrict positions to qualifying structure pieces. Another suitable approach is collecting actual door placements during structure generation and processing them after both halves exist. Choose the smallest correct approach after inspecting the mapped engine and prove its coverage.

Do not scan every block in every loaded chunk on tick or on every reload. Do not assume `StructureTemplateMixin` alone covers procedural structures. If structure membership is used, resolve actual piece bounds or placement provenance; a structure's large overall bounding box should not accidentally include unrelated terrain doors.

Required geometry and behavior:

1. Normalize either half to the lower block. Verify that the upper and lower halves are a valid matching pair before creating a lock.
2. Default to **one record per door leaf covering both vertical halves**. Adjacent paired doors remain two explicit leaves unless a future supported grouping rule is enabled. This avoids ambiguous door-pair detection and makes the probability unit clear.
3. Deduplicate discovery from both halves and overlapping structure hooks. Roll chance once per canonical leaf per placement pass.
4. Support all horizontal facings, both hinges, initially open/closed states, and initially powered states. Install the lock through the shared transition path so an open door closes.
5. Keep the lock reachable and pickable from both useful sides of the doorway through block interaction, even if the visual attachment is on one face. A generated lock must never be a hidden, unselectable progression blocker.
6. Verify wooden doors and iron doors. An unlocked iron door still follows its established redstone/interaction rules; do not accidentally convert it into a wooden door.
7. Preserve the existing AI-opening and redstone protections while locked, normal closing behavior, and Awareness-owner behavior. Unlocking must restore the expected vanilla response to existing or changed power without leaving a permanently stuck state.
8. Handle missing/replaced halves without ghost locks or duplicate drops. Normal open/close, hinge, and power changes must not remove a valid lock.

Natural door tiers use the separate weighted pool above. Do not search nearby containers to guess loot value or consume a hidden chest's loot. Preserve ordinary pickability with the supplied defaults. Warn in configuration comments that enabling door generation can affect village access and progression; the default remains off.

For modded doors, support verified `DoorBlock` subclasses and explicit adapters. Custom multi-block door systems that bypass vanilla state/opening APIs need dedicated compatibility work; do not advertise universal support after checking only tags.

### 5.5 Chunk boundaries, lifecycle, and async generation

Keep the current distinction between ProtoChunk storage, full chunks, and the main-thread handler. Generation can occur off-thread, including with C2ME. Worker threads may build candidate data and write supported chunk-local pending data; global handler mutation, session handling, packets, and world-sensitive final transitions must happen on the server thread.

Do not call main-thread-only world APIs from a worldgen worker or block the server thread waiting on generation work that requires it. Preserve the existing handling for `ImposterProtoChunk` so generated records are not stranded in a pending list that will never drain again.

Use one canonical owner/position for double chests and doors. Neighbor chunks must not reroll the same target and attach a second lock. Missing counterpart geometry is deferred within a bounded generation lifecycle or skipped with a reason; never force-load distant chunks to complete it. Ensure pending registrations are not lost on unload, server stop, or a failed add.

When initially generated locks are finalized into the live world, enforce closed-door and observer/persistence invariants before players can interact. Validate lifetime and bounds again when deferred work runs.

## 6. Compatibility and closely related refinements

These are part of the update because they directly affect the requested reset and generation behaviors. Keep unrelated redesigns out of the patch.

### 6.1 Respawning Structures

Extend `RespawningStructuresCompat` to the shared chest/barrel/door generation system while retaining its optional dependency behavior.

The current implementation removes every loaded lock intersecting the overall structure bounds before recreating chest locks. Replace that broad deletion with provenance-aware or verified-target cleanup. Preserve player-added locks and locks spanning outside the regenerated footprint unless the integration has concrete evidence that their protected targets were replaced and removal is required.

Add optional persisted origin metadata for newly created records, such as `PLAYER`, `WORLDGEN`, `COMMAND`, `STRUCTURE_TEMPLATE`, and `LEGACY_UNKNOWN`. Missing metadata is legacy/unknown, not proof that a record was generated. Preserve metadata through storage, Carry On, and structure capture/placement, with explicit rules for a newly placed template instance.

When a respawn keeps a compatible target and its existing generated record, reset that record through the mutation service. When an incompatible target is replaced, clean up only the proven affected generated record, without dropping duplicate items, and generate a valid new record. Old unknown records require conservative handling; never infer origin from a missing owner or from being inside a structure.

Do not unconditionally remove a record and then discover that new generation is disabled. Repeated callbacks must not accumulate locks, loot changes, or registrations. Verify the actual optional mod's current callback signature when implementing; source comments are not a substitute for testing the installed compatible version.

### 6.2 Double chests and Lootr

The existing code changes double-chest handling based on whether Lootr is installed at all. Audit this: detection should describe the actual target's container semantics, not globally assume every chest in a Lootr modpack is an independent half. Preserve one lock for a normal joined chest and the appropriate behavior for real Lootr targets. Test mixed normal/Lootr containers in the same world.

### 6.3 Removal and arena persistence

The existing `Allow Removing Locks` option permits players to remove an unlocked lock. A coordinate re-lock command cannot act on a removed record. Document this alongside `ensure`, and show arena authors how to combine their intended removal policy with resets.

Do not silently set the global removal switch to false, make all locks permanent, or erase dropped lock items. A future per-arena non-removable profile is a separate enhancement; the current explicit `ensure` behavior is sufficient and predictable.

### 6.4 Validation and diagnostics

Harden generation-list parsing while touching it. Validate item IDs, actual lock-item types, nonnegative finite weights, aligned lists, valid thresholds, and total-weight overflow. Treat zero weights as excluded and handle an empty effective pool safely. Log actionable diagnostics once per bad configuration, naming the rejected key/value, and retain the last valid policy on a failed reload where possible.

`/locks info` should show dimension, target coordinates, record ID, bounds, locked state, lock item type, pin count, supported target kind, origin if known, and effective enchantment enabled/disabled status. Do not expose pin order, salts, credential IDs, full serialized stacks, or raw owner UUIDs. Honor the existing ID-hiding setting or clearly separate privileged record identifiers from hidden key credentials.

`area preview` should explain boundary exclusions, making it possible to choose a region without accidentally changing a spatial lock that extends beyond it.

The documented zombie door-breaking gap is worth fixing if the door-generation pass exposes it: use a narrow mob-door-break hook honoring the existing protection policy, and test that ordinary unprotected doors still behave normally. Do not claim protection against every mod that directly replaces blocks.

## 7. Suggested implementation structure

Use names appropriate to the repository; these are proposed responsibilities, not mandatory abstraction layers.

| Component | Responsibility |
| --- | --- |
| `common/command/LocksCommands` | Brigadier registration, permissions, arguments, feedback, result values. |
| `common/service/LockTargetResolver` | Canonical target geometry and supported container/door adapters. |
| `common/service/LockMutationService` | Loaded-chunk preflight, state transitions, revisions, menu/session invalidation, persistence, synchronization. |
| `common/enchantment/EnchantmentPolicy` | Enablement, acquisition source, weights, effect gating, immutable effective configuration. |
| `common/worldgen/LockGenerationPolicy` | Category eligibility, exclusions, probabilities, tier selection, rejection reasons. |
| Existing worldgen classes | Candidate discovery and registration using the shared policy. Preserve old public resource IDs. |
| `Lockable` and storage serialization | Backward-compatible optional origin/revision metadata where required; consistent notification order. |
| Existing compatibility helpers | Reuse policy and services rather than maintaining separate chest-only copies. |

Likely existing files to change include:

```text
src/main/java/melonslise/locks/common/event/LocksForgeEvents.java
src/main/java/melonslise/locks/common/config/LocksConfig.java
src/main/java/melonslise/locks/common/config/LocksServerConfig.java
src/main/java/melonslise/locks/common/util/LocksUtil.java
src/main/java/melonslise/locks/common/util/Lock.java
src/main/java/melonslise/locks/common/util/Lockable.java
src/main/java/melonslise/locks/common/capability/LockableHandler.java
src/main/java/melonslise/locks/common/capability/LockableStorage.java
src/main/java/melonslise/locks/common/container/LockPickingContainer.java
src/main/java/melonslise/locks/common/enchantment/*.java
src/main/java/melonslise/locks/common/item/LockPickItem.java
src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java
src/main/java/melonslise/locks/common/worldgen/LockChestsFeature.java
src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java
src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java
src/main/java/melonslise/locks/mixin/DoorBlockMixin.java
src/main/resources/locks.mixins.json
src/main/resources/assets/locks/lang/en_us.json
```

Only the packaged mixin manifest under `src/main/resources` is relevant. Register any required new mixins there and verify their mapped targets. Keep optional integration classes from loading when their mods are absent. Do not introduce client-only class loading into a dedicated-server service.

### Implementation order

1. Record the actual branch/SHA and baseline build/test status. Read current instructions and the relevant existing tests.
2. Implement canonical queries, loaded-chunk preflight, and the shared mutation/session service.
3. Add commands and verify a real datapack reset on a dedicated server.
4. Consolidate enchantment policy, add prevalence configuration, and wire each supported acquisition/effect path.
5. Generalize generated containers and implement barrel defaults without changing existing chest eligibility.
6. Add bounded opt-in door generation, correct geometry, and ensure placement finalization closes doors.
7. Update optional respawn integration and related persistence/duplicate handling.
8. Run the focused test matrix, update documentation, and report exactly what was verified and what remains blocked.

Do not skip the session/persistence work to get the command registered quickly. Do not declare completion because compilation passes.

## 8. Verification and acceptance criteria

### 8.1 Automated tests suited to this repository

Add focused JUnit tests for pure logic. Keep tests deterministic and independent of a running Minecraft client:

- Coordinate normalization, contained-versus-intersecting region selection, deduplication by record identity, and checked volume/chunk limits.
- Result-count policy for missing targets, no-op re-locks, changed records, one-pin rerolls, and mixed locked/unlocked groups.
- Reset generations reject pre-reset attempts, including a reset that leaves the same record locked with the same combination.
- Combination reroll preserves credential and length, validates permutations, copies arrays defensively, and cannot be derived from public record IDs.
- Enablement precedence and effect gating for all 12 enchantments; source disable and weight-zero semantics remain distinct from effect disable.
- Weighted selection handles empty pools, fractional weights, zero weights, invalid inputs, and incompatibilities. Use supplied deterministic RNG values to test interval boundaries; avoid flaky statistical thresholds.
- Generation eligibility for chest/barrel/door categories, default values, exclusions, loot thresholds, canonical halves, and duplicate candidates.
- Serialization defaults for old records without new metadata and round trips for new optional metadata, where the existing test runtime supports the data classes involved.

Do not force `ItemStack`, registries, live config specs, menus, or `Level` construction into plain JUnit if they require Forge bootstrap. Exercise those in the existing development runtime. Add a Forge integration harness only if the branch already provides one or the added infrastructure has a clear payoff; do not falsely label a pure-policy test as an in-game test.

### 8.2 Required in-game matrix

| Area | Scenarios | Pass condition |
| --- | --- | --- |
| Command sources | Operator, console, command block, `.mcfunction`, scheduled function, unauthorized player | Authorized non-player execution works; ordinary players cannot invoke admin operations. |
| Coordinate handling | Absolute, relative, local coordinates, negative positions, custom dimension, reversed region endpoints | Correct records selected in the correct dimension. |
| Results | No lock, already locked, newly locked, query absence, mixed area, boundary-spanning record | Documented result/success values; no hidden partial selection. |
| Chunk safety | One occupied chunk unloaded, cross-chunk double chest, region over budget | Explicit failure before mutation; no unexpected chunk generation or tickets. |
| Reset races | Two players picking; reset before final pin; late/duplicate packet; close-after-reset | No stale unlock, extra wear, crash, or stuck UI. |
| Open inventories | Chest, double chest, barrel; cursor stack; two viewers; queued slot click | Protected viewers close safely; no item loss/duplication or continued unauthorized transfer. |
| Persistence | Save/restart, unload/reload in either chunk order, repeated 100-cycle arena reset | State, keys, enchantments, origin, and counts remain correct; no ghost/duplicate locks. |
| Creation recovery | Existing compatible record, missing record, invalid item, replaced target, open door | `ensure` preserves existing records or creates exactly one valid new lock. |
| Enchantment disable | Master off; each individual off; existing items; explicit NBT; Shocking override | No disabled effect or supported new application; NBT and registry IDs survive re-enable. |
| Prevalence | Each source at default, zero, reduced, increased weights; no candidates; modded enchantment present | Settings apply to the stated source without deleting unrelated enchantments or creating invalid items/offers. |
| Enchanting/anvil | Books, picks, locks, preview/result, repair, rename, multi-pick stack | Correct availability and application; stack and cost protections preserved. |
| Barrels | Natural loot barrel; low-value barrel; no-loot barrel; player barrel; six facings | Defaults and thresholds honored; no surprise locking of player storage or loot changes. |
| Doors disabled | Fresh world with default settings | No automatically generated door locks; manual door locks remain functional. |
| Doors enabled | Vanilla procedural/template structures, upper/lower half, hinges, all facings, paired leaves, powered iron door | One record per selected leaf, visible/pickable from useful sides, both halves protected. |
| Door protections | Villager, player, keyring, Awareness owner, redstone, zombie if fixed | Correct protections while locked and normal documented behavior after unlocking. |
| Automation protection | Hopper push/pull, a cached item handler, supported transport mod | No lock bypass while protected; access recovers correctly after unlocking. |
| Optional integrations | Without optional mods; Lootr mixed with normal chests; Curios; Carry On; Respawning Structures | No hard dependency, stale records, lost keys, per-player loot corruption, or duplicate locks. |
| Async generation | C2ME representative generation/load/respawn pass | No deadlock, off-thread handler mutation, lost deferred registration, or repeated roll. |
| Config lifecycle | Existing config upgrade, config reload, datapack reload, two worlds in one client session | Old values preserved, correct defaults, no policy leakage or stale cached effects. |

Use a representative heavy modpack for a bounded performance check. Measure the newly added generation work and an area command near the configured limit. Door generation disabled should avoid its scan entirely. Do not run costly world scans from interaction handlers or repeated reload passes.

Run the appropriate existing Gradle commands with Java 17, including `./gradlew test` and `./gradlew build`. Run data generation if its inputs changed, inspect generated resource diffs, and boot a dedicated server to catch mixin/classloading failures. Perform the relevant in-game scenarios above; successful compilation alone does not prove them. If a runtime or optional mod is unavailable, name the exact unverified scenario in the completion report.

## 9. Documentation and delivery

Deliver the implementation together with:

1. A player/server-owner guide describing point commands, area containment, command results, permissions, dimensions, loaded-chunk requirements, and `keep` versus `reroll`.
2. The loadable 1.20.1 example datapack and a short README explaining invocation, one-shot scheduling, reset ordering, and `ensure` identity limitations.
3. A configuration table showing which file owns each option, defaults, reload behavior, random-acquisition versus effect disable, and how weight multipliers differ from absolute probabilities.
4. A migration note: existing config keys/IDs persist; barrels default on for future eligible generation; doors default off; existing worlds are not automatically scanned or relocked.
5. Updated `README.md`, `CURSEFORGE_DESCRIPTION.md`, `CHANGELOG.md`, and relevant `KNOWN_ISSUES.md` entries. Correct stale version and protocol claims using actual build metadata. Do not mark manual scenarios tested unless they were run.
6. Tests, exact validation commands/results, any remaining compatibility boundaries, and a concise file-change summary.

If packet layouts change, update protocol negotiation from the reviewed version **4**, require compatible client/server versions, and explain the change. Do not bump the protocol solely because server-only commands were added. Preserve old save decoding for optional metadata; document any stronger migration if it becomes necessary rather than implying downgrade safety.

### Definition of done

An arena author can call a function after their existing loot/boss reset and reliably restore locked chests and barrels without a player present. Re-locks keep existing keys valid, cancel stale interactions, persist across restart, and give useful command results. Enchantment settings control both effects and all explicitly supported acquisition paths with clear frequency semantics. New-world loot barrels can generate locks with default settings; doors never do until enabled. The example datapack works, the relevant server/client behavior has been exercised, and the final report distinguishes passing tests from unverified integrations.

## 10. Source references

Repository observations above come from these primary sources at the reviewed commit; implementation proposals are specified in the preceding sections.

- [Issue #13: coordinate-based arena re-lock request](https://github.com/otectus/locks-reforged/issues/13)
- [Reviewed 1.7.5 commit and deferred-work notes](https://github.com/otectus/locks-reforged/commit/51b7a7d93fffbeab4ee49883dc19b727c1b4273b)
- [Build version and target](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/gradle.properties)
- [Repository conventions and test boundary](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/CLAUDE.md)
- [Existing server enchantment and gameplay settings](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksServerConfig.java)
- [Generation probability and lock selection](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksConfig.java)
- [Lock state transitions and chest factory](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/LocksUtil.java)
- [Chest candidate discovery](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java)
- [Picking session and unlock behavior](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/container/LockPickingContainer.java)
- [Loaded-record index and persistence notifications](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/LockableHandler.java)
- [Existing Respawning Structures integration](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java)
- [Existing door-opening guard](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/DoorBlockMixin.java)
- [Recorded runtime verification status and known limitations](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/KNOWN_ISSUES.md)
- [Mojang's Java 1.20 technical notes: data-pack format 15](https://feedback.minecraft.net/hc/en-us/articles/16499677456781-Minecraft-Java-Edition-1-20-Trails-Tales)
- [Mojang's Java scheduling/time-unit notes](https://feedback.minecraft.net/hc/en-us/articles/360027306551-Minecraft-Village-Pillage-1-14-0-Java)
