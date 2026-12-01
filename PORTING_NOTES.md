# Locks Reforged 1.7.5 — NeoForge 1.21.1 port

The behavior reference is Forge 1.20.1 release 1.7.5, commit `51b7a7d`. Both builds use mod version 1.7.5. The original NeoForge draft's 1.8.0 label is superseded. [CHANGELOG.md](CHANGELOG.md) records corrections and [KNOWN_ISSUES.md](KNOWN_ISSUES.md) records validation.

## Toolchain and metadata

- Minecraft 1.21.1, NeoForge 21.1.248, Java 21, ModDevGradle 2.0.141, Mojang official mappings.
- Metadata: `META-INF/neoforge.mods.toml`. No Forge metadata or refmap ships.
- Output: `build/libs/locks_reforged-neoforge-1.21.1-1.7.5.jar`.
- `processResources` tracks version/config substitutions and writes UTF-8, so version edits update packaged metadata.
- Resource pack format 34; supported formats 34–48 include the 1.21.1 data pack format 48.
- Use `ResourceLocation.fromNamespaceAndPath` or `Locks.id`; the old public constructor is unavailable.

## Registries, items and enchantments

Deferred registers run on the mod bus. Item state uses `LocksDataComponents` and `LocksItemData`: credential, open state, length, owner, legacy pick strength and immutable key-ring contents. Persistent and network codecs use the same IDs. Data components replace old item NBT, while a typed legacy reader imports `minecraft:custom_data`.

Pristine picks retain Forge 1.7.4/1.7.5 stacks of 64 through the NeoForge stack-sensitive hook. Component defaults remain valid for durable items; wear operates on one copied pick and explicitly commits inventory changes. Mending, Unbreaking, near misses, Sturdy, Finesse, Last Catch and the netherite toggle retain their behavior. Books cannot enchant a multi-pick stack.

All 12 enchantments are JSON under `data/locks/enchantment`. The three exclusive sets preserve Silent/Shocking, Complexity/Auto-Pick and Finesse/Last Catch incompatibilities. Config toggles filter acquisition through `EnchantmentHelperMixin` and `EnchantedBookTradeMixin`, and effect reads honor the same toggles. Pick enchantments are table-enchantable according to their configured enchantability. Attunement reads the stack's keyed holders on remote clients as well as servers.

## Storage and legacy migration

- `ChunkLockData` is the `locks:lockable_storage` attachment on chunks. Deserialize into chunk-local storage; register canonical records on the server thread during chunk load.
- `LocksLevelServices` holds the per-level loaded index. Explicit level unload/server stop cleanup is required because handlers reference their levels; client logout clears only the client level.
- `LocksSavedData` retains `LastId` and Forge 1.7.5 `ComboSalt` in `locks_lockables.dat`. Resolve the overworld salt before chunk deserialization. Worker threads consult the cached salt and do not mutate SavedData.
- A `Lock` is generated, restored or a client view. Generated combinations never use the public key credential as their seed. Stored permutations are validated and copied. `ComboVersion` makes migration idempotent.
- Import legacy chunk `ForgeCaps`, nested key-ring items and structure stacks with the item-stack data fixer. The outer chunk may already carry today's DataVersion even though its opaque embedded items still have `Count`/`tag`; detect that old shape before conversion.
- ProtoChunk promotion copies attachments. ImposterProtoChunk delegates attachments to its wrapped chunk, but an already-loaded neighbour must also be registered and synchronized immediately because its load event will not run again.
- Observers intentionally preserve the Forge dirty/sync path. Since 1.8.2 removal loads no chunk: a record spanning several chunks is also held by the dimension's `LockRecordStore` (`data/locks_records.dat`) with a growing revision, and a deletion leaves a tombstone until every chunk it touched was saved without it, so a stale chunk copy loses whatever order chunks load in. Ordinary protection queries stay non-blocking.

## Networking and menus

Six `CustomPacketPayload` records are explicitly registered serverbound or clientbound. NeoForge protocol **5** prevents initial-port clients from decoding the new layout. It is independent of Forge protocol 4.

Only public lock state crosses the wire. Picking requests carry container ID, sequence and pin; results include the same identity, authoritative progress and terminal state. The server validates hand, reach, mode, dimension and canonical target, replays duplicates without wear, and commits unlock on the final pin. The client rejects stale replies before updating its menu or screen and retries the same pending request after timeout.

Menus use `IMenuTypeExtension`, `IContainerFactory` and `ServerPlayer.openMenu` with registry-aware buffers. Key-ring shift-clicks go through the ring's own item handler, which writes the component; mutating a copied stack and calling `Slot.setChanged()` would lose or duplicate partial transfers. Since 1.8.2 the ring menu is bound to the exact slot it was opened from.

## Protection, events and rendering

The common mixin manifest contains 12 entries: chest, door, explosion, hopper, level, piston, piston resolver, server level, structure template, enchantment candidates, book trades and the trade-manager invoker. NeoForge's item-handler provider blocks automation before normal providers, with a zero-slot handler while locked; capability invalidation follows add/remove/state changes. The hopper mixin covers vanilla's direct Container fallback. Fluids and energy remain outside the original protection scope.

NeoForge event types determine the bus. Player inventory processing uses `PlayerTickEvent.Pre`. Client screen registration uses `RegisterMenuScreensEvent`; model predicates are enqueued from client setup.

Rendering uses `RenderLevelStageEvent.AFTER_TRANSLUCENT_BLOCKS` and a GUI layer above the hotbar. Idle swing progress is finite, the selection volume includes both endpoints, and raw GUI draws flush pending batches. Fabulous/underwater/shader visuals remain a manual acceptance check. Three access transformers remain: `GameRenderer.getFov` and the piston resolver's `level`/`startPos` fields.

## World resources and optional integrations

Recipes/loot/tags use singular 1.21 directories, result `id`, common `c:` tags, `neoforge:conditions` and `neoforge:add_features`. A global loot modifier replaces Forge loot-table event injection. Steel uses the same per-material fallback policy and configurable modes. Copper mechanisms use nuggets when available and four ingots otherwise.

Trade classes are public, but trade events fire before SERVER config loads. The startup handler rebuilds the original trade lists through a mixin invoker after config is available; default quantities, prices, professions and category switches are preserved.

Curios is optional (9.5.1+1.21.1 compile API/runtime). Carry On 2.2.6.13 is optional and compiled from `libs/carryon-neoforge-*.jar`; use `-PrequireCarryOn=true` for releases that promise this support. Its three mixins are packaged and declared together. Adapter detection checks a class resource without trying to load a mixin. Failed transfer entries and their origin remain on the block entity for recovery. Respawning Structures uses the existing optional reflective callback; absence is safe, but its 1.21.1 API and gameplay need a real integration check.

## Validation commands

```sh
./gradlew clean test build -PrequireCarryOn=true
./gradlew runData
./gradlew runServer
./gradlew runClient
```

Tests run under ModDevGradle's game/mod bootstrap. Pure policy tests, components, saved-data migration, inventory handling and payload codecs are automated. Datapack registries and actual gameplay require runtime checks. The original design document in `docs/LOCKS_REFORGED_NEOFORGE_PORT.md` is historical; this file and the audit report describe the current implementation.
