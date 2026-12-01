# Locks Reforged — Reliable Lock Generation in Apotheosis and Modded Structures

**Implementation handoff | Proposed next update: 1.7.5**  
**Target:** Minecraft 1.20.1, Forge 47.x, Java 17  
**Source reviewed:** `otectus/locks-reforged` `main`, tree `51b7a7d93fffbeab4ee49883dc19b727c1b4273b` (26 October 2026). External compatibility evidence comes from Apotheosis and Placebo's **1.20 branches**, not their newer 1.21/26.x implementations.  
**Task type:** Investigate and implement; this document proposes changes but does not claim they have been coded or runtime-tested.

## 1. Objective and non-negotiable outcomes

Fix reports that Apotheosis towers, rogue-spawner rooms and other modded structures contain loot chests without Locks Reforged locks. Do so at the **loot classification and generation-lifecycle layers**, rather than adding a fragile Apotheosis-only special case.

Acceptance outcomes:

1. A newly generated **eligible** container receives exactly one lock according to the configured generation chance and tier-selection policy, regardless of whether its loot table is vanilla or modded.
2. Apotheosis's real 1.20.1 custom loot tables no longer produce a false value of zero just because they contain non-vanilla entry serializers.
3. Vanilla chests, trapped chests and barrels work; compatible modded chests/barrels can participate through conservative, documented classification or adapters.
4. The final pass handles deferred block-entity NBT and generation paths missed by the existing biome feature, without locking player-placed containers in previously explored chunks.
5. No duplicate locks, spontaneous re-locking, premature loot rolls, global tick scans, worldgen deadlocks, accidental chunk generation, broken locks/keys, or regression to the C2ME fixes.
6. Existing saves/configs remain readable. Existing chunks are **not** retroactively modified unless an administrator deliberately requests that separately.

## 2. Verified root cause: Apotheosis loot is incorrectly valued at zero

### 2.1 Exact code path

The current path is:

`locks:lock_chests` biome modifier (`top_layer_modification`) → `ChestPlacement#getPositions` → `LockChestsFeature#place` → `LocksUtil#createChestLockable` → `LootValueCalculator#getLootValue` → `LocksConfig#getLockForLootValue`.

The relevant evidence:

