# Locks Reforged 1.8.0 — validation status

This file describes the NeoForge 1.21.1 release. The first section covers the 1.8.0 parity port; the sections after it are the 1.7.5 parity audit aligned to Forge 1.20.1 commit `51b7a7d`, which still apply. It supersedes the initial port's stale 1.8.0/1.7.4 status and the historical checklists.

## 1.8.0 parity with Forge 1.20.1

Everything in Locks Reforged 1.8.0 for Forge 1.20.1 is ported, including the generated-container work folded into that release: the `/locks` commands and `/locks generation` diagnostics, safe resets on in-use locks, enchantment controls, generated barrel and door locks, generated containers in modded structures, lock origins, and the Respawning Structures, Lootr, zombie and door changes. See [CHANGELOG.md](CHANGELOG.md) for the list and [docs/ADMINISTRATION.md](docs/ADMINISTRATION.md) for player and server-owner documentation.

**Where things live:** `common/command`, `common/service`, `common/enchantment`, `common/worldgen` and `common/worldgen/locks` follow the Forge layout and class names. NeoForge differences:
- Storage goes through `LocksLevelServices` and `ChunkLockData` instead of capabilities. Waiting decisions and the pending new-chunk pass are the chunk attachment `locks:pending_generated_locks` (`common/storage/PendingGeneratedLocks`). Locks generated into an unfinished chunk need no save hook (Forge's `ChunkDataEvent` handlers have no counterpart): the lock-storage attachment is saved with proto chunks and copied on promotion.
- `EnchantmentPolicy` identifies enchantments by `ResourceKey`. `EnchantmentHelperMixin` filters disabled enchantments out of every weighted candidate stream and reshapes the pool for the source in scope. `EnchantRandomlyFunctionMixin` and `EnchantedBookTradeMixin` replay vanilla's uniform pick when a source is not at its defaults or the pool holds a disabled Locks enchantment, since 1.21 tag pools have no availability check.
- Cached item handlers are revoked by invalidating block capabilities (`LocksSync.invalidateCapabilities`), so Forge's `ContainerHandlerAccessor` and `ChestHandlerAccessor` have no counterpart.
- The zombie guard listens to `LivingDestroyBlockEvent`, which `BreakDoorGoal` posts through `CommonHooks.canEntityDestroy`. The disabled-enchantment tooltip is `LocksClientGameEvents#onItemTooltip`.
- The new-chunk pass is queued from `ChunkEvent.Load#isNewChunk()` and runs on `ServerTickEvent.Post`. Under async chunk mods, the marking is moved to the server thread because NeoForge creates attachments lazily.
- Loot tables are read from `data/<namespace>/loot_table/`, and the loaded ids come from `reloadableRegistries()`. `LootTableModel` and `ContainerContents` read the 1.21 formats as well as the pre-1.21 ones.
- `LegacyChunkMigration` also imports Forge 1.8.0's `locks:PendingLockables` chunk tag and `locks:pending_generated_locks` capability.

**New mixins** (`locks.mixins.json` now has 18 entries): `EnchantmentMenuMixin`, `EnchantWithLevelsFunctionMixin`, `EnchantRandomlyFunctionMixin`, `AnvilMenuMixin`, `ChestMenuMixin` and `CompoundContainerAccessor`. `EnchantmentHelperMixin` and `EnchantedBookTradeMixin` were rewritten around the shared policy.

**Verified (automated):** `test` passes with 300 tests in 40 classes (149 existing, 145 ported from Forge 1.8.0, 6 for the 1.21 loot and item formats). `build -PrequireCarryOn=true` produces `build/libs/locks_reforged-neoforge-1.21.1-1.8.0.jar` with both mixin configs and the new data files.

**Verified in a development dedicated server** (NeoForge 21.1.248 with Curios and Carry On 2.2.6.13, scratch world, RCON, no player):
- [x] Boots to `Done`, and the debug log shows all 18 Locks mixins applied, including `AnvilMenuMixin`, `ChestMenuMixin`, `EnchantmentMenuMixin` and `CompoundContainerAccessor`. The existing `locks-common.toml` and `locks-server.toml` gained the new keys with their defaults.
- [x] `ensure` on a single chest, a double chest given its right half, a barrel and an open door (both halves closed); refusals for `minecraft:stone` as the item and for a stone block as the target. `info`, every `query` mode, `relock` keep and reroll, `unlock`, and `area preview|unlock|relock reroll` over four records.
- [x] Generation: `/place feature locks:lock_chests` on a loot barrel (origin `worldgen`, steel tier from `simple_dungeon`, valued 19.1) and `/place feature locks:lock_doors` on a door. Natural generation with doors on, structure-only: around a savanna village at chance 0.5, 12 door leaves inside structure pieces were rolled (6 in the village), 2 locked and 10 missed their roll; around a snowy village at chance 1.0, all 23 door leaves were locked, closed and recorded with origin `worldgen`. The new-chunk pass locked a container the feature had missed. All 56 vanilla chest tables priced as complete. `stats`, `inspect` and `explain-loot` (`ancient_city` 29.4, gold tier; an unloaded table is an error).
- [x] Hoppers under a locked double chest pull nothing; after `unlock` they drain it; after `relock` they pull nothing again.
- [x] Iron door with a redstone block: power is ignored while locked; unlocking opens it; relocking closes and unpowers it; unlocking without power leaves it shut.
- [x] Zombie with `CanBreakDoors` on Hard, villager behind a locked oak door: the door stood for 45 s; after `unlock` the zombie broke it.
- [x] Enchantment settings, each applied by a live config reload: with Auto Pick at weight 0, none in 192 `enchant_randomly` and 128 `enchant_with_levels` books; with the master switch off, `enchant_randomly` over `#locks:generated` gave 64 plain books, `info` showed "disabled on this server" and 16 librarians offered no Locks books; `villager_books` at x100 gave 13 book offers, all Locks; trader `Lock Enchant Chance` 0 gave 6 plain lock offers at 16 and 28 emeralds, 1.0 gave 7 enchanted offers with the surcharge.
- [x] The example datapack (format 48) loads; `setup`, `ensure` and `reset` work, and `load_and_reset` relocked both locks through the scheduled `reset_and_release`, which removed its chunk tickets.
- [x] Save and restart: every record kept its number, state, origin, target and enchantments.

### 1.8.0 parity — Manual QA (NOT YET RUN — needs a player client, other mods or a production server)

- [ ] Player-facing behaviour: a non-operator gets no `/locks`; `relock` ends picking sessions and refuses a pin sent just before it; open chest, double-chest and barrel screens close on a lock and refuse in-flight clicks, and an Awareness owner keeps their view; enchanting-table previews under multipliers; anvil refusals in survival and creative; the "Disabled on this server" tooltip and its HUD hiding; lock models on barrels in all six facings and on generated doors, picked or keyed from both sides.
- [ ] A natural cross-border double chest staged and replayed, including across a restart; prefilled structure chests.
- [ ] Respawning Structures on NeoForge (checked against its `neo1.21` source only), a Lootr pack, Apotheosis and Placebo for 1.21.1 (the fixtures are its 1.20 tables plus synthetic 1.21 stack entries), C2ME or another async chunk implementation, a Forge 1.8.0 world upgrade with pending generation data, a production NeoForge server, and performance in a heavy pack.

**Known limitations** (as in Forge 1.8.0 unless noted)
- Commands never load chunks; open-view protection covers vanilla chest-style menus; a zombie that started breaking a door before it was locked can finish; only newly generated chunks get generated locks; loot estimates exclude global loot modifiers.
- A mod that keeps a resolved `IItemHandler` itself, outside a `BlockCapabilityCache`, cannot be revoked.
- If a datapack restricts `enchant_with_levels` to Locks enchantments only and all of them are disabled, vanilla still turns a book into an enchanted book with no enchantments, as it does for any empty pool. `enchant_randomly` returns the plain book.
- *NeoForge*: under async chunk mods, a new chunk that unloads in the same tick it loaded skips its new-chunk pass.

## Automated and runtime evidence

See [docs/PARITY_AUDIT_1.7.5.md](docs/PARITY_AUDIT_1.7.5.md) for the final commands, test count and resource comparison. The audit includes policy tests, item data components, malformed credentials, key-ring isolation/inventory handling, migration fixtures, SavedData salt/counter persistence, and all six payload codecs.

Dedicated-server startup, resource reload, save and graceful shutdown have been exercised in an isolated local world with NeoForge 21.1.248, Curios 9.5.1 and Carry On 2.2.6.13. A second server run passed with both optional mods absent, exercised librarian book generation and detected simulated external steel providers. Startup and compilation establish that the adapters load; they do not establish a successful Carry On pickup/placement round trip.

## Manual acceptance still required

- Client rendering: lock models underwater and with Fabulous graphics, shaders/ImmediatelyFast, FOV/view bobbing, selection overlays, HUD tooltip ordering, and physical/itemless pin animations.
- Multiplayer picking: rapid input, delayed replies, menu replacement, dimension changes, range/spectator invalidation, disappearing lock targets, completion and replacement picks.
- Key rings: ordinary/shift clicks with partially full inventories, Curios use and the Awareness removal gesture.
- Gameplay protections: single/double chests, doors and AI, redstone, hopper/pipe insertion and extraction, pistons, explosions, overlapping Awareness locks and config switches.
- Migration of an actual representative Forge 1.20.1 world: keys and key rings, enchanted/owned locks, reshuffled combinations, high IDs, cross-chunk lockables, structures, then save, restart and verify again. Fixtures cover serialized formats but do not substitute for that world.
- Carry On pickup/placement including partial multi-block refusal and failed restore recovery; Respawning Structures' actual NeoForge API/callback and regenerated-chest behavior.
- Async chunk/worldgen stress with a compatible 1.21.1 implementation. No C2ME compatibility claim is made from unit tests.

## Preserved Forge boundaries

- Door-opening protection guards the vanilla `DoorBlock` API. Mods that write door state directly need their own integration. Mob destruction such as zombies breaking doors remains outside the player break event used by the reference release. *1.8.0: zombies are now stopped from breaking locked doors through `LivingDestroyBlockEvent` while `Protect Lockables` is on; mods that break or replace doors by other means are still not covered.*
- Automation protection covers item handlers and vanilla containers; fluids and energy are outside the original scope.
- The loaded lock index, numeric IDs, cross-chunk canonicalization and observer model follow Forge 1.7.5. This audit does not introduce the separately proposed future revision/tombstone/UUID persistence redesign.
- Lock removal deliberately loads every occupied server chunk to clear its saved copy. General protection queries remain non-blocking.
- Existing generated trade offers are persistent Minecraft data; config changes govern newly generated offers rather than rewriting offers already stored on villagers.
- Respawning Structures remains optional and reflective; API mismatch is logged. No actual 1.21.1 dependency jar was supplied for its runtime acceptance test.

## Build and upgrade requirements

Use Java 21, Minecraft 1.21.1 and NeoForge 21.1.248 or newer in the 21.1 series. The release filename is `locks_reforged-neoforge-1.21.1-1.8.0.jar`. To include Carry On support, vendor one compatible jar in `libs/` and run `./gradlew clean test build -PrequireCarryOn=true`.

Both peers need this NeoForge build (protocol 5). Forge protocol 4 and the initial NeoForge protocol 4 are incompatible. Back up worlds before upgrading Minecraft. The combination migration preserves credentials and ownership, but intentionally replaces combinations previously derivable from public IDs. Downgrading to the old code is unsupported.
