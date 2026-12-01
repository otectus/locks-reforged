# Locks Reforged 1.8.3 — validation status

This file describes the NeoForge 1.21.1 release. The first section covers the 1.8.3 parity port (Lootr double chests), the second the 1.8.2 parity port (Create vaults, datapack commands, key system), the third the 1.8.1 door-compatibility parity port, the fourth the 1.8.0 parity port; the sections after them are the 1.7.5 parity audit aligned to Forge 1.20.1 commit `51b7a7d`, which still apply. It supersedes the initial port's stale 1.8.0/1.7.4 status and the historical checklists.

## Lootr Double Chests: 1.8.3 parity with Forge 1.20.1

Code: `common/compat/LootrChestLocks` (runtime) + `LootrChestSplit` (pure decision, `LootrChestSplitTest`), triggered from
`mixin/ServerLevelMixin` and `LocksGameEvents#onChunkLoad`. Same logic as Forge; it reads `LocksLevelServices` and
`ChunkLockData` instead of capabilities.

- **Cause:** generation locks a vanilla double chest as one record over both halves. Lootr 1.11's block-entity ticker
  later replaces each loot chest with its own Lootr chest (always `SINGLE`), and the record stayed over two independent
  chests, drawn on one of them; `/locks info` classified it as `custom`.
- **Fix:** a plain record over exactly two horizontal neighbours that are both chests, at least one from Lootr, and not a
  joined pair, is replaced by one record per chest with a copy of the lock (same credential, combination, state, item,
  origin and removal policy). Checked when a Lootr chest appears in a live level and when a chunk with such a record loads.
- **Verified** on a production NeoForge 21.1.248 server with Lootr 1.21.1-1.11.38.127: a world saved by 1.8.2 with a
  joined record over two converted chests was split on load; a double chest locked and converted under 1.8.3 was split
  live; an ordinary vanilla double chest kept its one joined lock. The `locks:inject` loot modifier adds Locks items to
  `minecraft:chests/simple_dungeon` at startup and after `/reload`.
- [ ] Not yet run: a player client looking at the two lock models, picking one of them, and keys/rings on both.

## Create Vaults, Datapack Commands and Key System: 1.8.2 parity with Forge 1.20.1

Everything in Locks Reforged 1.8.2 for Forge 1.20.1 is ported: 128-bit credentials and the one credential policy
(`common/key/`), the validated ring inventory with its quarantine (`common/storage/KeyRingInventory`, `RingLayout` for the
1.20.1 migration), the slot-bound ring screen and the Curios open request, deterministic key use, the record authority
(`common/storage/LockRecordStore` + `RecordAuthority`), operation-time item-handler guards
(`common/service/GuardedItemHandler`), the 1.8.2 command semantics (`common/command/LocksCommands` with
`common/service/LockMutationService`), the netherite upgrade recipe, and the Create adapter in `common/compat/create/` with
its hooks in `mixin/compat/create/` (`locks_create.mixins.json`, gated by `CreateCompatMixinPlugin` and listed in
`neoforge.mods.toml`). References: `docs/commands.md`, `docs/create-compatibility.md`, `docs/key-system.md`.

**NeoForge differences:** credentials are the `locks:credential` (UUID) and `locks:lock_id` (integer) components, and a
ring's set-aside entries the `locks:key_ring_quarantine` component; 1.20.1 and Forge 1.8.2 stacks migrate from
`custom_data`. The vanilla-container guard is the `LockedContainerCapability` provider handing out guarded handlers for
container block entities, not getCapability mixins. Tombstones are confirmed from the saved `locks:lockable_storage`
attachment. The crafting-grid hook is 1.21's `CraftingMenu#slotChangedCraftingGrid`; the mechanical crafter is recognised by
Create's `MechanicalCraftingInput`; a vault guard retires when Create replaces its `ICapabilityProvider` holder; dismantling
wrenches are `c:tools/wrench`. Only Create's 6.0 line exists for NeoForge 1.21.1. The protocol is `7`.

| Component | Verified against | Support |
|---|---|---|
| Create | 6.0.10 (Modrinth `UjX6dr61`, sha256 `ef87fe57...e37a`) | Item vaults, mechanical-crafter key pairing, contraption refusal. Accepted: 6.0.x; anything else reported, no vault locks. |