| File | Observed behavior | Consequence |
| --- | --- | --- |
| [`ChestPlacement.java`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java) | Requires `ChestBlock.TYPE`, `RandomizableContainerBlockEntity`, and a non-null `lootTable` at scan time. | Barrels, many custom containers, pending/incomplete block entities and already-filled containers are excluded. |
| [`LocksUtil.java`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/util/LocksUtil.java) | `createChestLockable` repeats the same restrictions and returns `null` when selected lock stack is empty. | Relaxing only the placement modifier will **not** fix generation. |
| [`LocksConfig.java`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/config/LocksConfig.java) | Loot-scaled locks are **enabled by default**; first default tier is value `3.0`; `getLockForLootValue(0)` returns `ItemStack.EMPTY`. | A zero estimate results in no lock despite `Lock Generation Chance = 1.0`. |
| [`LootValueCalculator.java`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/util/LootValueCalculator.java) | Switch handles vanilla `item`, `loot_table`, tag and composition types. For unknown types without `children`, estimates `0.0`; `normalizeType` strips the namespace. | `placebo:stack_entry` and Apotheosis's own entry types contribute zero, not an “unknown value” signal. |
| [`StructureTemplateMixin.java`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java) | Saves/places an existing custom `Lockables` list in a structure template. | This does **not** automatically create locks on ordinary chests in templates lacking that list. |
| [`add_lock_chests.json`](https://github.com/otectus/locks-reforged/blob/main/src/main/resources/data/locks/forge/biome_modifier/add_lock_chests.json) | Injects a biome-generation feature at `top_layer_modification`. | Provides one main generation pass, not a guarantee about later placements, postponed NBT or explicit structure regeneration. |

### 2.2 Concrete Apotheosis reproduction fixtures

The following loot tables were read from [`Shadows-of-Fire/Apotheosis`, branch `1.20`](https://github.com/Shadows-of-Fire/Apotheosis/tree/1.20/src/main/resources/data/apotheosis/loot_tables/chests). All their top-level entries have unsupported types and no `children` for the current calculator to traverse:

| Loot table (`apotheosis:chests/…`) | Custom entries in source | Existing computed value, assuming the shown definitions |
| --- | --- | --- |
| [`chest_valuable`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/loot_tables/chests/chest_valuable.json) | 27 `placebo:stack_entry`, 1 `apotheosis:random_gem`, 1 `apotheosis:random_affix_item` | `0.0` |
| [`spawner_brutal`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/loot_tables/chests/spawner_brutal.json) | 21 `placebo:stack_entry` | `0.0` |
| [`spawner_brutal_rotate`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/loot_tables/chests/spawner_brutal_rotate.json) | 21 `placebo:stack_entry` | `0.0` |
| [`spawner_swarm`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/loot_tables/chests/spawner_swarm.json) | 22 `placebo:stack_entry` | `0.0` |
| [`tome_tower`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/loot_tables/chests/tome_tower.json) | 10 `placebo:stack_entry`, 1 `apotheosis:random_gem`, 1 `apotheosis:random_affix_item` | `0.0` |

For a chest still carrying one of those tables, `LootValueCalculator` produces a **valid numeric zero**, so `LocksUtil` does **not** execute its existing fallback for `NaN`. Instead, tier selection returns empty and generation skips it. This is a **confirmed static code defect**, not yet a measured in-game incidence rate.

Apotheosis uses regular vanilla chests for at least several affected generation paths: [`RogueSpawner#place`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/java/dev/shadowsoffire/apotheosis/adventure/spawner/RogueSpawner.java) calls Placebo's [`ChestBuilder#place`](https://github.com/Shadows-of-Fire/Placebo/blob/1.20/src/main/java/dev/shadowsoffire/placebo/util/ChestBuilder.java), which places `Blocks.CHEST` and sets its loot table. [`BossDungeonFeature`](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/java/dev/shadowsoffire/apotheosis/adventure/gen/BossDungeonFeature.java) also places vanilla chests with `minecraft:chests/simple_dungeon`. Thus “Apotheosis uses an unsupported chest block” is **not** a sufficient diagnosis for its missing locks. Some boss-dungeon failures, if reproduced, require a separate lifecycle/timing investigation.

### 2.3 Other real restrictions and plausible causes

These are code-level risks, but **not all are confirmed responsible for individual user reports**:

- `ChestPlacement` enumerates `chunk.getBlockEntitiesPos()` but requires `getBlockEntity(pos)` to return a live instance and have `lootTable != null`. Structure templates may retain block-entity data as **pending NBT** rather than a constructed instance when this feature runs.
- The scan excludes barrels because they lack `ChestBlock.TYPE`, although barrels are present in the mod's lockable block tags and can be manually locked.
- Prefilled structure containers have no pending loot table and are skipped, even when they are legitimate generated treasure.
- Modded chests with their own state properties or block-entity implementation are skipped, even when Locks Reforged can lock them manually.
- The `top_layer_modification` pass does not run for runtime structure replacement; the separate [`RespawningStructuresCompat`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java) exists precisely because structure respawns do not replay biome decoration.
- The `LOOT_TABLE_PATTERNS` setting in `LocksServerConfig` controls **injecting lock-related items into loot tables**, not whether chests themselves receive physical locks. Changing it to `apotheosis:chests/` alone is **not the fix**.
- `LootValueCalculator#precomputeAll` filters ids to paths beginning with `chests/`, and its cache is built at level load. Other path shapes use on-demand calculation; `/reload` and cross-thread resource-manager access deserve an explicit lifecycle audit.

## 3. Reproduction and baseline before editing

Implement a repeatable diagnostic harness first; keep a fresh test world for each experiment.

1. Record exact Minecraft, Forge, Locks, Apotheosis, Placebo, Lootr and C2ME versions. Use the **1.20.1 / Forge 47** dependency line for this task; do not borrow newer Apotheosis 1.21/26.x source assumptions.
2. Confirm `Lock Generation Chance = 1.0`, `Enable Loot-Scaled Locks = true`, and the actual seven tier thresholds from the loaded common config. Generated-lock list must contain valid, registered lock items.
3. Generate an Apotheosis tower with `/locate structure apotheosis:tower_main` when that structure id is registered, plus naturally encountered rogue-spawner chests and both boss-dungeon variants. Do not use an already-opened chest as the primary test.
4. Before touching a chest, capture block id/state, block-entity type, `LootTable`, optionally `LootTableSeed`, whether items are stored, owning chunk coordinates and chunk-generation provenance. Commands such as `/data get block <x> <y> <z> LootTable` can inspect pending loot on a live chest; an unopened chest may not contain rolled items yet.
5. Instrument the generation decision once to produce: `candidate_found`, `skipped_reason`, loot-table id, estimated value, completeness status, chance result, selected tier, final commit result. Never log full lock combinations/secrets or sensitive inventory NBT.
6. As an isolation test, set `Enable Loot-Scaled Locks = false` in a separate freshly generated world. If locks now appear on Apotheosis custom-table chests, valuation was blocking them. If they still do not, inspect discovery and lifecycle separately. **Do not present this switch as the permanent fix.**
7. Test vanilla dungeon and structure chests in the same build as controls.

Classify each failed candidate with one of: `NOT_DISCOVERED`, `UNSUPPORTED_BLOCK`, `NO_GENERATED_LOOT`, `BE_NOT_READY`, `VALUE_BELOW_THRESHOLD`, `VALUE_UNKNOWN`, `CHANCE_FAILED`, `LOCK_TIER_UNAVAILABLE`, `EXISTING_LOCK`, `NEIGHBOR_NOT_READY`, `PERSISTENCE_FAILED`, `COMMIT_REJECTED`.

## 4. Implementation design

### 4.1 One classification and generation service — no duplicated chest rules

Introduce a small server-side package, suggested `common/worldgen/locks/`:

| Component | Responsibility |
| --- | --- |
| `GeneratedContainerClassifier` | Convert block state + live or pending BE data into a conservative `ContainerCandidate`, or a precise skip reason. |
| `GeneratedContainerAdapter` | Pluggable classification/footprint/orientation for vanilla and proven modded containers; optional adapters do not require hard dependencies. |
| `LootValueEstimator` (refactor the existing calculator) | Evaluate a loot-table id into a value **and confidence/completeness**, with named custom-entry handlers. |
| `GeneratedLockPolicy` | Apply server config, generation probability, known-value thresholds, unknown-value fallback and allow/deny rules. No world mutation. |
| `GeneratedLockCoordinator` | Deduplicate by dimension + canonical container footprint, stage work and safely commit through existing chunk storage/handler. |
| `GeneratedLockDiagnostics` | Bounded statistics and an operator inspection command; no per-tick world scanning. |

Suggested immutable records (names are illustrative):

```java
record ContainerCandidate(BlockPos anchor, List<BlockPos> blocks,
    ResourceLocation blockId, @Nullable ResourceLocation lootTableId,
    boolean prefilled, Direction facing, GenerationOrigin origin) {}

record LootEstimate(double expectedValue, Completeness completeness,
    Set<ResourceLocation> unsupportedEntryTypes) {}

enum Completeness { COMPLETE, PARTIAL, UNKNOWN }
enum GenerationOrigin { WORLDGEN_FEATURE, NEW_CHUNK_FINALIZATION,
    STRUCTURE_REPLACEMENT, EXPLICIT_INTEGRATION }

record GenerationDecision(DecisionType decision, @Nullable ItemStack lock,
    String reason) {}
```

Implement `classify → evaluate → select → commit` as separate operations. The **same** code must drive `ChestPlacement`/`LockChestsFeature`, the finalizer and the existing respawning-structure integration. Avoid extending `LocksUtil#createChestLockable` through increasingly nested special cases. Retain it temporarily as a compatibility wrapper delegating to the new policy.

### 4.2 Fix the estimator without treating “unknown” as worthless

1. **Preserve namespaced serializer ids.** Parse entry `type` as `ResourceLocation`. Treat unqualified vanilla names as `minecraft:<name>`; dispatch on the full id. Do not strip arbitrary namespaces with `normalizeType`, since `othermod:item` is not necessarily a vanilla item serializer.
2. Retain currently supported vanilla entry compositions (`minecraft:item`, `tag`, `loot_table`, `group`, `sequence`, `alternatives`, `empty`) and number providers; explicitly represent unsupported dynamic/custom entries as `UNKNOWN`, rather than `0`. A genuine `minecraft:empty` or a demonstrably zero-roll pool may have a **known zero** value.
3. Add `placebo:stack_entry` support based on Placebo's [actual 1.20 `StackLootEntry` serializer](https://github.com/Shadows-of-Fire/Placebo/blob/1.20/src/main/java/dev/shadowsoffire/placebo/loot/StackLootEntry.java): its `stack` is an item-stack object; its own `min` and `max` are inclusive stack-size bounds and override the stack's starting count. Estimate `(min + max)/2` count (not `stack.count × average(min,max)`), pass its item id, embedded enchantments/NBT where supported and loot functions through the existing value formula, and include its weight/quality in the pool estimate. At a reference luck of zero, quality does not magically increase the weight. Preserve vanilla pool semantics sufficiently for a stable **estimate**, not an exact loot roll.
4. Add explicit, soft, conservative handlers for `apotheosis:random_gem` and `apotheosis:random_affix_item`. Since their final items vary with player, rarity, dimensions and other conditions, use a documented configurable estimate or mark these entries `PARTIAL` and let the fallback rule handle them. Never instantiate/roll actual loot during generation merely to estimate value.
5. Recognize global loot modifiers/conditions as sources of uncertainty. In particular, [Apotheosis's affix loot modifier](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/java/dev/shadowsoffire/apotheosis/adventure/loot/AffixLootModifier.java) may depend on a player and operates when loot is generated; it should not be invoked to price unopened chests.
6. Use a result model that records both value and **whether significant contributing entries were unrecognized**. A table full of unknown but valuable entries must never become `COMPLETE(value=0)`.
7. Permit safe datapack/config overrides for either a **specific loot-table id** or a **specific entry serializer id**, using documented precedence: exact loot-table override → known serializer estimate → explicit unknown-entry policy. Support reload without restarting if the configuration already supports datapack reload; otherwise document when restart is required.
8. Choose default unknown-table behavior `WEIGHTED_RANDOM_LOCK`: apply the ordinary generation chance, then select from the existing weighted generated-lock list. This creates locks for unfamiliar modded tables while avoiding an invented zero-value verdict. Keep `SKIP_UNKNOWN` and `USE_CONFIGURED_TIER` for pack authors. Continue to skip intentionally low-value **fully understood** tables under the user's configured minimum threshold. For mixed partial tables, define a confidence policy so an unknown majority cannot silently suppress a lock.
9. Keep exact expected values and configured overrides bounded and finite: reject `NaN`, negative, infinite, malformed NBT, cyclic references and pathological recursion; log a debug reason, and fall back safely.
10. Refresh the immutable loot-value index after the effective loot resources are loaded/reloaded. Compute raw JSON interpretations off the worldgen hot path; publish immutable snapshots so C2ME worldgen threads never race a mutable resource manager or loot cache. Avoid recalculating thousands of tables on every player login and avoid holding global locks during worldgen.

For `LootEstimate`, make the important distinction explicit:

```text
Complete, value >= threshold  -> choose highest qualifying tier
Complete, value < threshold   -> skip (preserve intentional low-value policy)
Partial / unknown             -> configured unknown-policy fallback
Missing or invalid loot table -> unknown-policy fallback only if other
                                 generated-container evidence is sufficient
```

For mixed partial tables, optionally use a **known lower bound** to avoid selecting a weaker fallback than a reliably supported high-value section; document the exact precedence and unit-test it. Default must not confuse *unknown* with *empty*.

### 4.3 Discover both live and pending containers

Replace the chest-only predicate with a conservative generated-container classifier. For each `chunk.getBlockEntitiesPos()` position:

1. Read the block state once. Check whether it is a supported generated container and `LocksServerConfig.canLock` allows the block. Separate manual lockability from automatic eligibility; allow/deny lists for automatic generation should not inadvertently disable manual locking.
2. Inspect an existing BE when available. Otherwise inspect its **pending block-entity NBT** through the exact 1.20.1 `ChunkAccess` API (`getBlockEntityNbt`, when available), without assuming `getBlockEntity()` will materialize it. Read `LootTable`/seed if present; do **not** roll or remove the table.
3. For an otherwise valid generated container with no loot-table key, optionally recognize a **prefilled** structure inventory using its persisted inventory data or a registered adapter. Do not lock genuinely empty/decorative containers by default. Prefilled detection applies only to positively established generation provenance.
4. Start with vanilla single/double chests, trapped chests and barrels. Use the block's real facing/attachment geometry for rendering; confirm vertical barrel-facing locks in both client and dedicated-server tests. Extend through explicit compatible adapters for known custom chests and barrels; do **not** assume every `IItemHandler` capability represents a treasure chest, or auto-lock machinery just because it stores items.
5. Treat Lootr/per-player containers as a distinct opt-in adapter after testing its block-entity and loot semantics. Do not gate all double-chest handling on `ModList.isLoaded("lootr")`: current global presence check can affect ordinary chests too. Preserve the rule that opening/unlocking must not prematurely generate or conflate different players' loot.
6. Do not include chest minecarts, chest boats or other entity inventories in the block-lock system until a separately designed entity lock, persistence, synchronization and rendering system exists.

For vanilla doubles, choose a **canonical anchor**, validate that the other half matches block/facing/type, and generate **one** `Cuboid6i` lockable covering both halves. Defer if the neighbor is not ready. Never place one lock on each half or accidentally lock an adjacent unrelated container.

### 4.4 Add a narrowly scoped finalization pass for freshly generated chunks

Retain the existing fast biome feature as an early path where it works. Add an **idempotent end-of-generation safety net**:

1. In [`LocksForgeEvents#onChunkLoad`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), use Forge 1.20.1's [`ChunkEvent.Load#isNewChunk()`](https://lexxie.dev/forge/1.20.1/net/minecraftforge/event/level/ChunkEvent.Load.html) to distinguish freshly generated chunks from existing ones reloaded from disk. Only new chunks enter the broad generated-container finalizer.
2. Preserve the current event's **captured `LevelChunk`**, `LockableStorage` and main-thread deferral pattern. Do not use `Level#getChunk(..., true)` or `getChunkAt` from inside reentrant chunk-load callbacks; previous C2ME deadlocks were caused by doing so. Check chunk identity/readiness via nonblocking `getChunkNow` when applying deferred work.
3. Schedule finalization at the earliest **verified safe** point after worldgen block states and pending BE data are available and after already-staged locks are registered. Confirm Forge event ordering experimentally; do not assume a one-tick delay is always sufficient. If necessary, use a small bounded readiness queue that yields/resumes on later load/tick notifications.
4. Iterate `getBlockEntitiesPos()` only. Do not scan every block in every chunk, do not discover player chests from global ticks, and do not force-load adjacent chunks merely to finish a lock.
5. For candidates spanning a border or temporarily missing full chunk storage, persist a small `PendingGeneratedLock` record (anchor, footprint, provenance, loot-table id if known, schema version). Replay only these positively identified records on a future relevant chunk load; clear them after successful commit or a permanent skip. Use a compatible new chunk capability/sidecar serialization or equivalent; **do not change the existing `LockableStorage` `ListTag` NBT shape in place**.
6. Before committing, revalidate the block, BE/loot source and double-chest footprint; check all involved chunk storages for an existing overlapping lock (including manual or legacy locks) and check an already staged pending candidate. If another path won the race, return `EXISTING_LOCK` and discard the pending attempt. If the container was removed, opened, looted or replaced while waiting, do not create a surprise lock.
7. Commit through the established lock handler/chunk storage logic **on the server thread**. Respect `MAX_LOCKABLE_VOLUME`, current synchronized storage, observer/persistence/sync rules, and the persisted lock-id counter. Reuse/extend the proto-chunk-to-full-chunk bridge rather than mutating the global fastutil map on a C2ME worker thread.
8. The existing `LockChestsFeature` and new finalizer should call the **same classifier/policy/commit service**. Preserve its `ImposterProtoChunk` path and synchronized `ProtoChunk` list logic; add regression tests for finalized neighboring chunks.

**Safety invariant:** `ChunkEvent.Load(isNewChunk=false)` must **never** turn a player's existing unlocked chest into a generated locked chest. Old chunks are read-only with respect to automatic generation, except when resuming a specifically persisted pending generated candidate from an earlier operation.

### 4.5 Existing structures and structure respawns

- Preserve `StructureTemplateMixin`'s existing `Lockables` capture/transform behavior for structures that intentionally contain placed locks. That serialized list is not a substitute for generating new locks on loot containers.
- Existing [`RespawningStructuresCompat`](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java) should delegate candidate evaluation/creation to the new service after its `AFTER_RESPAWN_EVENT`. Ensure it never generates a second lock for a chest handled elsewhere.
- Audit the current respawn code that removes **every** lock intersecting the entire structure bounding box. Scope removal to blocks actually replaced, preferably tracking generated ownership/affected containers. A structure respawn must not erase an unrelated player lock on a nearby chest or door.
- Provide an explicit API for other structure mods that place blocks in an already-full chunk after normal generation: `LocksGeneratedContainers.registerPlacedRegion(ServerLevel, BoundingBox, reason)` (illustrative). Verify actual replacement provenance, read only the specified region's candidate BEs and enforce dedupe. Use soft hooks for published callbacks, not fragile blanket mixins or reflection guesses into arbitrary mods.
- Add a template-placement compatibility hook **only if profiling/repros show the finalizer and explicit callbacks leave real gaps**. If used, gate by confirmed worldgen or explicit integration context, validate `StructureTemplate#placeInWorld` success after block-entity NBT has been applied, and respect transformed coordinates and clip bounds. A player loading a structure template with a structure block must **not** be treated as ordinary world generation by default.
- Do not use broad `BlockEvent.EntityPlaceEvent`, all-block-update hooks or right-click retroactive locking as the primary generation mechanism; they cannot reliably distinguish a worldgen chest from a player chest and can generate duplicate/late locks.

### 4.6 Determinism, idempotence and save integrity

Keep a **single source of truth** for a generated candidate's footprint and commit decision:

```text
discover candidate
  → canonicalize anchor/footprint
  → validate generated provenance and block/BE
  → detect an existing lock or pending attempt
  → apply chance and valuation policy
  → stage if a neighbor/storage is unready
  → commit server-side once, mark storage dirty, sync
```

- Make repeated evaluation stable for a candidate: use a dedicated deterministic world-seed/dimension/position/salt-derived RNG for **chance and tier** only. Do **not** derive the security-sensitive lock combination or credential ID from the public world seed; keep lock-secret generation and unique lock ids under existing server-authoritative behavior. Preserve/serialize an already staged decision if it must survive a restart.
- No conversion from `UNKNOWN` to a silent no-lock result; no reroll after a transient commit failure; no change to existing keys or placed locks.
- Missing/unloaded cross-chunk partners should stage for later; return a precise reason. Preserve all earlier C2ME fixes covering synchronized maps, chunk storage snapshots, nonblocking reads and main-thread handler writes.
- If metadata is added to lock NBT (such as `origin=generated` and `source_container`), make it **optional, versioned and backward-compatible**. Treat old lock NBT as authoritative preexisting locks regardless of whether source metadata exists. Do not require clients to know the new metadata if it is purely server-side; preserve network protocol unless an actual packet change is necessary.

## 5. Config, data extension and operator tooling

Keep existing keys unchanged. Add a clearly documented `[Generated Containers]` section to the appropriate server/common config based on the current ownership of each setting. Suggested defaults:

| New option (illustrative name) | Default | Meaning |
| --- | --- | --- |
| `Enable Generated Container Locks` | `true` | Master switch for **automatic generation only**. |
| `Include Generated Barrels` | `true` | Automatically lock eligible generated barrels. |
| `Include Generated Trapped Chests` | `true` | Include trapped chests. |
| `Include Generated Prefilled Containers` | `true` | Include proven generated containers with stored treasure, not arbitrary empty containers. |
| `Enable Modded Container Adapters` | `true` | Only registered/validated adapters; no generic machine locking. |
| `Unknown Loot Table Policy` | `WEIGHTED_RANDOM_LOCK` | Alternatives: `SKIP_UNKNOWN`, `USE_CONFIGURED_TIER`. |
| `Unknown Loot Default Tier` | `locks:iron_lock` | Used only by the configured-tier policy, validated against registered lock items. |
| `Generated Container Block Allow/Deny` | permissive known containers / empty deny | Exact ids and tags (or documented globs), independent of manual lockability. |
| `Generated Loot Table Allow/Deny` | empty | Overrideable patterns; a deny list must supersede a generic allow. |
| `Generation Diagnostics` | `OFF` | `OFF`, `SUMMARY`, `DEBUG`; never spam every chunk by default. |

Keep `LOOT_SCALED_LOCKS`, existing value thresholds, weighted lock selections and generation chance as currently configured. Do not silently switch everyone's loot-scaled behavior off; only fix the estimator and specify a safe fallback for unknown modded content. Add example override syntax for `placebo:stack_entry`-style entries and specific `apotheosis:chests/*` loot tables, but do not hardcode all possible mod versions into Java.

Suggested operator-only commands (use the mod's existing command root, if any; otherwise add `/locks` at permission level 2):

```text
/locks generation inspect <x> <y> <z>
/locks generation stats [dimension]
/locks generation explain-loot <namespace:path>
```

`inspect` reports block/BE id, recognized loot-table id, generated provenance when knowable, value/completeness, exact rejection reason and whether an existing lock occupies the position. `explain-loot` reports unsupported serializer types. `stats` aggregates counts by reason. All commands are read-only by default and must not unpack loot, reveal lock credentials, load unexplored chunks or alter configurations.

### Existing worlds and optional retrofitting

New generation logic should affect **only future generated chunks** by default. Already generated/unlocked chests are not safe to blanket-lock: one may have been opened, player-filled, moved, or deliberately left unlocked. If retrofitting is desired, build a **separate**, explicit administrator tool in a later patch with dry-run, region limits, structure/provenance checks, backups and exclusion of player-placed/looted containers where provable. Never automatically scan or mutate all old chunks during a normal upgrade.

## 6. Tests and compatibility matrix

### 6.1 Unit fixtures and policy tests

Add JUnit 5 tests in the existing `src/test/java` framework. Prefer compact representative JSON test fixtures and pinned upstream references to brittle large copies of other mods' data files.

1. Each of the **five** Apotheosis 1.20 tables above is recognized as `PARTIAL` or `COMPLETE` with a **non-zero supported component** after `placebo:stack_entry` support. None is misclassified as a complete, worthless table solely due to its custom entries.
2. `placebo:stack_entry` with `stack.item`, `min=1,max=5`, weight and `quality` produces the correct expected count and appropriate weighted contribution; it does not multiply by an unrelated embedded `stack.count`. Verify items with NBT and enchant functions conservatively.
3. `minecraft:empty` and a genuine table with zero rolls produce `COMPLETE(0)` and respect the minimum threshold; wholly unsupported custom entries yield `UNKNOWN`, never `COMPLETE(0)`.
4. Namespace collision: `othermod:item` cannot masquerade as `minecraft:item`.
5. Mixed supported/custom, nested/cyclic loot references, unknown nested children, missing tables, malformed ids, invalid min/max, zero or negative weights and resource reload updates behave safely.
6. Exact table override beats entry estimate; denied table and chance `0.0` never lock; chance `1.0` locks all *eligible* containers unless the selected configured known-value policy intentionally skips them.
7. The same candidate produces stable chance/tier across repeated visits without sharing predictable lock combination/secret state.
8. Canonical anchors, double-chest orientation and cross-chunk footprint produce one lock; unrelated neighboring containers stay independent.

### 6.2 Forge GameTests or repeatable dedicated-server integration tests

| Scenario | Expected behavior |
| --- | --- |
| Vanilla dungeon chest, unopened loot table | Existing behavior and tier policy preserved. |
| Apotheosis tower chest (`tome_tower`) | Locked under default chance/unknown policy; estimated value no longer false zero. |
| Apotheosis rogue-spawner `chest_valuable`, `spawner_brutal`, `spawner_swarm` | Lock appears; loot remains lazy and Apotheosis loot rolls correctly after normal unlock/open. |
| Both Apotheosis boss-dungeon variants | Their vanilla `SIMPLE_DUNGEON` chest is detected even if set in a feature/template after an earlier scan. |
| Vanilla generated barrel and trapped chest | One correctly attached, rendered, persistent and functional lock. |
| Compatible modded chest with regular table, custom table, or prefilled items | Adapter/classifier admits only safe cases; unknown table falls back without disappearing. |
| Genuine empty/decorative/machine container | Remains unlocked by default. |
| Standard double chest with halves in different chunks | Exactly one spanning lock, no missing/duplicate halves. |
| Lootr present plus ordinary vanilla double chest | Ordinary double remains one logical lock; Lootr-specific behavior remains per-player. |
| Structure template with existing `Lockables` list | Preserves intended serialized locks without adding another. |
| Respawning Structures replaces loot chests | Re-locks replaced generated chests, never deletes unrelated player locks. |
| New chunk generated, saved, unloaded, reloaded, server restarted | Same one lock; no reroll, resurrection, lost storage or id collision. |
| Existing old chunk containing player chest | No automatic lock on reload or server upgrade. |
| C2ME / async generation, concurrent adjacent chunks | No crash, hang, unsynchronized map iteration, forced neighbor generation or ghost lock. |
| Multiplayer, dedicated server and client | Lock packets/rendering agree; no invisible lock, early loot roll or broken picking/key interaction. |

Test generation in Overworld and at least one non-Overworld dimension where applicable. Exercise high density structure packs, big double-chest boundaries, forced chunk unload during deferred work, reload while candidates are pending, and server restart mid-finalization. Use a sample additional jigsaw/structure mod such as Towns and Towers or a YUNG structure port available on 1.20.1; verify its **actual** inventory and loot encoding before adding a named adapter.

### 6.3 Performance and correctness instrumentation

- Zero continuous scans of all loaded chunks or block positions; scan candidate block-entity positions **once per newly generated chunk** plus explicit replacement/pending notifications.
- Cache value estimates per loot table and reload generation; constant-time lookup on normal candidate decisions.
- Track `discovered`, `eligible`, `skippedByReason`, `queued`, `committed`, `existingLock` and `failed` counts. Compare before/after in the same seeded world.
- Profile worldgen throughput, allocation and main-thread scheduling under vanilla Forge and C2ME. Avoid unbounded pending work, blocking chunk fetches and per-chest warning spam. Implement bounded batches/resumption **without silently dropping eligible candidates**.
- Verify both long-lived saves and interrupted-chunk-generation cases using snapshots and forced restarts.

## 7. Coding sequence and file-level checklist

Work in coherent commits; do not change rendering, minigames, enchanting or networking without a demonstrated integration need.

### Commit A — failing tests and valuation fix (highest priority)

- Add Apotheosis/Placebo fixtures and tests that **fail against the current code**.
- Refactor `common/util/LootValueCalculator.java` to use typed estimates, full namespace dispatch, Placebo stack handling, unknown-entry signals and immutable reload-safe caches.
- Add table/entry override support and unknown-table fallback in `common/config/LocksConfig.java` / policy classes; preserve existing config migration and tiers.
- Remove `NaN`-only fallback as the sole indicator of unknown value from `LocksUtil#createChestLockable`.
- Verify the five real Apotheosis fixtures and zero-valued known tables produce distinguishable results.

### Commit B — unified container discovery

- Add classifier/adapters for vanilla chest, trapped chest and barrel, with pending-NBT and prefilled cases.
- Replace the duplicated assumptions in `common/worldgen/ChestPlacement.java` and `common/util/LocksUtil.java`.
- Keep `LockChestsFeature.java`'s worldgen-specific storage staging and its existing imposter/proto safety rules.
- Extend render/orientation geometry only where tests prove new container types need it.

### Commit C — generation finalizer and idempotent coordinator

- Extend `LocksForgeEvents#onChunkLoad` gated by `e.isNewChunk()`; preserve its main-thread routing and nonblocking chunk checks.
- Add the small coordinator, pending-candidate persistence, neighbor readiness checks, dedupe and optional server-side origin metadata.
- Reuse `LockableHandler`/`LockableStorage` rather than introducing competing independent lock indexes or unguarded map writes.
- Add GameTests for generated vs old chunks, deferred BE NBT, cross-chunk doubles, persistence and C2ME.

### Commit D — integration, diagnostics and documentation

- Refactor `RespawningStructuresCompat` to call the coordinator and limit old-lock removal to actually replaced containers.
- Test optional Lootr and representative modded container adapters, using soft dependencies.
- Add `inspect`, `explain-loot` and aggregated `stats` commands, with language/help text.
- Update `README.md`, CurseForge description, `KNOWN_ISSUES.md` and `CHANGELOG.md` with generated-container coverage, common config explanations, unknown-loot handling and the **future chunks only** limitation.
- Run `./gradlew test`, `./gradlew build` and data-generation validation (`runData`, if configured). Then run client + dedicated-server smoke tests and actual 1.20.1 mod compatibility packs. Inspect the built JAR for expected resources and verify its internal version.

## 8. Definition of done and release guidance

Do not mark the issue fixed until all of the following are true:

- [ ] The five named Apotheosis chest tables no longer evaluate as complete zero-value loot.
- [ ] With default generation probability and unknown-table fallback, real fresh Apotheosis tower and rogue-spawner loot chests lock when eligible; boss-dungeon controls also pass.
- [ ] Generated barrels and trapped chests participate, with correct UI attachment and locking behavior.
- [ ] The finalizer catches pending/later-created BEs in new chunks without mutating unrelated old chunks or player placements.
- [ ] Generation feature, finalizer, and explicit structure-respawn path are idempotent; double chests get exactly one lock.
- [ ] Loot remains untouched until appropriate opening; Apotheosis/Placebo and Lootr semantics remain intact.
- [ ] C2ME, chunk border, reload, restart, two-player and dedicated-server tests pass; no blocking lookups or map data races reappear.
- [ ] Config entries, fallback policy, operator diagnostics and future-chunk scope are understandable to pack authors and players.
- [ ] Tests/build pass, release notes explain the change, and no unrelated gameplay or protocol compatibility regression was introduced.

Suggested concise release note after verification:

> **Modded structure locks:** Fixed Apotheosis and other custom loot tables being mistaken for empty loot, and expanded lock generation to recognize more generated chests and barrels. Added a safe new-chunk finalization pass for structure containers missed during early world generation, with duplicate protection and compatibility safeguards. Existing worlds are left unchanged; newly generated structures benefit automatically.

## 9. Primary source reference index

- Locks Reforged: [repository](https://github.com/otectus/locks-reforged), [loot estimator](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/util/LootValueCalculator.java), [chest placement](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/worldgen/ChestPlacement.java), [lock creation](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/util/LocksUtil.java), [generation feature](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/worldgen/LockChestsFeature.java), [event handling](https://github.com/otectus/locks-reforged/blob/main/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java), [existing compatibility notes](https://github.com/otectus/locks-reforged/blob/main/KNOWN_ISSUES.md).
- Apotheosis 1.20: [loot tables](https://github.com/Shadows-of-Fire/Apotheosis/tree/1.20/src/main/resources/data/apotheosis/loot_tables/chests), [RogueSpawner](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/java/dev/shadowsoffire/apotheosis/adventure/spawner/RogueSpawner.java), [boss dungeon variants](https://github.com/Shadows-of-Fire/Apotheosis/tree/1.20/src/main/java/dev/shadowsoffire/apotheosis/adventure/gen), [tower structure](https://github.com/Shadows-of-Fire/Apotheosis/blob/1.20/src/main/resources/data/apotheosis/worldgen/structure/tower_main.json).
- Placebo 1.20: [StackLootEntry implementation](https://github.com/Shadows-of-Fire/Placebo/blob/1.20/src/main/java/dev/shadowsoffire/placebo/loot/StackLootEntry.java), [ChestBuilder implementation](https://github.com/Shadows-of-Fire/Placebo/blob/1.20/src/main/java/dev/shadowsoffire/placebo/util/ChestBuilder.java).
- Forge 1.20.1 API: [`ChunkEvent.Load#isNewChunk()`](https://lexxie.dev/forge/1.20.1/net/minecraftforge/event/level/ChunkEvent.Load.html), [`ProtoChunk#getBlockEntityNbt`](https://mcstreetguy.github.io/ForgeJavaDocs/1.20.1-latest/net/minecraft/world/level/chunk/ProtoChunk.html).

**Evidence boundary:** The five-table zero-value defect, the restrictive current predicates and the external code paths are supported by source inspection. Whether every reported missing lock is caused by these alone must be established with the runtime reproduction matrix. The finalizer and adapter model are proposed implementation architecture, not a claim about current behavior.
