# Locks Mod Porting Notes

## Forge 1.20.1 → NeoForge 1.21.1

### Toolchain
- **Build System**: ForgeGradle 6.0 → ModDevGradle 2.0.141
- **Java**: 17 → 21
- **Forge/NeoForge**: 1.20.1-47.2.0 → 1.21.1-21.1.248
- **Mappings**: Mojang official, no Parchment
- **Mixins**: MixinGradle removed; mixins bootstrapped by NeoForge directly (no refmap/remapping in 1.21.1)
- **Access Transformers**: on Mojang official names only (not SRG)

### Namespace & ResourceLocation Factories
- `ResourceLocation.withDefaultNamespace(path)` → `ResourceLocation.fromNamespaceAndPath(namespace, path)`
- `new ResourceLocation(namespace, path)` still works but prefer the factory

### Registration: DeferredRegister → DeferredHolder
- `DeferredRegister.create(...)` and `.register(...)` now return `DeferredHolder<K, V>` instead of raw `RegistryObject<V>`
- `.get()` still works on holder
- `DeferredItem<T extends Item>` replaces `RegistryObject<Item>`; call `.asItem()` for compatibility
- All registrations call `.register(modBus)` on their `DeferredRegister`; the mod bus is passed to the constructor `Locks(IEventBus modBus, ModContainer)`

### Capabilities → Attachments + Level Service + SavedData
- **Chunk-level lock storage**: was `LOCKABLE_STORAGE` capability on chunks; now `AttachmentType<ChunkLockData>` registered in `LocksAttachments` with name `locks:lockable_storage` (same registry path for migration)
  - Serializer: `ChunkLockData.SERIALIZER` (DataComponentType.CODEC model)
  - Non-copyOnDeath (player selection is a separate attachment)
- **Level-level lock handler**: was `LOCKABLE_STORAGE` capability on levels; now `LockableHandler` held in `LocksLevelServices` (WeakHashMap<Level, LockableHandler>) with synchronization for C2ME
- **Persisted level state**: `LocksSavedData` (extends SavedData), holds the lock id counter (was on the handler, which was not persisted)
- **Item handler for key ring**: registered in `LocksCapabilities.java` via `RegisterCapabilitiesEvent#registerItem` with `Capabilities.ItemHandler.ITEM`
- **Container blocking**: separate `registerBlock` with `Capabilities.ItemHandler.BLOCK` provider in `LockedContainerCapability.java` stops hopper insertion into locked containers
- **Key ring data**: was raw `IItemHandler` stack; now `KeyRingContents` data component (`KeyRingItem`)

### Item NBT → DataComponents + LocksItemData + Legacy Migration
- All item state (Lock ID, Open, Length, Owner, legacy Pick Strength, Key Ring Contents) is now `DataComponentType`s registered in `LocksDataComponents`
  - Each has `.persistent()` codec and `.networkSynchronized()` stream codec
- `LocksItemData` is the **only class** that touches these components; reads legacy `minecraft:custom_data` keys and migrates them
- `verifyComponentsAfterLoad` is an `@Override` of the vanilla `Item` hook, invoked by the item-load machinery for every constructed/loaded stack (`LockingItem.java:54-58`); `inventoryTick` (`LockingItem.java:72`) is a separate backstop for `/give`/loot paths
- Legacy stacks stay valid — every `LocksItemData` getter reads component first, falls back to legacy tag

### Lock Pick Stacking & Durability
- Lock picks are damageable items with `Item.Properties.durability(n)` and `getMaxStackSize(ItemStack)` override restoring stackability
- `LockPickItem` carries the wear logic; wears are read from `LockPickStats` in the lock registry on every wrong pin

