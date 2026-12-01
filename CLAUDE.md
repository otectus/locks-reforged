# Locks Reforged — Forge 1.20.1 (Ported from 1.16.5)

## Quick Reference
- **Mod ID**: `locks`
- **Package**: `melonslise.locks` (original author's package, NOT com.otectus)
- **Version**: `mod_version` in `gradle.properties` (do not repeat it here)
- **MC**: 1.20.1 | **Forge**: 47.2.0 | **Java**: 17
- **Mappings**: Official
- **License**: CC BY-NC 3.0 (Attribution-NonCommercial)
- **Original Author**: Melonslise

## Purpose
Universal lock system for Minecraft. Locks can be dynamically attached to multiple blocks (including modded blocks). Features lock picking mechanic, keyring, master keys, and villager trades.

## Build
- `./gradlew build` — full build (output: build/libs/)
- `./gradlew compileJava` — compile-only
- `./gradlew runClient` — launch dev client
- `./gradlew runData` — run data generation

## Project Structure
```
src/main/java/melonslise/locks/
  ├── client/      — rendering, GUI, key bindings
  ├── common/      — items, blocks, capabilities, network, events, command (/locks), service (lock mutation, target geometry,
  │                  operation-time item-handler guards), enchantment (policy), worldgen
  │                  (key: credential codec, credential policy, deterministic key-use decision)
  │                  (capability: chunk storage, handler, LockRecordStore + RecordAuthority for multi-chunk records, key ring storage)
  │                  (compat/create: vault resolution, vault guard, crafter pairing commit; reflection only, no Create classes)
  │                  (compat: LootrChestLocks splits a lock left over two chests Lootr made independent; item: InjectedChestLootModifier)
  │                  (worldgen/locks: generated-container adapters, classifier, loot valuation, new-chunk pass, generation API)
  │                  (compat/door: door adapters, bindings, guards, lock service; compat/door/plan: pure planners over a CellView)
  └── mixin/       — 32 core mixins incl. 3 accessors (block-state dispatcher, chunk, level, door, piston, explosion, enchanting, anvil,
                     crafting grid, container capabilities, menus, etc.)
                     mixin/compat/door: 12 optional door-mod hooks (Macaw's, Dramatic, Double Doors, Quark, ManyIdeas, Create) + DoorCompatMixinPlugin
                     mixin/compat/create: 5 optional Create hooks (vault inventory, wrench, connectivity, contraption, crafter) + CreateCompatMixinPlugin
src/main/resources/
  ├── META-INF/mods.toml
  ├── META-INF/accesstransformer.cfg  — ATs for Frustum, LevelRenderer, GameRenderer, VillagerTrades, PistonStructureResolver, Explosion, loot tables
  ├── locks.mixins.json               — 32 entries (31 common + 1 client), always applied
  ├── locks_doors.mixins.json         — 12 optional door-mod hooks, each gated by mod version and target bytecode
  ├── locks_create.mixins.json        — 5 optional Create hooks, gated by Create release line (0.5.1.x, 6.0.x) and target bytecode
  └── assets/locks/, data/locks/
src/devtest/java/ — dev-only /locksdev fake-player harness; on runClient/runServer only, never in the jar
source-1.16.5/   — archived original source (porting reference)
```

## Key Dependencies
- **Curios** (5.14.1) — optional, keyring as curio slot (compileOnly API + runtimeOnly)
- **Carry On** (2.1.2.7) — optional, compiled only when vendored at `libs/`; adds `locks_carryon.mixins.json`
- **Create** (0.5.1.j and 6.0.8 verified) — optional, no compile-time dependency: vault locks, vault guards, merge/wrench/contraption
  refusal and mechanical-crafter key pairing through `locks_create.mixins.json`; Create internals read by reflection (`CreateVaults`).
  Runtime-tested on a production server (dev runs cannot load Create's jar-in-jar dependencies)
- **Door mods** (Macaw's Doors 1.1.2/1.1.5, Dramatic Doors 3.3.x, Quark 4.0, Double Doors 7.x, ManyIdeas Core 1.4.2–1.6.x, Create 6.0) —
  optional, no compile-time dependency (hooks target classes by name with Minecraft-typed signatures). Pinned releases can be put on
  the dev runtime with `-PdoorProfile=macaw115|macaw112|dramatic|quark|doubledoors|manyideas` (comma-separated)

## Porting Context
This mod was ported from 1.16.5 to 1.20.1. Key references:
- `PORTING_NOTES.md` — detailed migration guide (class renames, API changes)
- `KNOWN_ISSUES.md` — runtime testing status and resolved issues
- `source-1.16.5/` — original source for comparison

## Conventions
- Registration: DeferredRegister on MOD bus
- Capabilities: AttachCapabilitiesEvent for lock storage on chunks/levels
- Mixins: core mixins go in `src/main/resources/locks.mixins.json`. Hooks into optional door mods go in
  `locks_doors.mixins.json` (always packaged; `DoorCompatMixinPlugin` applies each only for its verified mod version after
  reading the target's bytecode, and records the outcome in `DoorCompat`). Target a door mod's own methods with
  `remap = false`; target its overrides of Minecraft methods by both names (`setOpen` and `m_153165_`).
  `locks_create.mixins.json` follows the same pattern for Create (`CreateCompatMixinPlugin`, outcomes in `CreateCompat`); its hooks
  use plain Mixin only (Forge 47.2.0 and Create 0.5.1.j ship no MixinExtras).
  `locks_carryon.mixins.json` is a fourth, optional config present only when the Carry On jar is vendored.
- Release check: `build` runs `verifyReleaseJar`, which opens the reobfuscated jar and fails unless every mixin config, mixin
  class, plugin, the refmap and the Create/door adapter classes are present and `mods.toml` carries the version.
  (1.7.2 deleted two dead root-level copies, `locks.mixins.json` and a stray `curios.mixins.json` that belonged
  to Curios itself; the project root is not a resource root, so neither was ever read.)
- Access Transformers: used for Frustum, renderers, villager trades, piston internals, explosion level, loot tables
- Official mappings (SRG names in AT config and mixin targets)
- Data generation: `./gradlew runData` with src/generated/resources/
- Tests: `./gradlew test` — plain JUnit 5, no FML/Bootstrap launch, so tests may only touch pure data classes
  (`BlockPos`, `CompoundTag`, `TagParser`, `FriendlyByteBuf`, `Direction`, `ChestType`, `RandomSource`, Gson, `Cuboid6i`,
  `Lock`, `Credential`, `UUIDUtil`) and pure policy classes (key decisions, pairing plans, ring layout, vault geometry,
  record authority); loot-valuation fixtures live in `src/test/resources/fixtures/loot/`. Anything needing
  `ItemStack`, config values, tags, `Level` or `Minecraft` must be manual QA — see KNOWN_ISSUES.md. No GameTest.
  Door planners take a `CellView` and are tested against hand-built worlds (`compat/door/plan/GarageWorld`); the Macaw's
  registry inventories are in `src/test/resources/fixtures/doors/`. World-level door checks use the dev-only `/locksdev`
  harness on `runServer` (see KNOWN_ISSUES.md, Door Compatibility); it also holds cached item handlers
  (`handler grab|insert|extract`), builds key rings (`ring`, `ring_insert`) and writes stale chunk copies (`stale`).