**Verified (runtime):**
- Dev dedicated server (`runServer -PdoorProfile=create`, NeoForge 21.1.248, scratch flat world, RCON + `/locksdev` fake
  players), 2026-11-01:
  - All five Create hooks applied; `inspect create` reports vault locks and crafter pairing supported.
  - `ensure` on a single chest (fixed) and a double chest; repeated `ensure` keeps the record (`0 needed relocking`);
    `ensure` with another tier refused as a conflict; `query` default/`present`/`unlocked` counts; `unlock` and repeated
    `relock` return 1 with `1`/`0 changed`; `relock` with no lock fails (`store success` 0); `query` with no lock returns 0
    (`store success` 1); `area preview`/`unlock`/`relock`/`query` count two records including one reaching outside the
    region; `info` on either half of a double chest.
  - A chest handler fetched while unlocked (`/locksdev handler grab`, a `GuardedItemHandler`) inserted 5, then inserted and
    extracted 0 once locked, 5 again after a ring unlock and 0 after the ring relocked; a hopper above a locked double chest
    kept its items, emptied once unlocked and stopped again when relocked; a hopper under it pulled nothing while locked and
    7 items once unlocked.
  - A held key ring unlocked and relocked a double chest; the ring refused a blank, a key ring, the Master Key, a diamond
    and an unpaired key through its item handler; a key opened and relocked a double chest from the other half; sneak +
    empty hand did not remove a fixed lock and removed a removable one with exactly one dropped item, which carried its
    `locks:credential` and `locks:lock_length` components.
  - A 2x2x4 vault along X locked whole from a member (`ensure ... removable false`); `query` and `info` from any member;
    a hopper above and a hopper below refused while locked, resumed on unlock and refused again after relocking; a 2x2x1
    layer placed against the locked vault formed its own vault while the same layer merged with an unlocked 2x2x2 vault
    (2x2x3); wrench and sneak-wrench on the locked vault left it intact, sneak-wrench dismantled an unlocked member;
    windmill-bearing assembly refused with Locks' message (`LastException`) under the locked vault and under a locked chest,
    while a vault without a lock got as far as Create's own "not enough sails".
  - Restart test: a chunk copy forced to an older revision and the opposite state (`/locksdev stale`) was saved; after a
    restart the record stayed locked at its newer revision with the disagreement logged, and the vault's lock, protection
    and membership were unchanged.
  - Removing a two-chunk lock created a tombstone waiting for two chunk saves, cleared as soon as both were saved. (The
    second chunk stayed loaded as a border chunk of the forced one, so "removed while a chunk was unloaded" is covered by
    `RecordAuthorityTest`, not by this run.)
  - Example datapack: `/function arena:start` relocked an open chest before refilling it; another cycle replaced the
    rewards without accumulating and left one boss; one pending schedule; `/reload` spawned nothing; `schedule function`
    relocked; a repeating command block ran `locks query`; with the chest gone the cycle stopped with `#failed 1`; after
    the chest was re-placed the cycle created a new fixed lock.
- Production jar (`locks_reforged-neoforge-1.21.1-1.8.2.jar`) on a NeoForge 21.1.248 dedicated server (installer
  build), RCON only, with Create 6.0.10, Curios 9.5.1 and Carry On 2.2.6.13: all five Create hooks applied; `inspect
  create`; a 3x3x6 vault along Z locked whole (fixed) from a non-controller block; hopper and chute insertion refused while
  locked, resumed immediately on unlock, refused again after relocking (the chute holding its cached handler); a 3x3x1
  layer against the locked vault formed a separate vault; lock, protection and membership unchanged after a restart.
  Without Create: clean startup, `inspect create` reports it absent, and `ensure`, `query`, `unlock`, `relock` and `info`
  work on a double chest.

### 1.8.2 Manual QA Script (NOT YET RUN — needs player clients or setups not built here)

Crafting and keys (dedicated server, two players):
- [ ] Every built-in tier: craft blank → pair → place → unlock → relock → remove → place again; the original key works.
- [ ] 2x2 and 3x3 grids; a fresh creative or `/give` lock put straight into the grid pairs and the key matches it.
- [ ] Copy from a key; shift-craft a stack of blanks; cancel the preview; full inventory; renamed and enchanted sources.
- [ ] A stackable third-party source tagged `locks:keys`: counts conserved, one blank per key.
- [ ] Damaged-credential and unrelated items in the grid: no result, nothing changed.
- [ ] Mechanical crafters on Create 6.0.10: the source returns once, the key matches; `allowRegularCraftingInCrafter =
      false` respected; stalled output, chunk reload and breaking the crafter mid-craft.