### Enchantments → Data-Driven JSON
- 12 enchantments (7 lock-side, 5 pick-side) defined as JSON under `data/locks/enchantment/`
- `LocksEnchantments` holds 12 `ResourceKey<Enchantment>` constants; no registry, no registration
- `LocksEnchantments.getLevel(world, key, stack)` reads the level and fetches the holder, returning 0 if not loaded or removed
- Exclusive sets: 3 files under `data/locks/tags/enchantment/exclusive_set/` (Silent/Shocking, Finesse/Last Catch, Auto-Pick/Complexity)
- Enchantability: pick-side enchantments read `enchantment_value` field from `data/locks/lockpick_types/*.json` and are tradeable/loot-able; no table-enchantable by default

### Networking → Payloads + LocksSync
- `SimpleChannel` removed; all packets are now `CustomPacketPayload` records with `StreamCodec`
- `LocksNetwork` registers all 6 payloads in `RegisterPayloadHandlersEvent`; protocol version string is hardcoded as `"4"`
- `LocksSync` provides only unconditional send helpers (`sendToTrackingArea`, `sendToChunk`, `sendTo`, `invalidateCapabilities`); `ChunkWatchEvent.Sent` handler `LocksGameEvents.onChunkSent` resends every lockable in the chunk each time a chunk is sent (replaces the 1.20.1 `ChunkMapMixin`)
- Clientbound handlers live in common `LocksNetwork` class (no client imports) and do not access the game instance; context player is their only state source

### Menus → IMenuTypeExtension / openMenu
- `MenuType` registration uses `IForgeMenuType` (unchanged)
- Menus opened via `openMenu()` common API (no server-specific `openContainer`)
- `LockPickingContainer` and `KeyRingContainer` implement extra data codecs for mode/selection passing

### Events: Game-Bus vs Mod-Bus, Renamed Classes, New Signatures
- `@EventBusSubscriber(modid = Locks.ID)` routes to mod bus; event type (ModBusEvent vs GameBusEvent) determines actual posting bus
- Renamed event classes and packages: `TickEvent.ServerTickEvent` → `TickEvent.ServerTickEvent` (same), `PlayerInteractEvent.RightClickBlock` → `PlayerInteractEvent.RightClickBlock` (same), but all under `net.neoforged.neoforge.event`
- `TriState` in interaction events (replaced `ActionResultType.FAIL/PASS/PASS_THROUGH`)
- `PlayerTickEvent.Post` for inventory tick (was `TickEvent.PlayerTickEvent.END`)

### Trades: Public VillagerTrades Inner Classes, No AT
- `VillagerTrades.ItemsForEmeralds` and `VillagerTrades.EnchantedItemForEmeralds` are public; no access transformers needed
- Trade events fire earlier (during `WorldLoader` before server config load); `LocksTradeEvents.cfg()` reads config defaults when not yet loaded

### Loot → Global Loot Modifier
- Replaces 1.20.1 `LootTableLoadEvent` handler
- Inject files are now ordinary loot tables at `data/locks/loot_table/inject/<path>.json`
- `LocksLootModifier` extends `LootModifier`, reads config patterns, rolls matching tables and adds their items to drops
- Registered in `LocksLootModifiers` as `IGlobalLootModifier` with `MapCodec`

### Config → ModConfigSpec
- Three `ModConfigSpec` files (server, common, client) built in their respective classes
- `Locks` constructor registers them with `container.registerConfig(Type.SERVER/COMMON/CLIENT, spec, filename)`
- File names are explicit in code (not generated) so upgraded instances keep their existing `locks-server/common/client.toml`
- Server config may be unloaded when trade events fire (WorldLoader phase); readers use `cfg(value)` that falls back to defaults

### Conditions → neoforge:conditions + MapCodec
- Recipe/advancement conditions register `MapCodec<ICondition>` in `NeoForgeRegistries.Keys.CONDITION_CODECS`
- `NativeSteelCondition.Query.CODEC` uses `comapFlatMap` so unknown values surface as codec errors (not exceptions)
- Condition is evaluated in recipe loading context via `ICondition.test(IContext)`

