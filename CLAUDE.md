# Locks Reforged — NeoForge 1.21.1 (Ported from Forge 1.20.1)

## Quick Reference
- **Mod ID**: `locks`
- **Package**: `melonslise.locks` (original author's package, NOT com.otectus)
- **Version**: `mod_version` in `gradle.properties` (do not repeat it here); feature parity target is Locks Reforged 1.8.3 for Forge 1.20.1
- **MC**: 1.21.1 | **NeoForge**: see `gradle.properties` `neoforge_version` | **Java**: 21
- **Mappings**: Mojang official
- **Build System**: ModDevGradle (version in `build.gradle` plugins block)
- **License**: CC BY-NC 3.0 (Attribution-NonCommercial)
- **Original Author**: Melonslise

## Purpose
Universal lock system for Minecraft. Locks can be dynamically attached to multiple blocks (including modded blocks). Features lock picking mechanic, keyring, master keys, and villager trades.

## Build
- `./gradlew build -PrequireCarryOn=true` — release build with the vendored Carry On adapter (output: build/libs/)
- `./gradlew compileJava` — compile-only
- `./gradlew runClient` — launch dev client
- `./gradlew runServer` — launch dev dedicated server
- `./gradlew runData` — run data generation
- `./gradlew test` — run JUnit suite
- `C:\Projects\.mcmod-tools\gradlew-quiet.ps1 -Project <dir> -Task <task>` — quiet wrapper (errors and result only)

## Project Structure
```
src/main/java/melonslise/locks/
  ├── client/
  │   ├── event/          — client-side event handlers
  │   ├── gui/            — lock-picking screen, key ring screen
  │   ├── gui/sprite/     — sprite rendering, animation actions
  │   ├── gui/sprite/action/  — sprite action types
  │   ├── init/           — item model properties, render types, screen registration
  │   ├── network/        — client payload handler
  │   └── util/           — client utilities
  ├── common/
  │   ├── command/        — `/locks` (LocksCommands) and `/locks generation` diagnostics
  │   ├── compat/         — Curios, Carry On, Respawning Structures adapters; LootrChestLocks splits a lock left over two chests Lootr made independent
  │   │                     (compat/door: door adapters, bindings, guards, lock service; compat/door/plan: pure planners over a CellView)
  │   │                     (compat/create: vault resolution, vault guard, crafter pairing commit; reflection only, no Create classes)
  │   ├── config/         — ModConfigSpec configs (server, common, client)
  │   ├── container/      — menus (KeyRing, LockPicking), mode/policy classes
  │   ├── enchantment/    — EnchantmentPolicy (enablement, effects, acquisition weights), snapshot, trader lock offer
  │   ├── event/          — mod-bus and game-bus event handlers
  │   ├── init/           — registration (blocks, items, data components, menus, networks, attachments, etc.)
  │   ├── item/           — item implementations, LocksItemData (data component accessor, credential read/write and migration)
  │   ├── key/            — Credential (legacy integer / 128-bit codec), KeyCredentials (the one credential policy), KeyUseDecision
  │   ├── loot/           — global loot modifier
  │   ├── migration/      — legacy NBT→DataComponents migration, fixture-based tests
  │   ├── network/        — payload types (toclient/, toserver/), LocksSync handler
  │   ├── recipe/         — key pairing, key recipes
  │   ├── service/        — LockMutationService (command/respawn resets), LockTargetResolver (chest/barrel/door geometry), ContainerViewGuard,
  │   │                     GuardedItemHandler (operation-time item-handler guard)
  │   ├── steel/          — steel material policy and condition
  │   ├── storage/        — ChunkLockData and PendingGeneratedLocks (attachments), LockableHandler (level-global service), persisted SavedData
  │   │                     (LocksSavedData; LockRecordStore + RecordAuthority for multi-chunk records), KeyRingInventory + RingLayout
  │   ├── util/           — Lock, Lockable, geometry, policy base classes
  │   └── worldgen/       — features, placements and generation policy (worldgen/locks: generated-container adapters, classifier,
  │                         loot valuation, new-chunk pass, generation API)
  └── mixin/ (no client mixins; the 1.20.1 `LevelRendererMixin` was replaced by `RenderLevelStageEvent`)
      ├── (23 common mixins incl. 2 accessors: BlockStateBase (door dispatcher guard), ChestBlock, DoorBlock, Explosion, Hopper, Level, Piston, PistonStructureResolver, ServerLevel, StructureTemplate, EnchantmentHelper, EnchantedBookTrade, VillagerTradingManager accessor, EnchantmentMenu, EnchantWithLevelsFunction, EnchantRandomlyFunction, AnvilMenu, ChestMenu, CompoundContainer accessor, CraftingMenu (pairing source credential), DispenserMenu, HopperMenu, ShulkerBoxMenu)
      ├── compat/door/ (12 optional door-mod hooks: Macaw's, Dramatic, Double Doors, Quark, ManyIdeas, Create + DoorCompatMixinPlugin)
      ├── compat/create/ (5 optional Create hooks: vault inventory, wrench, connectivity, contraption, crafter + CreateCompatMixinPlugin)
      └── carryon/ (3 mixins + plugin, compiled only when libs/carryon-neoforge-*.jar is present)
src/main/resources/
  ├── META-INF/neoforge.mods.toml
  ├── META-INF/accesstransformer.cfg  — 3 entries (GameRenderer.getFov, PistonStructureResolver.level, PistonStructureResolver.startPos)
  ├── locks.mixins.json               — 23 common mixins, always applied
  ├── locks_doors.mixins.json         — 12 optional door-mod hooks, each gated by mod version and target bytecode
  ├── locks_create.mixins.json        — 5 optional Create hooks, gated by the Create 6.0.x release line and target bytecode
  ├── locks_carryon.mixins.json       — optional, present only when Carry On jar is vendored
  └── assets/locks/, data/locks/
      ├── recipe/
      ├── loot_table/, loot_table/inject/
      ├── tags/{item,block,enchantment}/
      ├── tags/enchantment/exclusive_set/
      ├── enchantment/
      ├── damage_type/
      ├── loot_modifiers/
      ├── curios/{slots,entities}/
      ├── neoforge/biome_modifier/
      ├── lock_types/, lockpick_types/
      ├── worldgen/{configured_feature,placed_feature}/
      └── data/c/tags/{item,block}/, data/neoforge/loot_modifiers/, data/curios/tags/, data/minecraft/tags/
src/devtest/java/ — dev-only /locksdev fake-player harness; on runClient/runServer only, never in the jar
docs/LOCKS_REFORGED_NEOFORGE_PORT.md — reference spec the port followed
```

## Key Dependencies
- **Curios** (`curios_version` from `gradle.properties`) — optional, keyring as curio slot (compileOnly API + runtimeOnly)
- **Carry On** — optional, enabled by vendoring `libs/carryon-neoforge-*.jar` (git-ignored); targets confirmed against 2.2.6; pickup/placement gameplay QA pending (compat mixins and `locks_carryon.mixins.json` added via `processResources` placeholder when jar present)
- **Respawning Structures** — reflection-only, gated on `ModList.isLoaded`
- **Create** (6.0.10 verified; 6.0.x is the only line released for NeoForge 1.21.1) — optional, no compile-time dependency:
  vault locks, vault guards, merge/wrench/contraption refusal and mechanical-crafter key pairing through
  `locks_create.mixins.json`; Create internals read by reflection (`CreateVaults`). Runs on the dev server with
  `-PdoorProfile=create`, and was also checked with the production jar on a NeoForge dedicated server
- **Door mods** (NeoForge 1.21.1 releases: Macaw's Doors 1.1.2/1.1.5, Dramatic Doors 1.21.1-3.3.x, Quark 4.1, Double Doors 7.x,
  ManyIdeas Core 3.0.x–3.1.x, Create 6.0) — optional, no compile-time dependency (hooks target classes by name with
  Minecraft-typed signatures). Pinned releases can be put on the dev runtime with
  `-PdoorProfile=macaw115|macaw112|dramatic|quark|doubledoors|manyideas|create` (comma-separated)

## Porting Context
This mod was ported from Forge 1.20.1 (see `C:\Projects\locks-reforged`, git remote `forge-1.20.1`) to NeoForge 1.21.1. Key references:
- `PORTING_NOTES.md` — detailed 1.20.1→1.21.1 migration guide (API changes, class replacements)
- `KNOWN_ISSUES.md` — runtime QA status and known limitations
- `docs/LOCKS_REFORGED_NEOFORGE_PORT.md` — specification document for the port

## Conventions
- **Registration**: `DeferredRegister` on MOD bus; `Locks(IEventBus, ModContainer)` constructor calls all init classes
- **Event routing**: `@EventBusSubscriber(modid = Locks.ID)` on classes with `@SubscribeEvent` methods; game-bus vs mod-bus is automatic by event type in NeoForge
- **Lock storage**: chunk-local attachment `locks:lockable_storage` (`LocksAttachments`, `ChunkLockData`) plus per-level `LockableHandler` in `LocksLevelServices` (WeakHashMap, synchronized)
- **Player selection**: non-serialized entity attachment
- **Item state**: **DataComponents** only (`LocksDataComponents`), accessed exclusively through `LocksItemData`; legacy NBT (`minecraft:custom_data`) is read by migration path and never written. Credentials are `locks:credential` (UUID) or `locks:lock_id` (legacy integer), never both, read and created only through `KeyCredentials`
- **Enchantments**: data-driven JSON under `data/locks/enchantment/` (12 total, 7 lock-side, 5 pick-side) with `LocksEnchantments` holding `ResourceKey`s. Every effect level and availability check goes through `EnchantmentPolicy` (keyed by `ResourceKey`); never read an `Enable ...` switch directly
- **Networking**: `CustomPacketPayload` records registered in `LocksNetwork` (NeoForge protocol 7 since 1.8.2; the NeoForge protocol line is independent of Forge's)
- **Loot injection**: global loot modifier `locks:inject` via `LocksLootModifier` (replaces event-based 1.20.1 approach)
- **Container blocking**: high-priority `Capabilities.ItemHandler.BLOCK` provider in `LockedContainerCapability` plus hopper mixin; an unlocked container block entity gets the providers' own handler wrapped in a `GuardedItemHandler` that re-checks the lock on every operation, capabilities are invalidated on every lock change, and the chest, hopper, dispenser and shulker box menu mixins make open views invalid once locked
- **Recipe conditions**: `neoforge:conditions` with `MapCodec` in `LocksConditions`; steel gate is `locks:steel` condition
- **Steel tags**: `c:ingots/steel`, `c:nuggets/steel`, `c:ores/steel` (common namespace)
- **Config**: three `ModConfigSpec` files (server, common, client) with TOML names from `Locks.java`
- **Mixins**: core mixins go in `locks.mixins.json`. Hooks into optional door mods go in `locks_doors.mixins.json` (always packaged and listed in `neoforge.mods.toml`; `DoorCompatMixinPlugin` applies each only for its verified mod version after reading the target's bytecode, and records the outcome in `DoorCompat`); target a door mod's own methods with `remap = false`, by their Mojang names only. `locks_create.mixins.json` follows the same pattern for Create (`CreateCompatMixinPlugin`, outcomes in `CreateCompat`).
  `locks_carryon.mixins.json` is optional. Release check: `build` runs `verifyReleaseJar`, which opens the built jar and fails unless
  `neoforge.mods.toml` lists exactly the expected mixin configs and every config, mixin class, plugin, the Create/door adapter classes
  and the version are present. `@OnlyIn(Dist.CLIENT)` marks client-only code, but entire `client/` package is client-side
- **Access Transformers**: used for GameRenderer, PistonStructureResolver (3 entries, all on Mojang official names)
- **Data generation**: `./gradlew runData` with `src/generated/resources/`
- **Tests**: `./gradlew test` runs under ModDevGradle's `unitTest` launch which bootstraps game and mod registries (so tests may build `ItemStack`s), but **NOT** datapack registries (enchantments, loot tables) — say this precisely; no GameTests. Loot-valuation fixtures live in `src/test/resources/fixtures/loot/`.
  Door planners take a `CellView` and are tested against hand-built worlds (`compat/door/plan/GarageWorld`); the Macaw's
  registry inventories (regenerated from the NeoForge 1.21.1 jars) are in `src/test/resources/fixtures/doors/`, and
  `DoorRecordCodecTest` round-trips complete lock records with bindings. World-level door checks use the dev-only
  `/locksdev` harness on `runServer` (see KNOWN_ISSUES.md, Door Compatibility); it also holds cached item handlers
  (`handler grab|insert|extract`), builds key rings (`ring`, `ring_insert`) and writes stale chunk copies (`stale`)
- **Tooling note**: `C:\Projects\.mcmod-tools\modmap.py` and `check_mod.py` assume Forge 1.20.1 layouts and do not work correctly on this project; no MODMAP.md is kept

## Parity audit

See `docs/PARITY_AUDIT_1.7.5.md` for the 1.7.5 fixes, comparison coverage and validation; the 1.8.0, 1.8.1 (door compatibility) 1.8.2 (Create vaults, commands, key system) and 1.8.3 (Lootr double chests) parity work is in `CHANGELOG.md` and `KNOWN_ISSUES.md`, `docs/ADMINISTRATION.md` documents its commands and settings, and `docs/commands.md`, `docs/create-compatibility.md` and `docs/key-system.md` are the 1.8.2 references. Create hook targets were verified against the NeoForge Create 6.0.10 jar; recheck them in bytecode before widening `CreateCompatMixinPlugin`. Door-mod hook targets were verified against the NeoForge 1.21.1 release jars listed in `KNOWN_ISSUES.md`; recheck them in bytecode before widening a version gate in `DoorCompatMixinPlugin`. Read `KNOWN_ISSUES.md` before claiming runtime or legacy-world acceptance. Historical implementation specs describe their original releases, not current version/loader requirements.