- [ ] Diamond lock paired before placing, and one placed and removed: upgrade both to netherite in a smithing table;
      compare pin count, credential, name, enchantments and Awareness owner.
- [ ] Held ring, Curios ring, key, wrong key, Master Key and Awareness on the same chest.
- [ ] Ring screen: every click type, number-key and off-hand swaps on the ring, dropping it, two worn rings, death and
      disconnect, full inventory, recovery of quarantined entries.
- [ ] Sneak + right-click the air opens the worn ring; ordinary block clicks are unaffected.

Vaults:
- [ ] 1x1x1, 1x1x3, 2x2x6 and 3x3x9 vaults, both axes, every face, controller and member, negative coordinates, a vault
      across a chunk border and a restart with the opposite chunk-load order.
- [ ] Wrench rotation and splitting by a real player; funnels, mechanical arms, packagers, stock links and item hatches.
- [ ] Pistons, gantries, pulleys, elevators, minecart assemblers and trains refuse a vault with a lock.
- [ ] Carry On present: no part of a vault with a lock can be picked up.

Arenas:
- [ ] A player keeps a chest screen open during a reset and cannot take the new rewards; a player one pin from finishing
      cannot finish after a reset.
- [ ] Barrels and both halves of a double chest; `execute in` another dimension; relative and local coordinates from a
      command block.
- [ ] Oversized regions and non-op callers refused with no change.

**Limitations:**
- Item-handler guards read the world on the server thread only. An operation from another thread, on a container or a
  Create vault, uses the server thread's last answer while no lock anywhere has changed since, and is refused otherwise.
- A container that is not a block entity built on `BaseContainerBlockEntity` (a modded inventory with its own block
  entity type) is refused while locked, as before, but a handler fetched from it while unlocked is not guarded.
- Two pre-1.8.2 locks sharing an integer credential stay opened by each other's keys.
- Moving locks with contraptions, vault addons and inventories exposed through other APIs than NeoForge's item handler are
  not supported.

## Door Compatibility: 1.8.1 parity with Forge 1.20.1

Everything in Locks Reforged 1.8.1 for Forge 1.20.1 is ported: door bindings on lock records, the operation guards, the
door adapters and their optional mod hooks, `/locks inspect door`, `/locks ensure` on modded doors, the
`[Compatibility.Doors]` config section, the geometry update and the dev-only `/locksdev` harness. A lock on a recognised
door binds the whole door and is checked on every path that opens it. Adapters live in `common/compat/door/` (pure
planners in `plan/`), optional mod hooks in `mixin/compat/door/` with their own config (`locks_doors.mixins.json`, gated
by `DoorCompatMixinPlugin` and listed in `neoforge.mods.toml`), and the operation boundary in `BlockStateBaseMixin`.

**NeoForge differences:** the click guard hooks 1.21's `BlockStateBase#useItemOn` and `#useWithoutItem`, each only for door
classes that implement that half themselves (`DoorAdapterRegistry#handlesUseItemOn`), and the neighbour guard hooks
`#handleNeighborChanged`. Hooks target Mojang names only (no SRG aliases). Lock storage goes through `LocksLevelServices`
and `ChunkLockData`, with `LockableHandler#updateGeometry` moving a record between chunk attachments; the geometry update
is `UpdateLockableGeometryPayload` and the protocol is `6`. Bound doors invalidate block capabilities on their members
only. Forge's `Player#canReach` checks are `canInteractWithBlock`.