### Steel: c: Tags & Policies
- Locks populates `c:ingots/steel`, `c:nuggets/steel`, `c:ores/steel` (NeoForge common namespace)
- `NativeSteelPolicy` detects foreign steel and decides per-material whether Locks' fallbacks are active
- Recipe condition `locks:steel` and placement modifier `locks:steel_ore` gate the native recipes/generation
- Server config option `Steel Material Mode` (AUTO/FORCE_NATIVE/EXTERNAL_ONLY) overrides detection

### Biome Modifiers → neoforge:add_features
- Replaces 1.20.1 `BiomeLoadingEvent`
- Biome modifier JSON at `data/locks/neoforge/biome_modifier/add_locks_features.json` adds lock chest and steel ore features to appropriate biomes

### Datapack: Singular Directories & result.id
- Pack format: 26 (1.21.1)
- Singular: `recipe`, `loot_table`, `advancement`, `dimension`, `damage_type`, `enchantment`, `worldgen/`
- Recipes carry `"result": { "id": "item_id", "count": n }` instead of legacy top-level `result` and `resultCount`

### Mixins: Retargeted, Replaced, or Kept
| 1.20.1 Mixin | 1.21.1 Disposition | Notes |
|--------------|-------------------|-------|
| ChestBlockMixin | Retargeted | method signatures updated |
| DoorBlockMixin | Retargeted | guards `DoorBlock.setOpen` for villager-proof |
| ExplosionDamageCalculatorMixin | Retargeted | |
| HopperBlockEntityMixin | Retargeted → HopperBlockEntityMixin | blocks hopper insertion into locked container (extraction already stopped by capability provider) |
| LevelMixin | Retargeted | `hasNeighborSignal` now default method on SignalGetter; mixin provides override |
| PistonBlockMixin | Retargeted | blocks piston pushing locked blocks |
| PistonStructureResolverMixin | Retargeted | veto per-block in piston resolve; cannot express via `PistonEvent.Pre` |
| ServerLevelMixin | Retargeted | for tracking level load state |
| StructureTemplateMixin | Retargeted | carries locks when saving/loading structures |
| LevelRendererMixin (1.20.1) | Deleted, replaced by RenderLevelStageEvent | client-side lock rendering |
| 4 Loot mixins (1.20.1) | Deleted, replaced by GLM | loot injection now via LocksLootModifier |

### Access Transformers: 3 Kept, 6 Dropped
**Kept** (on Mojang official names):
- `GameRenderer.getFov(Camera, float, boolean)` — private, used by client lock renderer for FOV-correct projection
- `PistonStructureResolver.level` — private final, read by mixin for lock validation
- `PistonStructureResolver.startPos` — private final, read by mixin for lock validation

**Dropped** (no longer needed):
- `Frustum.cull` — 1.21.1 offers public API via `Frustum` itself
- `LevelRenderer.entityRenderDispatcher` — equivalent public access
- `VillagerTrades` — now public inner classes
- Explosion/level fields — equivalent mechanisms
- Loot table internals — GLM replaces direct table mutation

### Client: RenderLevelStageEvent, GuiGraphics, BufferBuilder Fluency, DeltaTracker
- Lock rendering: mixin removed, now uses `RenderLevelStageEvent` with stage `AFTER_TRANSLUCENT_BLOCKS` (fallback stages `AFTER_PARTICLES`/`AFTER_LEVEL`)
- Gui layer: registered via `RegisterGuiLayersEvent` above `VanillaGuiLayers.HOTBAR`
- GuiGraphics: screen rendering through `GuiGraphics` (PoseStack + AbstractGui merged)
- BufferBuilder: fluent chain pattern (`.vertex(x, y, z).color(r, g, b, a).endVertex()` etc.)
- Render time: `DeltaTracker.gameTimeDelta` for tick-independent animation
- FOV: now `double` (was `float`); `GameRenderer.getFov` returns `double`

