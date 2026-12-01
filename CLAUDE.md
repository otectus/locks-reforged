# Locks Reforged — NeoForge 1.21.1 (Ported from Forge 1.20.1)

## Quick Reference
- **Mod ID**: `locks`
- **Package**: `melonslise.locks` (original author's package, NOT com.otectus)
- **Version**: `mod_version` in `gradle.properties` (do not repeat it here); feature parity target is Locks Reforged 1.8.0 for Forge 1.20.1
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
  │   ├── compat/         — Curios, Carry On, Respawning Structures adapters
  │   ├── config/         — ModConfigSpec configs (server, common, client)
  │   ├── container/      — menus (KeyRing, LockPicking), mode/policy classes
  │   ├── enchantment/    — EnchantmentPolicy (enablement, effects, acquisition weights), snapshot, trader lock offer
  │   ├── event/          — mod-bus and game-bus event handlers
  │   ├── init/           — registration (blocks, items, data components, menus, networks, attachments, etc.)
  │   ├── item/           — item implementations, LocksItemData (data component accessor)
  │   ├── loot/           — global loot modifier
  │   ├── migration/      — legacy NBT→DataComponents migration, fixture-based tests
  │   ├── network/        — payload types (toclient/, toserver/), LocksSync handler
  │   ├── recipe/         — key pairing, key recipes
  │   ├── service/        — LockMutationService (command/respawn resets), LockTargetResolver (chest/barrel/door geometry), ContainerViewGuard
  │   ├── steel/          — steel material policy and condition
  │   ├── storage/        — ChunkLockData and PendingGeneratedLocks (attachments), LockableHandler (level-global service), persisted SavedData
  │   ├── util/           — Lock, Lockable, geometry, policy base classes
  │   └── worldgen/       — features, placements and generation policy (worldgen/locks: generated-container adapters, classifier,
  │                         loot valuation, new-chunk pass, generation API)
  └── mixin/ (no client mixins; the 1.20.1 `LevelRendererMixin` was replaced by `RenderLevelStageEvent`)
      ├── (18 common mixins incl. 2 accessors: ChestBlock, DoorBlock, Explosion, Hopper, Level, Piston, PistonStructureResolver, ServerLevel, StructureTemplate, EnchantmentHelper, EnchantedBookTrade, VillagerTradingManager accessor, EnchantmentMenu, EnchantWithLevelsFunction, EnchantRandomlyFunction, AnvilMenu, ChestMenu, CompoundContainer accessor)
      └── carryon/ (3 mixins + plugin, compiled only when libs/carryon-neoforge-*.jar is present)
src/main/resources/
  ├── META-INF/neoforge.mods.toml
  ├── META-INF/accesstransformer.cfg  — 3 entries (GameRenderer.getFov, PistonStructureResolver.level, PistonStructureResolver.startPos)
  ├── locks.mixins.json               — 18 common mixins; the ONLY manifest the build packages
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
docs/LOCKS_REFORGED_NEOFORGE_PORT.md — reference spec the port followed
```

## Key Dependencies
- **Curios** (`curios_version` from `gradle.properties`) — optional, keyring as curio slot (compileOnly API + runtimeOnly)
- **Carry On** — optional, enabled by vendoring `libs/carryon-neoforge-*.jar` (git-ignored); targets confirmed against 2.2.6; pickup/placement gameplay QA pending (compat mixins and `locks_carryon.mixins.json` added via `processResources` placeholder when jar present)
- **Respawning Structures** — reflection-only, gated on `ModList.isLoaded`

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
- **Item state**: **DataComponents** only (`LocksDataComponents`), accessed exclusively through `LocksItemData`; legacy NBT (`minecraft:custom_data`) is read by migration path and never written
- **Enchantments**: data-driven JSON under `data/locks/enchantment/` (12 total, 7 lock-side, 5 pick-side) with `LocksEnchantments` holding `ResourceKey`s. Every effect level and availability check goes through `EnchantmentPolicy` (keyed by `ResourceKey`); never read an `Enable ...` switch directly
- **Networking**: `CustomPacketPayload` records registered in `LocksNetwork` (NeoForge protocol 5; server/menu request sequencing is independent of Forge protocol 4)
- **Loot injection**: global loot modifier `locks:inject` via `LocksLootModifier` (replaces event-based 1.20.1 approach)
- **Container blocking**: high-priority `Capabilities.ItemHandler.BLOCK` provider in `LockedContainerCapability` plus hopper mixin; capabilities are invalidated on every lock change, and `ChestMenuMixin` makes open chest-style views invalid once locked
- **Recipe conditions**: `neoforge:conditions` with `MapCodec` in `LocksConditions`; steel gate is `locks:steel` condition
- **Steel tags**: `c:ingots/steel`, `c:nuggets/steel`, `c:ores/steel` (common namespace)
- **Config**: three `ModConfigSpec` files (server, common, client) with TOML names from `Locks.java`
- **Mixins**: `locks.mixins.json` is the only manifest packaged; `locks_carryon.mixins.json` is optional. `@OnlyIn(Dist.CLIENT)` marks client-only code, but entire `client/` package is client-side
- **Access Transformers**: used for GameRenderer, PistonStructureResolver (3 entries, all on Mojang official names)
- **Data generation**: `./gradlew runData` with `src/generated/resources/`
- **Tests**: `./gradlew test` runs under ModDevGradle's `unitTest` launch which bootstraps game and mod registries (so tests may build `ItemStack`s), but **NOT** datapack registries (enchantments, loot tables) — say this precisely; no GameTests. Loot-valuation fixtures live in `src/test/resources/fixtures/loot/`
- **Tooling note**: `C:\Projects\.mcmod-tools\modmap.py` and `check_mod.py` assume Forge 1.20.1 layouts and do not work correctly on this project; no MODMAP.md is kept

## Parity audit

See `docs/PARITY_AUDIT_1.7.5.md` for the 1.7.5 fixes, comparison coverage and validation; the 1.8.0 parity work is in `CHANGELOG.md` and `KNOWN_ISSUES.md`, and `docs/ADMINISTRATION.md` documents its commands and settings. Read `KNOWN_ISSUES.md` before claiming runtime or legacy-world acceptance. Historical implementation specs describe their original releases, not current version/loader requirements.