| Mod (NeoForge 1.21.1) | Verified against | Support |
|---|---|---|
| Macaw's Doors | 1.1.5 (Modrinth `u7BRX44F`), 1.1.2 (`4EOKyL43`) | Garage doors and portcullises (retracting in 1.1.5, persistent in 1.1.2), Japanese/stable doors, 193 plain doors; garage code and 245-block registry identical to the Forge releases. Any other version: unsupported, logged, new locks refused. |
| Dramatic Doors | 1.21.1-3.3.2 (bytecode also checked for 3.3.1) | Tall, short and Create-style tall doors (`com.fizzware.dramaticdoors.neoforge.blocks`, plus the Create add-on doors); coupling helper; tooth-door tick. Accepted: 1.21.1-3.3.x. |
| Quark | 4.1-486 with Zeta 1.1-40 (bytecode also checked for 4.1-488) | Double-door requests validated; neighbour leaf checked through `useWithoutItem`. Accepted: 4.1-x. Quark 4.1-487 and later require NeoForge 21.1.252 or newer. |
| Double Doors | 7.5 with Collective 8.71 (bytecode also checked for 7.4) | Per-target checks on its direct state writes (`doubledoors_common_neoforge`); 7.5 opens doors through their setter. Accepted: 7.x. |
| ManyIdeas Doors / Core | Doors 2.0.2 with Core 3.1.0 and Recipes Library 4.0.2 (the hooks target Core; Core 3.0.0's targets also checked) | Big doors (binding), small double doors, redstone-key mode guard. Accepted Core: 3.0.x to 3.1.x. |
| Create | 6.0.10 (bytecode also checked for 6.0.0 and 6.0.8) | Stationary sliding/folding doors; contraptions refuse locked blocks and door locks. Accepted: 6.0.x. |

**Verified (runtime):**
- Dev dedicated server, fake-player interactions through the real server path (`/locksdev`, dev-only source set
  `src/devtest`, run with `-PdoorProfile=...`), with Macaw's 1.1.5, Dramatic Doors, Double Doors, ManyIdeas, Create and
  Quark installed together: all nine door adapters report active and all eleven hooks for those versions applied.
  - Macaw's 1.1.5 (27 checks, on a fresh world): close natively without a lock; sneak-place on a lower panel binds 20
    members/5 controls; another player cannot open from any panel, top or side, with an empty hand or an item; redstone
    beside a panel and at the native probe below the bottom panel refused; locked panel unbreakable; key unlock from a
    lower panel; sustained power opens it on unlock; retraction keeps the record with no drop; three unlocked open/close
    cycles; relocking an open door closes it first and the binding follows the regenerated panels; Awareness owner opens
    while locked, others and redstone refused; wooden portcullis lockable with the default config; stepped arch (12
    members, 3 controls) bound whole and refused from its tallest top and lowest panel; creative breaking a panel keeps
    the lock; destroying every control drops the lock exactly once. After a restart (6): same record, binding (19
    members after the creative break) and protection, Awareness door included.
  - Door limits changed live (5): an open garage whose closed footprint exceeds `Max Door Members` is refused untouched;
    a relock whose close needs more writes than `Max Door Operation Blocks` leaves the lock open and the door untouched,
    and `/locks relock` reports it; restoring the limits lets the same relock close and lock it.
  - Dramatic Doors 3.3.2 + Double Doors 7.5 (12): tall door locked from its upper third covers all three; no third opens
    it; redstone at the upper third refused; an unlocked partner opens alone while its coupling leaves the locked leaf
    shut, and the pair opens together once unlocked. Double Doors opens the unlocked vanilla leaf while the locked one
    stays shut; both open once unlocked; easy lock on a valid vanilla pair covers both leaves.
  - ManyIdeas Doors 2.0.2 + Core 3.1.0 (7): a big door placed by its item resolves through ManyIdeas' own geometry; one
    lock binds all 16 blocks; no block opens it; redstone refused; unlocked by key it opens natively; small double doors
    use their own adapter and a locked leaf stops the pair.
  - `/locks ensure` and redstone (15): garage, ManyIdeas big door, Create sliding door, Dramatic tall door, Macaw
    Japanese door and ManyIdeas double door, as in the production list below.
  - Structure template (4): a structure block saves a locked stepped arch; `/place template` creates a new bound record
    over the whole copy, the original keeps its own, and the copy protects every column.
  - Macaw's 1.1.2, own run (8): persistent family detected; one lock binds 10 members including a diagonal panel; no
    panel, diagonal included, opens it; redstone refused; placing a garage block against the locked door refused; key
    unlock, native open, relock closes every panel; locked panel unbreakable.
- Production jar (`locks_reforged-neoforge-1.21.1-1.8.1.jar`) on a NeoForge 21.1.248 dedicated server with Macaw's 1.1.5,
  Dramatic Doors 3.3.2, Double Doors 7.5 + Collective, Quark 4.1-486 + Zeta, ManyIdeas Doors 2.0.2 + Core 3.1.0 + Recipes
  Library 4.0.2 and Create 6.0.10 installed together (15): all nine door adapters report active, which requires each
  one's hooks to have applied in production, and Create's movement check registered; `/locks ensure` closes and binds a
  garage, a ManyIdeas big door (16 blocks), a Create sliding door, a Dramatic tall door, a Macaw Japanese door and a
  ManyIdeas double door; redstone refused on each; unlock under sustained power opens the garage; relock closes it again;
  ManyIdeas' own pairing cannot drive a locked leaf from its unlocked partner and opens both once unlocked. The same jar
  with no door mod (4): loads cleanly, vanilla door lock, redstone refusal, unlock and `/locks inspect door` work.

**Not yet run (manual QA):**
- Two players on an integrated client and a dedicated server: lock rendering at the attachment of a tall or open garage,
  HUD tooltip, lock picking reach and Auto-Pick on a garage, key rings, Curios rings and the Master Key on bound doors,
  offhand clicks, shocking on refused garage clicks.
- Quark's client-driven double doors (needs a client: the message path cannot be driven from the server); only its hook
  application is verified. Double Doors 7.4's direct door writes were checked in its bytecode, not in game.
- Villager and other AI against Macaw's Japanese doors, Create stations/elevators against locked world doors, Create
  contraption assembly refusal in game, Dramatic Doors' tooth door with Blueprint, ManyIdeas' player door sensor and
  redstone-key GUI.
- Chunk borders, unloaded columns and reverse chunk load order for bound doors; C2ME; explosions and pistons against
  garage panels; Carry On against a garage; structure templates with rotation and mirroring.
- Upgrading a world from Macaw's 1.1.2 to 1.1.5 in game (the migration is covered by planner tests only), and adoption
  of a pre-1.8.1 manual lock on a garage.

**Limitations:**
- Doors moving on Create contraptions are not supported: assembling a locked door, a bound door or a door carrying a lock
  is refused, and the lock stays where it was.
- Only the listed versions are supported. Any other version of a listed mod logs an error at startup, and new locks on
  its doors are refused; existing locks keep their data and whatever protection the remaining hooks give. Return to a
  supported version, or unlock and remove those locks there.
- Macaw's 1.1.5 itself writes a stale state back after a redstone toggle (a stray panel, or a top reading closed over an
  open door). Locks models it and never relies on the top's flag, but does not change Macaw's behaviour.