### Legacy Migration
- **ChunkDataEvent.Load**: reads `ForgeCaps` from old chunk NBT and migrates `locks:lockable_storage` via `DataFixer.References.ITEM_STACK`
- **LegacyStacks**: fixture-based test data (SNBT → ItemStack with legacy NBT → migrated DataComponents)
- **LegacyChunkMigration**: one-time per-chunk migration on load, never written back
- **LocksItemData.migrateLegacy**: called from item inventory tick, converts legacy component tags once

### Compat
- **Curios 9.x**: `Optional` wrapper for slot provider; `IItemHandler` for key ring via capability
- **Carry On 2.2.6**: 3 mixins + plugin, compiled only when `libs/carryon-neoforge-*.jar` is present; targets confirmed against 2.2.6; runtime QA pending (NeoForge 1.21.1) — `CarryOnData` is a Player attachment, block entity persistent data travels inside `"tile"` tag
- **Respawning Structures**: reflection-only, gated on `ModList.isLoaded`; member names unconfirmed against 4.4

---

## Forge 1.16.5 → 1.20.1

[Original 1.16.5→1.20.1 porting notes follow below, unchanged for reference]

# Locks Mod Porting Notes: 1.16.5 → 1.20.1

## Build System
- ForgeGradle 4.1 → 6.0, Gradle 8.1.1
- Java 8 → Java 17
- Forge 1.16.5-36.1.4 → 1.20.1-47.2.0
- Mixin setup via `mixingradle 0.7-SNAPSHOT` + `annotationProcessor` (same plugins, updated versions)
- pack_format 6 → 15
- Must set `JAVA_HOME` to JDK 17 if other JDKs are on PATH

## Class Renames (Major)
| 1.16.5 | 1.20.1 |
|--------|--------|
| World | Level |
| ServerWorld | ServerLevel |
| TileEntity | BlockEntity |
| ChestTileEntity | ChestBlockEntity |
| LockableTileEntity | BaseContainerBlockEntity |
| HopperTileEntity | HopperBlockEntity |
| AbstractFurnaceTileEntity | AbstractFurnaceBlockEntity |
| PlayerEntity | Player |
| ServerPlayerEntity | ServerPlayer |
| Container | AbstractContainerMenu |
| ContainerType | MenuType |
| ItemGroup | CreativeModeTab (event-based) |
| Chunk | LevelChunk |
| ChunkPrimer | ProtoChunk |
| ChunkManager | ChunkMap |
| Template | StructureTemplate |
| PistonBlockStructureHelper | PistonStructureResolver |
| CompoundNBT | CompoundTag |
| PacketBuffer | FriendlyByteBuf |
| MatrixStack | PoseStack |
| ClippingHelper | Frustum |
| ScreenManager | MenuScreens |

## Capability System
- `@CapabilityInject` removed → use `CapabilityManager.get(new CapabilityToken<>(){})`
- `Capability.IStorage` removed → serialization handled directly by `ICapabilitySerializable`
- `CapabilityManager.INSTANCE.register()` removed → use `RegisterCapabilitiesEvent`
- `CapabilityItemHandler.ITEM_HANDLER_CAPABILITY` → `ForgeCapabilities.ITEM_HANDLER`
- `CapabilityStorage.java` and `EmptyCapabilityStorage.java` deleted

## Creative Tabs
- `ItemGroup` anonymous class removed
- New `LocksCreativeTabs.java` using `DeferredRegister<CreativeModeTab>` with builder pattern
- Items added via `displayItems()` callback, not `Item.Properties.tab()`

## Damage Types
- `DamageSource` constructors removed → data-driven via `data/locks/damage_type/shock.json`
- `bypassArmor()` → add to `data/minecraft/tags/damage_type/bypasses_armor.json`
- Runtime: `LocksDamageSources.shock(level)` creates source from registry