- A world saved by 1.8.1 opened with an older build sees bound door locks as plain locks over their bounding box.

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

- Door-opening protection guards the vanilla `DoorBlock` API. Mods that write door state directly need their own integration. Mob destruction such as zombies breaking doors remains outside the player break event used by the reference release. *1.8.0: zombies are now stopped from breaking locked doors through `LivingDestroyBlockEvent` while `Protect Lockables` is on; mods that break or replace doors by other means are still not covered. 1.8.1: the door mods under Door Compatibility are guarded at their own entry points and at the block-state dispatcher; other mods that write door state directly still need their own integration.*
- Automation protection covers item handlers and vanilla containers; fluids and energy are outside the original scope.
- The loaded lock index, numeric IDs, cross-chunk canonicalization and observer model follow Forge 1.7.5. This audit does not introduce the separately proposed future revision/tombstone/UUID persistence redesign.
- Lock removal deliberately loads every occupied server chunk to clear its saved copy. General protection queries remain non-blocking.
- Existing generated trade offers are persistent Minecraft data; config changes govern newly generated offers rather than rewriting offers already stored on villagers.
- Respawning Structures remains optional and reflective; API mismatch is logged. No actual 1.21.1 dependency jar was supplied for its runtime acceptance test.

## Build and upgrade requirements

Use Java 21, Minecraft 1.21.1 and NeoForge 21.1.248 or newer in the 21.1 series. The release filename is `locks_reforged-neoforge-1.21.1-1.8.1.jar`. To include Carry On support, vendor one compatible jar in `libs/` and run `./gradlew clean test build -PrequireCarryOn=true`.

Both peers need this NeoForge build (protocol 6, since 1.8.1). The Forge protocols (4, and 5 since Forge 1.8.1), the initial NeoForge protocol 4 and NeoForge protocol 5 (1.7.5 to 1.8.0) are incompatible. A world saved by 1.8.1 opened with an older build sees bound door locks as plain locks over their bounding box. Back up worlds before upgrading Minecraft. The combination migration preserves credentials and ownership, but intentionally replaces combinations previously derivable from public IDs. Downgrading to the old code is unsupported.