## Loot Table Injection
- Original: Mixin on `LootTableManager` + manual GSON deserialization + pool merging
- New: `LootTableLoadEvent` handler parses inject JSON pools via `Deserializers.createLootTableSerializer()` GSON
- Pools added via `e.getTable().addPool(pool)` from Forge's mutable LootTable
- Deleted mixins: `LootTableManagerMixin`, `LootTableAccessor`, `LootPoolAccessor`, `ForgeHooksAccessor`
- Deleted utilities: `LocksUtil.resourceManager`, `LocksUtil.lootTableFrom()`, `LocksUtil.mergeEntries()`

## World Generation
- `BiomeLoadingEvent` removed → JSON biome modifier at `data/locks/forge/biome_modifier/`
- `LocksConfiguredFeatures.java` and `LocksConfiguredPlacements.java` deleted → JSON data files
- `Placement<NoPlacementConfig>` → `PlacementModifier` with Codec
- `Feature.place(ISeedReader, ChunkGenerator, Random, BlockPos, Config)` → `Feature.place(FeaturePlaceContext<Config>)`
- Feature/placement registered via JSON `configured_feature` and `placed_feature`
- `java.util.Random` → `net.minecraft.util.RandomSource` in config/utility methods

## Rendering (Client)
- `GuiGraphics` replaces direct `PoseStack`/`AbstractGui` rendering in screens
- `render(PoseStack, ...)` → `render(GuiGraphics, ...)`
- Mojang math library → JOML (`Matrix4f`, `Vector3f`, `Vector4f`)
- `IRenderTypeBuffer` → `MultiBufferSource`
- `ActiveRenderInfo` → `Camera`
- `DefaultVertexFormats` → `DefaultVertexFormat`
- `LineState` → `RenderStateShard.LineStateShard`
- `RenderType.create()` 5-param (package-private) → use 7-param overload (AT'd by Forge)
- `Options.renderDistance` field → `Options.renderDistance().get()` (`OptionInstance<Integer>`)
- `AbstractContainerScreen.tick()` now final → override `containerTick()` instead

## Menu/Container System
- `LocksContainerTypes` → `LocksMenuTypes`
- `IForgeMenuType.regular()` → `IForgeMenuType.create()`
- `AbstractContainerMenu.quickMoveStack()` now abstract, must be overridden
- `SpecialRecipeSerializer` → `SimpleCraftingRecipeSerializer`
- `Item.is(TagKey)` removed → use `ItemStack.is(TagKey)` instead

## Config Events
- `ModConfig.ModConfigEvent` (inner class) → `net.minecraftforge.fml.event.config.ModConfigEvent` (top-level)

## Networking
- `net.minecraftforge.fml.network.*` → `net.minecraftforge.network.*`
- `PacketBuffer` → `FriendlyByteBuf`
- `ServerChunkCache.chunkMap.getPlayers()` now returns `List<ServerPlayer>` (was `Stream`)
- SimpleChannel API unchanged

## Entity Level Access
- `entity.level` (field) → `entity.level()` (method) everywhere

## Mixin Targets
- 4 loot-related mixins deleted (replaced by event)
- 14 mixins renamed to match 1.20.1 class names
- Method descriptors simplified to bare names for better SRG mapping compatibility
- `StructureTemplate.fillFromWorld` 3rd param changed from `BlockPos` to `Vec3i`
- `StructureTemplate.load` gained `HolderGetter<Block>` parameter
- `LevelChunk` constructor gained `PostLoadProcessor` parameter
- `ChunkMap.playerLoadedChunk` signature changed (MutableObject wrapper)
- `PistonStructureResolver` moved to `net.minecraft.world.level.block.piston` package

## Access Transformers
- AT entries MUST use SRG (intermediary) names (e.g., `m_113006_`, `f_109442_`), NOT official mapped names
- Removed `LootTableManager.GSON` and `WorldDecoratingHelper.level` entries
- Added `PistonStructureResolver` (f_60409_, f_60412_), `Explosion` (f_46012_), `Frustum` (m_113006_), `LevelRenderer` (f_109442_), `GameRenderer` (m_109141_) entries
- `RenderType.create` 7-param version is already AT'd by Forge's parent AT
