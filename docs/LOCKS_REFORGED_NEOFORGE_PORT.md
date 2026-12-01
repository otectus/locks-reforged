# Locks Reforged: Minecraft 1.21.1 NeoForge Port Specification

> Historical reference. This document records the original proposal/release and retains its historical Forge APIs, versions and unchecked acceptance plan. The current NeoForge 1.21.1 release is **1.7.5**, aligned to Forge 1.20.1 commit `51b7a7d`. The original proposed 1.8.0 label is superseded. Use [../PORTING_NOTES.md](../PORTING_NOTES.md) and [../KNOWN_ISSUES.md](../KNOWN_ISSUES.md) for current implementation and validation status.

## 1. Document Purpose

This document specifies the complete port of **Locks Reforged** from:

- Minecraft **1.20.1**
- **Forge 47.x**
- Java **17**
- Current source baseline: **Locks Reforged 1.7.4**

to:

- Minecraft **1.21.1**
- **NeoForge 21.1.x**
- Java **21**
- Suggested initial NeoForge baseline: **21.1.248**
- Suggested release version: **Locks Reforged 1.8.0**, unless project versioning policy dictates otherwise

This must be a **feature-complete and save-conscious platform port**, not merely a compile port.

The 1.21.1 build must preserve the behavior of 1.7.4, including all bug fixes and hardening added throughout the 1.6.x and 1.7.x lines.

The coding agent should treat the current `main` branch as the behavioral source of truth.

---

# 2. Primary Objectives

The finished NeoForge build must:

1. Compile and run natively on Minecraft 1.21.1 NeoForge.
2. Remove all dependencies on Forge 1.20.1 APIs.
3. Preserve all existing item, block, sound, recipe, tag, damage type, menu, config, and other public resource IDs wherever technically possible.
4. Preserve existing lock/key relationships.
5. Preserve existing lock state.
6. Preserve existing lock IDs.
7. Preserve lock enchantments.
8. Preserve Awareness ownership.
9. Preserve lock-picking behavior.
10. Preserve stackable lock-pick durability behavior from 1.7.4.
11. Preserve chunk-border lockables.
12. Preserve the async-chunk/C2ME safety guarantees implemented in 1.6.x.
13. Port or replace every mixin deliberately rather than simply deleting failed injections.
14. Preserve optional integrations where 1.21.1 equivalents exist:
    - Curios
    - Carry On
    - Respawning Structures
15. Keep all compatibility dependencies optional.
16. Maintain dedicated-server safety.
17. Provide explicit legacy-data migration for 1.20.1 worlds where NeoForge/Minecraft's normal data fixing is insufficient.
18. Pass automated tests, datagen, development client boot, dedicated server boot, and the complete manual regression matrix defined later in this specification.

---

# 3. Non-Goals

This port should **not** use the platform transition as an excuse to:

- redesign the lock-picking minigame;
- rebalance lock tiers;
- alter default config values;
- rename public registry IDs;
- remove custom lock definitions;
- remove datapack stat overrides;
- remove native steel;
- remove itemless picking;
- simplify lock storage at the expense of multi-block locks;
- make previously optional dependencies mandatory;
- replace the universal spatial lock model with block-entity-only locks;
- weaken server authority;
- send lock combinations to clients;
- drop C2ME/async-chunk protections;
- intentionally invalidate existing 1.20.1 worlds;
- remove Carry On behavior merely because its implementation needs to change.

Refactoring is encouraged when it reduces technical debt, but observable gameplay must remain compatible unless this specification explicitly authorizes a change.

---

# 4. Existing 1.7.4 Architecture That Must Be Preserved

The current mod is substantially more complex than its item count suggests. The porting agent must understand the architecture before replacing APIs.

## 4.1 Spatial Lockables

A placed lock is **not** simply data attached to a chest or door.

A `Lockable` contains, among other state:

- a `Cuboid6i` spatial bounding box;
- a `Lock`;
- an orientation/`Transform`;
- the lock's `ItemStack`;
- a globally assigned runtime/persistent lockable ID.

This permits a single lock to cover:

- one chest;
- double chests;
- both halves of doors;
- multi-block areas;
- modded blocks;
- arbitrary user-selected regions when easy-lock mode is disabled.

**This architecture must survive the port.**

Do not convert Locks Reforged to a block-entity-only storage model.

---

## 4.2 Two-Level Runtime Storage

The current implementation maintains:

### Per-chunk storage

`LockableStorage`

Stores every lockable intersecting a loaded chunk.

A lock spanning multiple chunks is present in each intersected chunk's persistent storage.

### Per-level loaded index

`LockableHandler`

Maintains canonical instances of all currently loaded lockables.

Important properties:

- indexed by lockable ID;
- canonicalizes duplicate copies loaded from neighboring chunks;
- only removes a lockable from the loaded index after none of its occupied chunks remain loaded;
- distributes network updates;
- advances a globally persistent ID high-water mark;
- provides synchronized snapshots for off-thread consumers.

These are not redundant systems. They solve different problems.

The NeoForge port must preserve this two-level conceptual design even if the underlying storage APIs are replaced.

---

## 4.3 Persisted Lockable ID Counter

`LocksSavedData` persists the global lockable ID high-water mark.

This exists because a level capability itself did not persist the counter safely.

It prevents:

- ID reuse after restart;
- old locks becoming associated with new lock objects;
- lock resurrection;
- disappearing locks;
- key relationships being corrupted.

**Do not replace this with a counter that resets at world load.**

---

# 5. Toolchain and Build Migration

## 5.1 Java

Change:

```properties
Java 17
```

to:

```properties
Java 21
```

Minecraft 1.21.1 NeoForge requires Java 21.

Update:

- Gradle toolchain;
- CI environment;
- IDE configuration;
- GitHub Actions, if present;
- test JVM;
- datagen JVM;
- client/server development runs.

Example requirement:

```gradle
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}
```

---

## 5.2 Replace ForgeGradle Workspace

The existing build is ForgeGradle-oriented and targets:

```properties
minecraft_version=1.20.1
forge_version=47.2.0
```

Create the 1.21.1 workspace from a current **NeoForge ModDevGradle MDK** rather than attempting to keep ForgeGradle alive through compatibility hacks.

Recommended target:

```properties
minecraft_version=1.21.1
neo_version=21.1.248
```

or a later 21.1.x release after validating the compatibility matrix.

NeoForge 21.1.248 is an available 1.21.1 artifact.

---

## 5.3 Preserve Project Identity

Keep:

```text
mod id: locks
group/package root: melonslise.locks
display name: Locks Reforged / Locks as appropriate to existing metadata
```

Do not rename registry namespace `locks`.

Changing the namespace would invalidate essentially every existing:

- item;
- block;
- enchantment;
- recipe;
- tag;
- damage type;
- saved lock stack;
- resource pack;
- datapack;
- key relationship.

---

## 5.4 Metadata

Replace the Forge-era metadata with the appropriate 1.21.1 NeoForge metadata format.

Required dependency declarations:

- Minecraft `[1.21.1,1.21.2)`
- NeoForge compatible 21.1.x range
- Curios optional
- Carry On optional

Continue marking compatibility mods optional.

Do not declare Curios or Carry On as hard requirements.

---

## 5.5 Main Mod Constructor

Current:

```java
public Locks()
{
    ModLoadingContext.get()...
    ...
}
```

Refactor toward injected NeoForge services:

```java
@Mod(Locks.ID)
public final class Locks {
    public Locks(IEventBus modBus, ModContainer modContainer) {
        ...
    }
}
```

Register all `DeferredRegister`s directly against `modBus`.

Register config specs through the supplied `ModContainer`.

Avoid old global calls equivalent to:

```java
FMLJavaModLoadingContext.get().getModEventBus()
```

throughout every registry class.

---

# 6. Forge Namespace Migration

Perform a repository-wide audit for:

```text
net.minecraftforge.*
```

No runtime Forge imports should remain in the NeoForge source set.

Typical replacements include:

```text
net.minecraftforge.event...
→ net.neoforged.neoforge.event...

net.minecraftforge.registries...
→ net.neoforged.neoforge.registries...

net.minecraftforge.fml...
→ net.neoforged.fml...

net.minecraftforge.network...
→ NeoForge payload/network APIs

net.minecraftforge.items...
→ net.neoforged.neoforge.items...
```

Do **not** blindly mass-replace package names where APIs have structurally changed.

The following areas require redesign, not import replacement:

- capabilities;
- networking;
- item NBT;
- enchantments;
- recipe conditions;
- menu opening;
- loot-table injection.

---

# 7. `ResourceLocation` Migration

Minecraft 1.21 makes direct `ResourceLocation` constructors private.

Replace:

```java
new ResourceLocation(Locks.ID, "name")
```

with:

```java
ResourceLocation.fromNamespaceAndPath(Locks.ID, "name")
```

Replace one-string creation with:

```java
ResourceLocation.parse(value)
```

as appropriate.

This is an explicit 1.21 vanilla migration.

Audit the complete codebase, including:

- item IDs;
- texture IDs;
- network IDs;
- capability/attachment IDs;
- tag IDs;
- damage type IDs;
- registry keys;
- optional-compat IDs.

---

# 8. Registration Architecture

Refactor every existing Forge `DeferredRegister` holder.

Affected classes include at minimum:

- `LocksBlocks`
- `LocksItems`
- `LocksEnchantments`
- `LocksSoundEvents`
- `LocksPlacements`
- `LocksFeatures`
- `LocksMenuTypes`
- `LocksRecipeSerializers`
- `LocksCreativeTabs`

Use NeoForge:

```java
DeferredRegister
DeferredHolder
DeferredItem
DeferredBlock
```

where applicable.

Do not retain `RegistryObject`.

---

# 9. Capabilities → Attachments / Services / NeoForge Capabilities

This is one of the most important parts of the port.

The existing mod defines:

```text
LOCKABLE_HANDLER
LOCKABLE_STORAGE
SELECTION
```

through legacy Forge capabilities.

Those should **not** be mechanically reproduced.

NeoForge 1.21.1 Data Attachments are designed for block entities, chunks, and entities; NeoForge explicitly recommends `SavedData` for additional level data, and item-stack attachments have been superseded by vanilla data components.

---

# 10. Per-Chunk Lockable Storage

## 10.1 Replace Chunk Capability

Replace:

```text
LocksCapabilities.LOCKABLE_STORAGE
AttachCapabilitiesEvent<LevelChunk>
SerializableCapabilityProvider
LazyOptional
```

with a NeoForge chunk attachment.

Suggested registration:

```java
AttachmentType<ChunkLockData>
```

under:

```text
locks:lockable_storage
```

if possible.

### Important

`ChunkLockData` should preferably be a storage object independent from the chunk itself.

Do not require the attachment serializer's default factory to know the `LevelChunk`.

Use helper methods such as:

```java
LocksData.getChunkStorage(LevelChunk chunk)
LocksData.addLockable(LevelChunk chunk, Lockable lockable)
LocksData.removeLockable(LevelChunk chunk, int id)
```

where mutation helpers explicitly call:

```java
chunk.setUnsaved(true);
```

NeoForge does this automatically when `setData` replaces an attachment, but mutable objects retrieved from `getData` still require explicitly marking the chunk dirty.

---

## 10.2 Thread-Safety Requirement

The existing 1.7.4 storage deliberately synchronizes its fastutil map because:

- chunk data can deserialize on worker threads;
- async chunk mods can build chunks off-thread;
- neighboring worldgen can add border-spanning locks concurrently;
- main-thread gameplay reads the same storage.

Preserve this.

Every operation that structurally accesses the per-chunk lock map must either:

- synchronize on the storage mutex; or
- operate on an immutable snapshot.

Do not revert to:

```java
new ArrayList<>(map.values())
```

from an unsynchronized worker thread.

---

# 11. Per-Level `LockableHandler`

NeoForge 1.21.1 attachments do **not** provide the right direct level-attachment solution for this use case. The documentation specifically points level-wide persistent data toward `SavedData`.

Do not attempt to attach `LockableHandler` to the level using an API introduced only in later NeoForge versions.

Implement a dedicated runtime level service.

Suggested architecture:

```text
LocksLevelServices
 └── Map<Level, LockableHandler>
```

Prefer identity-safe or lifecycle-safe storage.

Possible implementations:

- `WeakHashMap<Level, LockableHandler>` with synchronized lifecycle;
- explicit `ServerLevel` service creation/removal through level events;
- client-level equivalent held by the client subsystem.

Required lifecycle:

### On server level load

1. create handler;
2. associate handler with level;
3. initialize persistent ID counter;
4. allow chunk storage registration.

### On level unload

1. disconnect observers;
2. clear loaded lockable index;
3. remove service;
4. clear references to level/chunks.

### Client

Create and destroy the client-side loaded index whenever a client level is created/unloaded.

Expose one API:

```java
LocksData.getHandler(Level level)
```

or:

```java
LocksLevelServices.get(Level level)
```

Use this everywhere instead of direct capabilities.

---

# 12. Preserve `LocksSavedData`

Keep `LocksSavedData`, updated to the 1.21.1 `SavedData` API.

Responsibilities remain:

- persist `lastId`;
- initialize the runtime `AtomicInteger`;
- ensure monotonic IDs;
- never reuse an ID across server restarts.

Add tests for:

```text
saved lastId = 100
newly loaded handler
nextId() == 101
```

and:

```text
loaded lock has ID 130
persisted high-water = 100
register loaded lock
nextId() >= 131
```

---

# 13. Player Selection State

Current `ISelection` is transient player capability state used during free-form lock placement.

Replace it with a **non-persistent entity/player attachment**:

```text
locks:selection
```

Value:

```java
@Nullable BlockPos
```

or an immutable wrapper.

Do not serialize it.

Selection should disappear naturally when:

- player disconnects;
- entity instance is discarded;
- server restarts.

Existing player-tick clearing logic must remain:

> if the player no longer holds a lock item, clear the outstanding first corner.

---

# 14. Remove Legacy Capability Infrastructure

After the migration, delete obsolete classes if no other functionality uses them:

```text
CapabilityProvider
SerializableCapabilityProvider
LocksCapabilities
ILockableHandler  // optional: retain interface if useful
ILockableStorage  // optional: retain abstraction if useful
```

Interfaces may remain if they improve architecture, but they must no longer model Forge capability lifecycle.

Remove:

```text
CapabilityManager
CapabilityToken
LazyOptional
ICapabilityProvider
ICapabilitySerializable
AttachCapabilitiesEvent
RegisterCapabilitiesEvent
```

for Locks' own chunk/player/level state.

---

# 15. Item NBT → Data Components

This is another major rewrite.

Minecraft changed `ItemStack` state from unstructured custom NBT toward structured data components beginning with 1.20.5. NeoForge's component API provides registered persistent and network-synchronized component types.

The current Locks code still directly uses:

```java
stack.getTag()
stack.getOrCreateTag()
stack.hasTag()
CompoundTag
```

for important gameplay data.

Port those fields to custom data components.

---

# 16. Required Locks Data Components

Create:

```text
common/init/LocksDataComponents.java
```

Recommended component set:

## 16.1 Lock/Key ID

```text
locks:lock_id
```

Type:

```java
Integer
```

Replaces:

```text
"Id"
```

Used by:

- locks;
- keys;
- lock pairing;
- key rings.

---

## 16.2 Open State

```text
locks:open
```

Type:

```java
Boolean
```

Replaces:

```text
"Open"
```

---

## 16.3 Lock Length

```text
locks:lock_length
```

Type:

```java
Integer
```

or bounded byte representation.

Replaces:

```text
"Length"
```

Persist the baked length after first initialization exactly as 1.7.4 does.

---

## 16.4 Awareness Owner

```text
locks:owner
```

Type:

```java
UUID
```

Replaces:

```text
"Owner"
```

---

## 16.5 Legacy Pick Strength

The current code only reads `"Strength"` as a backward-compatibility field.

Do **not** necessarily make this a normal newly-written component.

Recommended:

```text
locks:legacy_pick_strength
```

only if an explicit component is necessary for migration.

Otherwise:

1. migration helper reads old custom data;
2. returns the legacy strength where present;
3. optionally converts it to a typed component.

Do not begin writing custom strength data to every new pick again.

The registry definition remains authoritative for fresh picks.

---

## 16.6 Key Ring Contents

Replace the `"Items"` list stored in raw key-ring NBT.

Create:

```text
locks:key_ring_contents
```

with an immutable value object such as:

```java
record KeyRingContents(List<ItemStack> slots)
```

or a similarly safe slot-aware structure.

Requirements:

- exactly preserve slot positions;
- support 9-column rows;
- serialize through a `Codec`;
- network through a `StreamCodec`;
- use defensive copies;
- never mutate the stored component value in-place;
- write a new component value after every inventory change.

NeoForge explicitly requires component values to behave immutably for reliable hash/equality/component-map semantics.

---

# 17. Centralize Item-State Access

Do not scatter component reads throughout the port.

Create helper APIs such as:

```java
LocksItemData.getLockId(stack)
LocksItemData.getOrCreateLockId(stack, random)
LocksItemData.hasLockId(stack)

LocksItemData.isOpen(stack)
LocksItemData.setOpen(stack, boolean)

LocksItemData.getLength(stack)
LocksItemData.getOrInitializeLength(stack, itemDefinition)

LocksItemData.getOwner(stack)
LocksItemData.setOwner(stack, UUID)

LocksItemData.getKeyRingContents(stack)
LocksItemData.setKeyRingContents(stack, contents)
```

All legacy migration should flow through these accessors.

This creates one migration boundary rather than dozens.

---

# 18. Legacy Item Migration

Existing 1.20.1 stacks are critical.

Locks and their keys must not stop matching simply because the world is opened in 1.21.1.

Implement migration support for old fields:

```text
Id
Open
Length
Owner
Strength
Items
```

Minecraft's own item conversion may move old arbitrary NBT into `minecraft:custom_data`, but the port must **not assume every legacy save path will be transformed exactly as expected**.

Write explicit migration helpers capable of reading the legacy representation found in actual 1.7.4 save fixtures.

Migration rules:

1. typed Locks component takes precedence;
2. otherwise inspect legacy custom data;
3. read old value;
4. on an authoritative server mutation/touch, convert to typed component;
5. preserve the original value exactly;
6. optionally remove only Locks-owned keys from legacy custom data after successful conversion;
7. never generate a replacement ID when a valid old ID exists.

---

# 19. Legacy Key Ring Migration

Old key rings contain:

```nbt
Items: [
    {
        Slot: ...,
        ...
    }
]
```

Each nested key stack can itself contain:

```nbt
tag: {
    Id: ...
}
```

Write an explicit migration test using a real 1.7.4 key ring fixture containing at least:

- three keys;
- non-contiguous slots;
- keys with different IDs;
- one renamed key;
- one enchanted key if supported;
- one empty slot between populated slots.

After migration:

- every key is in the original slot;
- every ID is unchanged;
- names/components are unchanged;
- opening locks produces identical authorization results.

---

# 20. Key Ring NeoForge Item Capability

Although key-ring persistence should move to a data component, continue exposing its inventory through the NeoForge item capability system.

NeoForge 1.21.1 provides:

```java
Capabilities.ItemHandler.ITEM
```

and item providers can be registered through:

```java
RegisterCapabilitiesEvent#registerItem
```

with the queried `ItemStack` passed to the provider.

Register:

```java
event.registerItem(
    Capabilities.ItemHandler.ITEM,
    (stack, context) -> new KeyRingInventory(stack),
    LocksItems.KEY_RING.get()
);
```

Adapt exact types to NeoForge 1.21.1.

`KeyRingInventory` should become a facade over `locks:key_ring_contents`.

No legacy `initCapabilities` override should remain.

---

# 21. Block Inventory Capability Protection

Three current mixins specifically target Forge `getCapability(...)` methods on:

- `ChestBlockEntity`
- `BaseContainerBlockEntity`
- `AbstractFurnaceBlockEntity`

Those injection points will no longer exist in the same form.

The intended behavior remains mandatory:

> automation must not extract from or interact with a locked inventory through the item-handler capability.

NeoForge's block capability system resolves providers externally and queries through:

```java
level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side)
```

Providers are registered via `RegisterCapabilitiesEvent`, and provider registration ordering can be controlled by event priority.

### Required implementation process

1. Audit NeoForge's vanilla item-handler capability registrations for:
   - chests;
   - barrels;
   - furnaces;
   - other `BaseContainerBlockEntity` implementations.

2. Prefer an API-level provider solution where Locks can return:

```java
null
```

while the block is locked, and the original handler when unlocked.

3. Register Locks' provider at appropriate priority if it must precede NeoForge's standard provider.

4. When lock state changes for a block whose capability answer changes, call:

```java
level.invalidateCapabilities(pos);
```

for every affected block position.

NeoForge requires invalidating block capability caches when a previously supplied capability becomes invalid or changes.

5. If API composition cannot safely delegate to NeoForge's native provider, implement the smallest possible tested mixin at the central NeoForge capability query point rather than attempting to resurrect the deleted block-entity `getCapability` hooks.

### Acceptance

Hoppers and modded transfer systems using NeoForge capabilities must see:

```text
unlocked container → normal inventory handler
locked container → no automation handler
```

---

# 22. Stackable Durable Lock Picks

**This behavior is non-negotiable.**

Locks Reforged 1.7.4 intentionally supports:

- durability on lock picks;
- pristine lock picks stacking to 64;
- exactly one pick becoming worn;
- worn picks separating from pristine picks.

NeoForge 1.21.1 still exposes item-stack-sensitive hooks including:

```java
getMaxStackSize(ItemStack)
isBookEnchantable(ItemStack, ItemStack)
```

through its item extension API.

Therefore preserve the 1.7.4 design rather than replacing it with custom fake durability unless a proven NeoForge regression prevents the existing mechanism.

---

## 22.1 `LockPickItem#getMaxStackSize`

Port:

```java
@Override
public int getMaxStackSize(ItemStack stack) {
    return 64;
}
```

Verify it overrides the default stack-size restriction imposed by damageable-item properties.

---

## 22.2 Single-Pick Wear Split

Preserve `damagePick(...)` semantics exactly.

For a stack of 64 pristine picks:

```text
wrong pin causing durability:
64 pristine
→ 1 worn active pick in hand
+ 63 pristine picks returned to inventory
```

If the worn pick immediately breaks:

```text
64 pristine
→ 63 pristine
```

not:

```text
→ 0
```

and not:

```text
→ 64 equally damaged picks
```

---

## 22.3 Inventory Full Behavior

When splitting one worn pick from a pristine stack and the inventory is full:

- the pristine remainder must be dropped safely;
- no items may disappear;
- no duplication may occur.

---

## 22.4 Enchantments

Wear must continue respecting:

- Unbreaking;
- Mending;
- creative mode;
- Finesse;
- Last Catch;
- Sturdy;
- near-miss wear multiplier.

Do not attempt to predict whether vanilla durability will apply.

As in 1.7.4, use the actual post-damage stack state.

---

## 22.5 Anvil Exploit Protection

Preserve:

> one enchanted book cannot enchant an entire stack of 64 lock picks for the cost of one item.

NeoForge 1.21.1 retains the item-level `isBookEnchantable` hook, and also exposes `AnvilUpdateEvent` if an event-level fallback is needed.

Required:

```text
left input count > 1 lock picks + enchanted book
→ no output
```

Single-pick enchant/repair/rename remains functional.

---

# 23. Enchantments Require a Full 1.21 Rewrite

Current code registers twelve Java `Enchantment` subclasses and custom `EnchantmentCategory`s.

Minecraft 1.21 made enchantments data-driven.

Do **not** try to force the old Java registration system into 1.21.1.

---

# 24. New `LocksEnchantments`

Replace the current registry class with a constants/helper class containing:

```java
ResourceKey<Enchantment>
```

for:

```text
locks:shocking
locks:sturdy
locks:complexity
locks:silent
locks:auto_pick
locks:reinforced
locks:awareness

locks:finesse
locks:attunement
locks:grounded
locks:quiet_hand
locks:last_catch
```

Do not change these IDs.

---

# 25. Delete Old Enchantment Classes

The following type of classes should disappear:

```text
ShockingEnchantment
SturdyEnchantment
ComplexityEnchantment
SilentEnchantment
AutoPickEnchantment
ReinforcedEnchantment
AwarenessEnchantment
FinesseEnchantment
AttunementEnchantment
GroundedEnchantment
QuietHandEnchantment
LastCatchEnchantment
```

unless a class is retained only as a non-registry gameplay helper.

No registered Java `Enchantment` subclass should remain merely to mimic 1.20.1.

---

# 26. Add Enchantment JSONs

Create:

```text
data/locks/enchantment/shocking.json
data/locks/enchantment/sturdy.json
data/locks/enchantment/complexity.json
data/locks/enchantment/silent.json
data/locks/enchantment/auto_pick.json
data/locks/enchantment/reinforced.json
data/locks/enchantment/awareness.json

data/locks/enchantment/finesse.json
data/locks/enchantment/attunement.json
data/locks/enchantment/grounded.json
data/locks/enchantment/quiet_hand.json
data/locks/enchantment/last_catch.json
```

Mirror the existing:

- rarity/weight intent;
- max level;
- minimum cost;
- maximum cost;
- anvil cost;
- supported item category;
- primary item category;
- exclusivity.

Gameplay effects can remain manually handled by existing Locks code.

The JSON enchantments do not have to duplicate those effects through vanilla enchantment effect components.

---

# 27. Enchantable Item Tags

Create appropriate item tags, for example:

```text
locks:enchantable/locks
locks:enchantable/lock_picks
```

whose members delegate to:

```text
#locks:locks
#locks:lock_picks
```

Use them as the `supported_items` / `primary_items` definitions.

This preserves datapack-extensible custom lock/pick compatibility.

A third-party item deliberately added to:

```text
#locks:locks
```

or:

```text
#locks:lock_picks
```

should not be arbitrarily excluded from Locks enchantments.

---

# 28. Enchantment Level Helper

Centralize queries.

Example conceptual API:

```java
LocksEnchantments.getLevel(
    RegistryAccess access,
    ResourceKey<Enchantment> enchantment,
    ItemStack stack
)
```

Internally:

1. resolve `Registries.ENCHANTMENT`;
2. resolve the holder;
3. query the stack's enchantment level.

Replace every call similar to:

```java
EnchantmentHelper.getItemEnchantmentLevel(
    LocksEnchantments.SHOCKING.get(),
    stack
)
```

---

# 29. Disabled Enchantment Policy

Existing server config can disable individual Locks enchantments.

At minimum:

```java
LocksEnchantmentPolicy.getEffectiveLevel(...)
```

must return `0` when the corresponding feature is disabled.

The port should additionally use available 1.21.1 enchanting/trade hooks to prevent disabled enchantments from being newly offered wherever reasonably possible.

Do not allow an old enchanted lock to regain an effect merely because its stored enchantment remains on the stack when the config says it is disabled.

---

# 30. Incompatibilities

Preserve at least:

```text
Silent ↔ Shocking
Auto-Pick ↔ Complexity
Finesse ↔ Last Catch
```

using data-driven exclusive sets or equivalent 1.21.1 enchantment metadata.

Add automated tests or datagen validation to ensure these relationships remain represented.

---

# 31. Existing Enchanted Item Migration

Because the registry IDs remain identical, old item enchantment entries should resolve to the new data-driven enchantments after vanilla's stack conversion.

Explicitly test an imported 1.20.1 lock containing:

```text
Shocking V
Complexity II
Awareness I
```

and verify:

- enchantments survive;
- levels survive;
- owner survives;
- effects remain functional.

---

# 32. Networking Rewrite

Delete `SimpleChannel` usage.

Current:

```text
LocksNetwork.MAIN
NetworkRegistry.newSimpleChannel
registerMessage(...)
```

must become the NeoForge payload API.

NeoForge registers custom payloads with `RegisterPayloadHandlersEvent`, `PayloadRegistrar`, `CustomPacketPayload`, and `StreamCodec`.

---

# 33. Required Payloads

Port all six existing message types:

### Clientbound

```text
AddLockablePayload
AddLockableToChunkPayload
RemoveLockablePayload
UpdateLockablePayload
TryPinResultPayload
```

### Serverbound

```text
TryPinPayload
```

Prefer records:

```java
public record RemoveLockablePayload(int id)
    implements CustomPacketPayload
```

Each payload must expose:

```java
TYPE
STREAM_CODEC
type()
```

---

# 34. Network Protocol Version

Current Forge protocol is:

```text
3
```

Use:

```text
4
```

for the 1.21.1 payload implementation.

Although 1.20.1 and 1.21.1 cannot sensibly interoperate anyway, the explicit bump documents that the wire implementation changed.

Require exact client/server compatibility for this release line.

---

# 35. Packet Distribution

NeoForge provides direct helpers such as:

```java
PacketDistributor.sendToPlayer(...)
PacketDistributor.sendToPlayersTrackingChunk(...)
PacketDistributor.sendToAllPlayers(...)
```

and the client distributor for sending serverbound payloads.

Replace the custom Forge `LocksPacketDistributors.TRACKING_AREA`.

For a multi-chunk lockable:

1. enumerate all currently loaded occupied chunks;
2. obtain all tracking players;
3. de-duplicate players;
4. send exactly once per player where practical.

Do not spam one identical update for every chunk intersected by a large lock.

---

# 36. Do Not Send Lock Combinations

Current `Lock.toBuf` intentionally sends only:

- lock ID;
- combination length;
- lock state.

It **does not send the actual pin order**.

Preserve this security boundary.

The server remains the only authoritative holder of:

```text
combo[]
```

Client data may contain enough information to render:

- number of pins;
- locked/open;
- model;
- lock tier.

It must not contain the correct sequence.

---

# 37. `TryPinPayload` Validation

Every incoming pin attempt must validate:

1. sender exists;
2. sender's current menu is a `LockPickingContainer`;
3. lock still exists;
4. lock is still locked;
5. session mode still matches;
6. player is not spectator;
7. player is within required reach;
8. recorded interaction hand is still valid;
9. item-backed mode still has a valid pick;
10. itemless mode still has an empty hand;
11. itemless config remains enabled;
12. pin value is inside valid bounds;
13. current index is valid.

Malformed packets must result in:

```text
ignore/reject safely
```

never:

```text
IndexOutOfBoundsException
ClassCastException
server crash
```

---

# 38. Menu Port

Current Forge code uses:

```text
NetworkHooks.openScreen
IForgeMenuType
IContainerFactory
FriendlyByteBuf
```

Port this to NeoForge 1.21.1 menu APIs.

NeoForge allows menus requiring extra client initialization data to be opened with `IPlayerExtension#openMenu`, supplying a writer for `RegistryFriendlyByteBuf`.

---

# 39. `LocksMenuTypes`

Port:

```text
LOCK_PICKING
KEY_RING
```

to NeoForge menu registration using the 1.21.1 container-factory extension.

Client constructors should accept:

```java
RegistryFriendlyByteBuf
```

rather than assuming an old Forge `FriendlyByteBuf` factory path.

---

# 40. Lock-Picking Menu Extra Data

Continue sending:

```text
InteractionHand
LockPickingMode
lossy Lockable network representation
```

The current design intentionally sends the complete lockable snapshot when opening the screen because the vanilla menu-open packet can race ahead of normal lock synchronization.

Preserve that behavior.

Client creation sequence:

```text
decode supplied lockable
↓
look for same ID in client loaded handler
↓
if found, use canonical client instance
otherwise use supplied snapshot
```

This prevents:

```text
"Lockable not found"
```

screen failures.

---

# 41. Bounded Lock-Picking Mode Decode

Current code deliberately avoids unchecked `readEnum`.

Continue bounded decoding.

Unknown value:

```text
→ ITEM_BACKED
```

because it is the more restrictive mode.

Never let an invalid byte index an enum array unchecked.

---

# 42. Key Ring Menu

Port:

```text
KeyRingContainer
KeyRingSlot
SlotItemHandler
quickMoveStack
```

to current NeoForge item-handler classes.

The server must determine which stack is being edited.

Support both:

```text
held key ring
Curios key ring
```

Do not trust the client to send an arbitrary inventory slot or arbitrary stack.

---

# 43. Interaction Event Migration

Port `LocksForgeEvents` to NeoForge event packages.

The behavioral order in `onRightClick` is important and must be retained.

When interacting with a locked block, precedence should remain:

1. physical lock pick;
2. Master Key;
3. matching held key;
4. matching held key ring;
5. Awareness ownership;
6. matching Curios key ring;
7. itemless lock picking if enabled and hand is empty;
8. unauthorized-access behavior.

Do not reorder these casually.

---

# 44. Main-Hand / Offhand Handling

The mod currently handles the main hand only for lock logic and suppresses the duplicate offhand block interaction where required.

Preserve the no-double-fire behavior.

Regression-test:

- shield in offhand;
- torch in offhand;
- food in offhand;
- empty offhand;
- lock key in main hand.

Exactly one lock action should occur.

---

# 45. Awareness Semantics

This is a critical 1.7.2 bug fix.

An Awareness lock:

> does not apply to its owner.

Required owner behavior:

### Ordinary click

- block receives interaction;
- lock remains locked;
- held item is not accidentally used/placed;
- chest may open;
- door may open;
- everyone else still sees the lock as locked.

### Sneak + empty-hand while locked

- explicitly unlock lock;
- do not open underlying block.

### Sneak + empty-hand while unlocked

- remove lock if removal is enabled.

Do not return to the earlier:

```text
unlock → re-lock → unlock → re-lock
```

failure where the owner could never access the block.

---

# 46. Mixed Ownership

If two overlapping locks exist and:

- one belongs to the player;
- one belongs to somebody else;

the player's Awareness lock must not bypass the stranger's lock.

The underlying block should remain inaccessible until all applicable locks permit access.

---

# 47. Itemless Lock Picking

Preserve server option:

```text
Allow Itemless Lock Picking
default: false
```

When enabled:

- empty **main hand** only;
- normal pin UI;
- no item consumption;
- no durability;
- no replacement-pick scan;
- no pick-side enchantment effects;
- Complexity ignored;
- Auto-Pick does not trigger;
- wrong pin resets solved progress;
- Shocking `PICK_BREAK` cannot occur;
- optional `WRONG_PIN` Shocking behavior may occur.

Matching authorization must always win before itemless picking.

---

# 48. Physical Lock Picking

Preserve:

- lock pin combination;
- pick strength gate;
- Complexity;
- Attunement;
- Sturdy;
- Finesse;
- Last Catch;
- Quiet Hand;
- Grounded;
- Shocking;
- Auto-Pick;
- near-miss wear;
- replacement-pick behavior;
- reach limit;
- spectator invalidation.

---

# 49. Session Invalidation

A picking menu must become invalid if the player:

- goes more than 8 blocks from the lock;
- changes dimension;
- becomes spectator;
- loses the lock;
- unlocks the lock through another path;
- no longer has the required physical pick;
- fills the itemless hand;
- has itemless picking disabled while using that mode.

A stale client must not continue sending valid pin attempts after these changes.

---

# 50. Key Pairing Recipe Port

Port:

```text
KeyRecipe
KeyPairing
```

to 1.21.1 recipe APIs.

Minecraft recipe inputs have changed across these versions, so update the custom recipe to the 1.21.1 `CraftingInput`/serializer conventions rather than forcing old `CraftingContainer` signatures where they no longer apply.

Preserve exact rules:

```text
exactly one source
+
exactly one key blank
+
nothing else
```

Valid source:

- unplaced lock;
- paired key.

Invalid source:

- Master Key;
- Key Ring;
- lock pick;
- unrelated item with a coincidentally named data field.

---

# 51. Key Pairing Security

A blank key **must not** pair by right-clicking an already placed lock.

This is intentional security behavior.

Interaction should display the existing instructional feedback and change nothing.

---

# 52. Creative-Menu Pairing

The 1.7.2 fix for an uninitialized lock ID must survive.

A lock moved:

```text
creative menu
→ mouse cursor
→ crafting grid
```

must pair on the first craft.

Do not require the stack to sit in a player inventory for one tick first.

ID creation must remain server-authoritative.

---

# 53. Source Preservation

Crafting:

```text
lock + key blank
```

must:

- consume one blank;
- return the exact source lock;
- preserve its ID;
- preserve enchantments;
- preserve custom name;
- preserve owner;
- preserve all data components.

Likewise:

```text
paired key + blank
```

returns the source key unchanged.

---

# 54. Data Pack Directory Migration

Minecraft 1.21 renamed many legacy datapack directories to singular registry names.

Perform the following project-wide resource migration.

## Rename

```text
data/*/recipes/
→ data/*/recipe/

data/*/loot_tables/
→ data/*/loot_table/

data/*/advancements/
→ data/*/advancement/

data/*/structures/
→ data/*/structure/

data/*/tags/items/
→ data/*/tags/item/

data/*/tags/blocks/
→ data/*/tags/block/

data/*/tags/entity_types/
→ data/*/tags/entity_type/

data/*/tags/fluids/
→ data/*/tags/fluid/
```

Only rename folders to which the rule applies.

Custom arbitrary folders such as:

```text
lock_types
lockpick_types
lock_stat_overrides
lockpick_stat_overrides
```

may retain their own names because Locks controls their lookup.

---

# 55. Native Steel Common Tags

Forge-era common tags currently use:

```text
forge:ingots/steel
forge:nuggets/steel
forge:ores/steel
```

NeoForge's ecosystem convention uses the common `c:` namespace for material tags intended for use across loaders/mods.

Migrate canonical tags to:

```text
c:ingots/steel
c:nuggets/steel
c:ores/steel
```

and umbrella tags as appropriate:

```text
c:ingots
c:nuggets
c:ores
```

Update:

- recipe ingredients;
- native steel detection;
- comments;
- config documentation;
- README documentation;
- diagnostics;
- generated tag files.

---

# 56. Optional Legacy Forge-Tag Bridge

For pack migration convenience, consider shipping compatibility aliases from legacy:

```text
forge:ingots/steel
forge:nuggets/steel
forge:ores/steel
```

only if doing so is valid and useful within the 1.21.1 NeoForge ecosystem.

The canonical runtime policy must use `c:`.

Do not create recursive tag aliases.

---

# 57. Native Steel Policy

Preserve modes:

```text
AUTO
FORCE_NATIVE
EXTERNAL_ONLY
```

### AUTO

Native form exists for acquisition only when no foreign provider supplies that form.

Each form is independent.

Example:

```text
foreign steel ingot exists
foreign nugget does not
```

means:

```text
Locks native ingot acquisition OFF
Locks native nugget acquisition ON
```

Native ore generation requires:

- no foreign steel ore;
- native steel ingot active;
- appropriate server policy.

---

# 58. Stable Native Steel Registry IDs

Always register:

```text
locks:steel_ingot
locks:steel_nugget
locks:steel_ore
locks:deepslate_steel_ore
```

even when native acquisition is disabled.

Never dynamically unregister content based on installed mods or tags.

Existing worlds may contain these blocks/items.

---

# 59. Recipe Conditions

Current code registers:

```text
NativeSteelCondition
```

through Forge `CraftingHelper`.

Replace it with NeoForge's current conditional-data system and condition codec registration.

Do not keep a setup-time global Forge serializer registration.

Native production recipes should still be conditionally loaded.

General lock recipes should continue consuming common-tag steel and remain compatible with external providers.

---

# 60. Biome Modifiers

Move Forge biome-modifier resources to the NeoForge path:

```text
data/locks/forge/biome_modifier/
→ data/locks/neoforge/biome_modifier/
```

Update modifier type IDs from Forge namespace to NeoForge equivalents.

The native steel feature must remain:

- Overworld only;
- conservative;
- conditionally active;
- no double steel economy when foreign steel ore exists.

---

# 61. Generated Chest Locks

Preserve `LockChestsFeature` functionality.

Generated containers must still support:

- configurable chance;
- loot-value-scaled tier selection;
- random weighted fallback mode;
- generated enchant chance;
- low-value chest exclusion;
- high-tier thresholds;
- modded/custom lock entries as supported by current config.

---

# 62. Async World Generation Contract

Worldgen code may run off-thread.

Therefore:

```text
worldgen thread
```

must **not** directly mutate:

```text
LockableHandler global map
network state
server player state
SavedData
```

It may construct chunk-local data.

Global registration must happen on the main server thread.

This rule was added after real C2ME crashes and hangs and must remain.

---

# 63. `ProtoChunk` Handoff

Current architecture temporarily stores generated lockables on `ProtoChunk`.

Preserve equivalent functionality.

Requirements:

- neighboring chunk worldgen may append concurrently;
- temporary collection must be thread-safe;
- `LevelChunk` conversion must take a stable snapshot;
- data must be installed into the live chunk storage before player synchronization and ordinary chunk registration sees it.

Retarget the existing mixins to 1.21.1 constructor/signature changes after inspecting Mojang sources.

---

# 64. Chunk Load Registration

On chunk load:

1. obtain the **live event chunk**;
2. obtain its already-parsed attachment;
3. never synchronously re-fetch that same chunk;
4. defer only global handler mutation if currently off the owning server thread;
5. use non-blocking staleness checks;
6. register attachment entries into the global loaded index.

Do **not** call:

```java
level.getChunk(...)
level.getChunkAt(...)
```

from a re-entrant C2ME completion path merely to retrieve the chunk already supplied by the event.

That exact pattern caused the prior world-load deadlock.

---

# 65. Non-Blocking Chunk Lookups

Preserve the deliberate use of:

```text
getChunkNow
```

or 1.21.1 equivalent in hot/runtime paths where a missing unloaded chunk should mean:

```text
not currently accessible
```

rather than:

```text
force-load / block the main thread
```

Audit at minimum:

- `LockableHandler#getInChunk`
- `add`
- `addDirect`
- `markDirty`
- normal update distribution
- door checks
- redstone checks
- renderer access
- structure capture.

---

# 66. Intentional Force Load During Removal

Do **not** indiscriminately replace every blocking chunk fetch.

`LockableHandler#remove` intentionally loads every server-side chunk occupied by a multi-chunk lockable so its stale persistent copies can be deleted.

This is a correctness operation.

Preserve the distinction:

```text
normal query/update
→ non-blocking

authoritative full lock removal
→ may deliberately load existing occupied chunks
```

Otherwise removed locks can reappear when an old neighboring chunk later loads.

---

# 67. Canonicalization Across Chunk Borders

When a lock ID is loaded from multiple occupied chunks:

1. first loaded instance becomes canonical;
2. later chunk storages must be pointed at that same runtime object;
3. observer/listener registration occurs once;
4. last ID advances;
5. every occupied chunk persists the same runtime state.

Never allow each chunk copy to independently toggle its own `Lock`.

---

# 68. Replace `Observable` / `Observer`

Java's `Observable`/`Observer` design is obsolete and unnecessary.

The platform port is an appropriate point to replace it.

Recommended:

```java
LockableChangeListener
```

or explicit mutation methods:

```java
lockable.setLocked(...)
handler.onLockableChanged(lockable)
```

Prefer an explicit state-change path.

Critical outcome:

Any lock state mutation must:

1. mark every loaded occupied chunk dirty;
2. invalidate capabilities where appropriate;
3. send update payload;
4. preserve canonical object identity.

---

# 69. Loot Injection

The current mod manually handles `LootTableLoadEvent`, reads injection JSON, deserializes pools, and mutates tables.

Do not carry that implementation forward.

NeoForge explicitly recommends **Global Loot Modifiers** for modifying existing loot tables.

Implement the loot additions as GLMs.

---

# 70. Loot Modifier Design

Register a custom Locks loot modifier codec if the built-in `neoforge:add_table` modifier cannot express the configurable matching behavior.

Support:

```text
Loot Table Injection Patterns
```

from server config.

The modifier should:

1. identify source loot table;
2. compare its ID against configured patterns;
3. roll/add Locks' injection table when matched;
4. leave all unrelated loot untouched.

Prefer separate reusable injection tables rather than hardcoding item lists in Java.

---

# 71. GLM Resources

Add:

```text
data/neoforge/loot_modifiers/global_loot_modifiers.json
```

plus:

```text
data/locks/loot_modifiers/...
```

as required by NeoForge 1.21.1's GLM format.

Migrate existing injected loot resources to singular:

```text
loot_table
```

directory names.

---

# 72. Villager Trades

Port:

```text
VillagerTradesEvent
WandererTradesEvent
```

to their NeoForge 1.21.1 versions.

Preserve all config gates.

Default profession remains whatever the existing config specifies, currently toolsmith unless overridden.

Profession comparison should use registry keys/holders appropriate to 1.21.1 rather than static Forge registries.

Test all levels.

---

# 73. Lock Pick Trade Counts

1.7.4 restored lock picks to stack size 64 and restored the appropriate multi-pick trade quantities.

Do not accidentally carry forward 1.7.3's temporary single-pick trade behavior.

Verify the current 1.7.4 quantities against source when implementing.

---

# 74. Configuration Port

Replace Forge configuration classes with NeoForge:

```java
ModConfigSpec
```

NeoForge 1.21.1 continues to use `ModConfigSpec` and TOML config files.

Preserve:

```text
locks-common.toml
locks-server.toml
locks-client.toml
```

where practical.

---

# 75. Config Backward Compatibility

Preserve existing section/key names whenever possible so an upgraded instance does not silently return every setting to its default.

Especially preserve:

- Allow Removing Locks
- Protect Lockables
- Easy Lock
- Max Lockable Volume
- Hide Lock ID
- generated lock settings
- loot value settings
- enchantment enable settings
- Shocking settings
- Finesse settings
- Attunement settings
- Grounded settings
- Quiet Hand settings
- Last Catch settings
- Near Miss Wear Multiplier
- Sturdy Wear Per Level
- Netherite Lockpick Unbreakable
- Allow Itemless Lock Picking
- trade settings
- Carry On compatibility settings
- Steel Material Mode
- loot table injection patterns.

Add migrations only when a setting is genuinely obsolete.

---

# 76. Dynamic Lock/Lock-Pick Definitions

Preserve the startup definition system:

```text
data/locks/lock_types/
data/locks/lockpick_types/
```

and config-created definitions:

```text
config/locks/lock_types/
config/locks/lockpick_types/
```

A pack author must still be able to define additional items before registry freeze.

---

# 77. Startup Discovery Ordering

Dynamic definitions must be discovered **before the item registry closes**.

Implementation sequence:

1. discover built-in definitions;
2. discover config-folder definitions;
3. validate every definition;
4. resolve duplicate names deterministically;
5. register dynamic lock items;
6. register dynamic lock-pick items.

Do not try to create new item registry objects during `/reload`.

Stat reload and item creation remain separate concepts.

---

# 78. Definition Validation

Continue validating fields.

Lock:

```json
{
  "length": 7,
  "enchantment_value": 14,
  "resistance": 12,
  "pick_wear": 3,
  "fire_resistant": false
}
```

Lock pick:

```json
{
  "strength": 0.35,
  "enchantment_value": 10,
  "durability": 96,
  "fire_resistant": false
}
```

Invalid definitions should:

- name the file;
- name the invalid field;
- provide the rejected value;
- skip/fallback safely;
- not crash every server if a single custom definition is malformed unless registry consistency genuinely requires a hard failure.

---

# 79. Datapack Stat Overrides

Preserve:

```text
lock_stat_overrides
lockpick_stat_overrides
```

These are custom Locks reload directories and need not be renamed merely because vanilla changed its standard recipe folder names.

`LockStatsReloadListener` must be ported to the current reload-listener API.

`/reload` must continue updating supported runtime stats.

---

# 80. Durability Override Limitation

Preserve current documented behavior:

> lock-pick durability is registration-time state and cannot be changed through a datapack stat override after item registration.

If 1.21's component architecture makes registration-time durability more flexible, do not silently change this public contract unless intentionally implementing a separate enhancement.

At minimum log an informative warning when a datapack tries to override unsupported durability.

---

# 81. Client Rendering

Port the custom lock rendering system without replacing it with block entities.

Locks remain spatial virtual objects.

Preserve:

- model;
- transforms;
- swing animation;
- lock item model/texture;
- culling;
- render-distance behavior;
- HUD tooltip;
- enchantment display where enabled;
- fallback GUI texture handling.

---

# 82. `LevelRendererMixin`

The current injection into:

```text
LevelRenderer#renderLevel
```

must be retargeted to the actual 1.21.1 signature.

Do not copy the 1.20.1 descriptor.

Inspect official mapped source.

If NeoForge exposes a suitable level-render event that provides the necessary:

- pose stack;
- render buffers;
- partial tick;
- camera/frustum;

prefer it over the mixin.

Otherwise keep the mixin.

---

# 83. Client-Side Separation

Dedicated server must not load:

```text
Minecraft
Screen
LevelRenderer
GameRenderer
client renderer classes
lock-picking screen classes
```

from common initialization.

Create dedicated client registration/event classes.

A dedicated server boot is a required release gate.

---

# 84. Mixin Audit

Every existing mixin must receive one of four explicit outcomes:

```text
PORT
REPLACE WITH NEOFORGE EVENT/API
REDESIGN
REMOVE BECAUSE VANILLA/NEOFORGE NOW PROVIDES BEHAVIOR
```

No mixin may disappear merely because it failed to apply.

---

# 85. Mixin Port Matrix

| Current mixin | Purpose | 1.21.1 requirement |
|---|---|---|
| `AbstractFurnaceBlockEntityMixin` | blocks item capability while locked | redesign through NeoForge block capabilities |
| `BaseContainerBlockEntityMixin` | blocks automation capability | redesign through NeoForge block capabilities |
| `ChestBlockEntityMixin` | blocks chest item capability | redesign through NeoForge block capabilities |
| `ChestBlockMixin` | prevents locked chest merging | retarget mixin after source audit |
| `ChunkMapMixin` | sync lockables when player receives chunk | preferably replace with `ChunkWatchEvent.Sent` |
| `DoorBlockMixin` | stops AI opening locked doors | retarget and preserve |
| `ExplosionDamageCalculatorMixin` | lock explosion resistance | retarget or replace with event/API |
| `HopperBlockEntityMixin` | prevents vanilla hopper bypass | retarget if still needed after capability protection |
| `LevelChunkMixin` | transfers ProtoChunk lockables | retarget |
| `LevelMixin` | denies redstone signal to locked blocks | re-audit exact 1.21 signal pipeline |
| `PistonBlockMixin` | prevents piston movement | retarget |
| `PistonStructureResolverMixin` | secondary piston protection | retarget; reevaluate private access |
| `ProtoChunkMixin` | temporary worldgen lock store | retarget |
| `ServerLevelMixin` | removes locks when target becomes invalid | retarget or event replacement |
| `StructureTemplateMixin` | stores/restores locks in structures | full signature/serialization port |
| `client.LevelRendererMixin` | renders spatial locks | event replacement preferred; otherwise retarget |
| Carry On mixins | lock transfer during carry | re-audit against NeoForge Carry On |

---

# 86. Chunk Sync: Prefer NeoForge Event

NeoForge's attachment documentation explicitly recommends using:

```text
ChunkWatchEvent.Sent
```

to know when chunk attachment data should be synchronized to a client.

Therefore replace `ChunkMapMixin#playerLoadedChunk` if that event provides the required timing.

On `ChunkWatchEvent.Sent`:

1. get live LevelChunk;
2. snapshot its lockables;
3. send each necessary lockable to that player.

If one lock occurs in multiple nearby chunks, client-side add behavior must remain idempotent.

---

# 87. Door Protection

Retarget `DoorBlockMixin` to the 1.21.1 entity-facing door opening method.

Rules:

```text
open == true + lock applies
→ cancel

open == false
→ allow
```

Do not produce:

- sound spam;
- game-event spam;
- AI-memory writes;
- navigation mutations.

Villager AI retries constantly.

---

# 88. Locked-Implies-Closed Invariant

Any transition to locked must close open doors covered by the lock.

This includes:

- lock placement;
- held key re-lock;
- key ring;
- Curios ring;
- Master Key;
- any explicit Awareness lock action.

Do not rely exclusively on `Lock#setLocked` changing state because an already-locked lock covering an open door must still enforce closed state when requested.

---

# 89. Redstone

Re-audit the 1.21.1 `SignalGetter` / block signal pipeline.

Required outcome:

```text
locked block
→ cannot be activated/opened by redstone through normal vanilla path
```

Unlocked:

```text
→ vanilla behavior
```

Do not globally suppress redstone emanating around the block if the original behavior only intends to protect activation.

Test:

- door;
- trapdoor;
- fence gate;
- chest-adjacent redstone;
- dispenser/dropper if lockable;
- modded redstone-driven container.

---

# 90. Pistons

Preserve:

```text
locked block cannot be pushed or pulled in a way that leaves the lock ghosted or bypasses protection.
```

Retarget both existing piston hooks after inspecting 1.21.1 source.

Add tests for:

- push;
- sticky pull;
- slime/honey multi-block movement;
- lock next to movable unlocked block;
- multi-block lock.

---

# 91. Explosion Resistance

Preserve:

- base lock resistance;
- Reinforced bonus;
- normal block resistance if it is higher.

Conceptually:

```text
effectiveResistance =
max(vanillaBlockResistance, lockResistanceWithReinforced)
```

Never lower a block's native blast resistance.

---

# 92. Invalid-Target Cleanup

If a locked block changes into a block that can no longer be locked:

- remove intersecting lockables as existing behavior dictates;
- drop lock item;
- send removal update;
- update every touched chunk.

Port the delayed cleanup from `ServerLevelMixin` to either:

- suitable NeoForge block-state event; or
- updated `sendBlockUpdated` mixin.

Avoid performing removal inside an unstable block-change call stack if the one-tick defer is still necessary.

---

# 93. Structure Template Support

Preserve lock storage in structure templates.

`StructureTemplateMixin` currently:

- captures lockables while saving;
- stores `LockableInfo` in template NBT;
- restores/rotates/mirrors lockables on placement.

This must continue to work.

Test:

1. structure block captures locked chest;
2. save structure;
3. rotate 90°;
4. place;
5. lock appears at correct rotated side;
6. key relationship is correct when randomization disabled;
7. random lock generation works when enabled.

---

# 94. Registry-Aware ItemStack Serialization

1.21 ItemStack serialization is registry/component-aware.

Audit every:

```text
ItemStack.of(...)
serializeNBT(...)
save(...)
parse(...)
```

call.

Create one serialization utility for lock structures and chunk data.

Do not duplicate subtle registry-provider logic in five classes.

Suggested:

```java
LocksItemStackCodec.write(...)
LocksItemStackCodec.read(...)
```

or directly use `ItemStack.CODEC` / relevant registry-aware codecs.

---

# 95. Lockable Serialization Version

Introduce an explicit Locks storage schema version for newly serialized `Lockable` data.

For example:

```nbt
DataVersion: 2
```

or an enclosing attachment version.

### Version 1

1.20.1 representation.

### Version 2

1.21.1 component/codec representation.

This does not replace Minecraft's `DataVersion`; it is a Locks-local schema marker.

Migration should be deterministic.

---

# 96. Legacy Chunk Capability Migration

This is mandatory for a genuinely complete port.

The 1.20.1 build persisted `LockableStorage` as a Forge chunk capability.

A NeoForge attachment does not automatically imply that the old Forge capability payload will be interpreted as the new attachment.

Before release:

1. create a real 1.20.1 world containing locks;
2. inspect the resulting chunk NBT;
3. identify the exact serialized legacy capability location, expected to be under the Forge capability payload;
4. implement a one-time 1.21.1 importer.

The importer must detect the legacy:

```text
locks:lockable_storage
```

payload and transform it into the new chunk attachment.

---

# 97. Legacy Chunk Migration Rules

When both new and old storage are present:

```text
new attachment wins
```

Do not duplicate entries.

When only old storage exists:

1. parse all valid lockables;
2. validate IDs;
3. validate boxes;
4. migrate item stacks;
5. install into new attachment;
6. mark chunk unsaved;
7. allow normal canonicalization on chunk load.

Do **not** mutate the global handler during raw chunk parsing.

---

# 98. Migration Must Be Idempotent

Opening the world multiple times must not:

- duplicate locks;
- increment IDs repeatedly;
- recreate deleted locks;
- repeat migration indefinitely.

Once a migrated chunk has been saved in the new form, ordinary loads should use only the new representation.

---

# 99. Structure NBT Backward Compatibility

Old structure templates may contain Locks' custom:

```text
Lockables
```

list.

Keep support for parsing its old `ItemStack` form.

A 1.20.1 saved structure containing a lock must load correctly in 1.21.1.

---

# 100. ID High-Water Migration

After reading migrated lockables:

```java
handler.advanceLastId(lockable.id);
```

must ensure:

```text
future IDs > every migrated ID
```

even if old `LocksSavedData` was missing or behind.

---

# 101. Client Synchronization Model

Do not serialize secrets simply because the new attachment system can technically sync arbitrary values.

Chunk attachment persistence and network representation are different concerns.

Server chunk storage contains:

```text
full lock combo
```

Client payload representation must continue to omit it.

Do **not** directly synchronize the serialized attachment wholesale.

Use custom lossy lock payloads.

---

# 102. Lock State Mutation API

Create one authoritative method, conceptually:

```java
LocksUtil.setLocked(Level level, Lockable lockable, boolean locked, @Nullable Player actor)
```

Every path must go through it.

This includes:

- key;
- key ring;
- Curios ring;
- Master Key;
- Auto-Pick;
- picking completion;
- Awareness explicit action;
- structure/compat operations if they change state.

Responsibilities:

1. close relevant doors if locking;
2. mutate lock;
3. mark every chunk dirty;
4. invalidate protected block capabilities where needed;
5. notify client trackers;
6. run relevant side effects exactly once.

---

# 103. Loot Resolution

Preserve the rule that generated container loot resolves when appropriate after authorized unlocking/access.

It must remain idempotent.

Do not cause:

```text
unlock
→ resolve loot
relock
unlock
→ regenerate loot
```

or other duplication.

---

# 104. Shocking Damage

Port `ShockingHelper` and the Locks damage type.

Preserve:

- base damage;
- per-level damage;
- configured triggers;
- armor bypass behavior;
- Grounded mitigation;
- creative/spectator behavior as current source dictates.

Migrate relevant damage-type resources and tag paths to 1.21.1.

---

# 105. Damage Type Lookup

Use registry holders/resource keys.

Avoid static object registration assumptions for damage types.

Test dedicated server startup because missing damage types often do not surface until an actual damage event.

---

# 106. Curios Compatibility

Use the 1.21.1 NeoForge Curios API.

Keep it optional.

Recommended build model:

```text
compileOnly Curios API
runtimeOnly/localRuntime full Curios mod for integration tests
```

Do not directly load Curios-only classes from common code unless Curios is present.

---

# 107. Curios Functionality

Preserve:

- equipped key ring authorizes matching locks;
- sneak + empty-hand opens an equipped key ring;
- Curios ring does not block the unlocked-lock removal gesture;
- held ring behavior remains identical without Curios;
- no Curios installed → mod boots normally.

Update Curios datapack folders/tags to their 1.21.1 format.

---

# 108. Carry On Compatibility

Carry On has a NeoForge line for modern Minecraft.

Do not copy the 1.20.1 Carry On mixin targets blindly.

Audit the actual 1.21.1 source/API.

Prefer public:

- events;
- attachments;
- carry data;
- extension hooks;

where available.

Only use internal mixins for functionality Carry On does not expose.

---

# 109. Carry On Required Behavior

When Carry On moves a block containing a compatible lock:

**move the existing lock, do not create a new logical lock.**

Preserve:

- lockable ID;
- lock/key ID;
- combination;
- locked/open state;
- lock ItemStack;
- enchantments;
- Awareness owner;
- keys;
- key-ring matching;
- transform/orientation.

---

# 110. Carry On Authorization

Preserve configuration controlling:

- compatibility enabled;
- whether locked blocks may be carried;
- whether authorization is required;
- partial multi-block denial;
- diagnostics.

When authorization is required, accept current legitimate authorization paths as implemented in 1.7.4.

---

# 111. Partial Multi-Block Carry

A Carry On operation moving only one block out of a lock covering several blocks must be denied by default rather than corrupting the spatial lock.

Example:

```text
one lock covering double chest
↓
attempt to carry left chest only
↓
deny
```

Do not leave:

- ghost lock;
- duplicate lock;
- detached lock;
- unlocked carried chest.

---

# 112. Respawning Structures Compatibility

Port the existing optional compatibility to the available 1.21.1 NeoForge version.

Continue making the integration:

- optional;
- server-side;
- graceful when absent.

If reflection is still used:

- update signatures;
- log one clear incompatibility warning;
- disable only this integration if expected hooks are missing.

Do not crash Locks Reforged because an optional Respawning Structures version changes.

---

# 113. Access Transformer Audit

Current access transformer entries are based on 1.20.1 SRG names.

Do **not** copy them into the NeoForge project unchanged.

For each AT:

1. determine whether access is still required;
2. inspect 1.21.1 official-mapped source;
3. remove AT if API is now public;
4. otherwise write it with correct 1.21.1 target names.

NeoForge ModDevGradle continues to support the standard access-transformer resource path.

---

# 114. Existing AT Targets to Re-Evaluate

At minimum:

```text
Frustum#cubeInFrustum
LevelRenderer captured frustum state
GameRenderer#getFov
VillagerTrades inner implementations
PistonStructureResolver fields
Explosion level/context
RandomizableContainerBlockEntity loot table field
```

Prefer accessors/mixin `@Accessor`s for narrow private-field needs instead of broadly making internals public when practical.

---

# 115. Mixin Configuration

Update:

```text
compatibilityLevel
```

from:

```text
JAVA_17
```

to:

```text
JAVA_21
```

Regenerate/refactor the refmap configuration according to ModDevGradle's 1.21.1 conventions.

Do not package a stale 1.20.1 refmap.

---

# 116. Strict Mixin Validation

Keep strict application during development.

A changed method signature should fail loudly rather than silently disabling lock protection.

For every migrated mixin:

- verify target exists;
- verify descriptor;
- verify injection count;
- run dev client;
- run dedicated server.

---

# 117. Common Tag Classes

Replace raw/static Forge tag lookup code with:

```java
TagKey<Item>
TagKey<Block>
```

using:

```java
Registries.ITEM
Registries.BLOCK
```

and `ResourceLocation.fromNamespaceAndPath`.

Centralize in:

```text
LocksItemTags
LocksBlockTags
LocksTagHelper
```

---

# 118. Lockable Block Config

Preserve server configuration for:

- explicit blocks;
- block tags;
- max volume.

Parsing invalid IDs must:

- warn;
- skip invalid entry;
- not crash config loading unnecessarily.

Use registry access rather than Forge's static registry classes.

---

# 119. Creative Tab

Port the creative-tab registration/population event.

Preserve:

- all regular Locks items;
- custom dynamic locks/picks;
- native steel presentation logic;
- suppression of redundant native steel content where that is current intended behavior.

Registry objects must remain present even when an item is omitted from creative presentation.

---

# 120. Native Steel Creative Visibility

In AUTO:

- show native forms only when active per current policy.

In FORCE_NATIVE:

- show all appropriate native forms.

In EXTERNAL_ONLY:

- suppress normal acquisition-oriented presentation as current behavior dictates.

`/give locks:steel_ingot` must still work.

---

# 121. Rendering Resource Audit

Verify all existing resource paths against 1.21.1:

```text
assets/locks/models/item
assets/locks/models/block
assets/locks/blockstates
assets/locks/textures
assets/locks/sounds.json
assets/locks/lang
```

Minecraft 1.21.1 predates the later client-item model overhaul introduced in subsequent 1.21.x versions, so do not accidentally write the port against 1.21.4+ client-item JSON conventions.

Target **1.21.1 specifically**.

---

# 122. Pack Metadata

A mod generally does not need a hand-maintained `pack.mcmeta` under modern NeoForge because mod pack metadata can be synthesized.

If this project keeps one for a specific reason, update it to the proper 1.21.1 pack format and validate it.

Do not copy the 1.20.1 format number blindly.

---

# 123. Logging

Maintain useful diagnostics but avoid spam.

Log once or per reload for:

- native steel mode;
- detected foreign steel IDs;
- active native fallbacks;
- invalid custom definitions;
- stat override errors;
- failed optional compatibility initialization;
- legacy migration counts;
- migration failures;
- unexpected off-thread ID allocation.

Do not log every ordinary lock interaction.

---

# 124. Migration Diagnostics

On first loading an old world, useful INFO output:

```text
Locks: migrated 143 legacy lockables across 27 chunks.
Locks: highest migrated lockable id = 891.
Locks: migrated 14 legacy item/key-ring stacks.
```

Malformed entries:

```text
WARN
chunk position
lockable id if available
short reason
```

Do not dump giant NBT structures containing arbitrary third-party item data.

---

# 125. Tests: Existing Test Suite

Port all existing unit tests to Java 21.

Keep coverage for:

- `Cuboid6i`
- `Lock`
- `LockableHandler`
- `KeyPairing`
- `LockPickingMode`
- `LockPickingPolicy`
- `LockPickWearPolicy`
- `NativeSteelPolicy`
- `PassiveLockPolicy`

Do not delete tests merely because APIs moved.

---

# 126. New Unit Tests

Add tests for:

## Components

- lock ID round-trip;
- owner round-trip;
- open state;
- baked length;
- key ring contents.

## Legacy migration

- old lock NBT → components;
- old key → component ID;
- old key ring → component inventory;
- old `Strength` → preserved behavior.

## Payload codecs

Round-trip each payload through its `StreamCodec`.

Test malformed mode byte.

## Enchantment keys

Verify all expected resource keys exist during game/bootstrap tests.

## Native steel

Verify `c:` tags rather than `forge:` tags.

---

# 127. Game Tests / Integration Tests

Where practical, add automated game tests.

Suggested cases:

### Lock placement

```text
place chest
place lock
assert locked
```

### Matching key

```text
pair key
place lock
use key
assert open
```

### Wrong key

```text
different id
assert still locked
```

### Double chest

```text
one easy lock covers both halves
```

### Door

```text
lock door
AI open call fails
unlock
AI open call succeeds
```

### Hopper

```text
locked chest
hopper cannot pull
unlock
hopper can pull
```

### Piston

```text
locked block not movable
```

---

# 128. Legacy World Fixture

Commit or otherwise maintain an integration fixture created with 1.7.4 on Forge 1.20.1.

It should contain:

- single locked chest;
- unlocked lock;
- Awareness lock;
- enchanted lock;
- double chest lock;
- cross-chunk lock;
- door lock;
- lock with paired key;
- key ring containing keys;
- stack of pristine lock picks;
- worn lock pick;
- generated locked chest;
- high lockable ID.

Use this fixture as the core upgrade test.

---

# 129. Legacy Upgrade Acceptance

After opening the fixture in 1.21.1:

- zero missing registry entries;
- zero locks disappear;
- zero locks duplicate;
- every paired key still works;
- wrong keys still fail;
- Awareness owner remains owner;
- enchantments survive;
- combinations survive;
- lock state survives;
- cross-chunk lock survives;
- key ring contents survive;
- lock IDs do not reset.

Then:

1. save;
2. exit;
3. restart;
4. retest.

---

# 130. C2ME Regression Testing

The async-chunk fixes must receive explicit testing with an available 1.21.1 async chunk/worldgen implementation if one exists and is compatible.

If C2ME itself is unavailable on this exact platform/version, test with the closest equivalent capable of exposing off-thread chunk operations.

Look for:

- deadlocks;
- `ArrayIndexOutOfBoundsException`;
- `ConcurrentModificationException`;
- lock disappearance;
- duplicate IDs;
- cross-thread handler mutation;
- re-entrant chunk waits.

---

# 131. Awareness Manual Matrix

Required manual checks:

- [ ] Awareness lock on chest, owner ordinary click opens chest while lock stays locked
- [ ] Owner holding torch can open chest without placing torch
- [ ] owner sneak + empty hand unlocks lock
- [ ] second sneak + empty hand removes unlocked lock
- [ ] owner can break own Awareness-locked block where current policy allows
- [ ] stranger receives normal lock denial
- [ ] owner's lock + stranger's lock does not bypass stranger's lock
- [ ] `Enable Awareness = false` treats owner normally
- [ ] Curios key ring does not swallow removal gesture
- [ ] locked Awareness door still blocks villagers

---

# 132. Door Matrix

- [ ] villager cannot open locked oak door
- [ ] villager can open it after unlock
- [ ] villager may close already-open locked door
- [ ] placing lock on open door closes it
- [ ] relocking open door closes it
- [ ] double doors protected
- [ ] redstone cannot open locked door
- [ ] redstone works after unlock
- [ ] unlocked vanilla doors unchanged
- [ ] modded `DoorBlock` subclass using vanilla API respects lock
- [ ] trapdoors/fence gates have no regression
- [ ] no AI sound spam

---

# 133. Itemless Picking Matrix

- [ ] config default false
- [ ] empty main hand opens minigame only when enabled
- [ ] arbitrary held item does not
- [ ] Master Key takes precedence
- [ ] matching key takes precedence
- [ ] matching key ring takes precedence
- [ ] matching Curios ring takes precedence
- [ ] Awareness takes precedence
- [ ] no item is created/consumed/damaged
- [ ] Complexity ignored
- [ ] Auto-Pick ignored
- [ ] wrong pin resets all progress
- [ ] wrong pin uses intact-tool animation
- [ ] `PICK_BREAK` Shocking cannot trigger
- [ ] configured `WRONG_PIN` Shocking can trigger
- [ ] out-of-reach invalidates menu
- [ ] spectator invalidates menu
- [ ] dimension change invalidates menu
- [ ] filling hand invalidates menu
- [ ] deleting lock invalidates menu
- [ ] config toggle off invalidates menu

---

# 134. Physical Picking Matrix

Test every built-in pick against appropriate locks.

- [ ] Wood
- [ ] Copper/Bobby Pin
- [ ] Iron
- [ ] Steel
- [ ] Gold
- [ ] Diamond
- [ ] Netherite

Verify:

- [ ] GUI texture
- [ ] strength
- [ ] Complexity
- [ ] Attunement
- [ ] wear
- [ ] near miss
- [ ] Sturdy
- [ ] Finesse
- [ ] Last Catch
- [ ] Quiet Hand
- [ ] Grounded
- [ ] Shocking
- [ ] Auto-Pick
- [ ] pick replacement
- [ ] unbreakable netherite config
- [ ] Mending
- [ ] Unbreaking

---

# 135. Stackable Pick Matrix

- [ ] fresh picks stack to 64
- [ ] first durability loss splits one pick
- [ ] remainder stays pristine
- [ ] worn pick does not merge into pristine stack
- [ ] repaired pick can merge
- [ ] one broken pick removes one item only
- [ ] full inventory drops remainder safely
- [ ] creative mode does not split when no damage lands
- [ ] Unbreaking avoiding all wear does not unnecessarily split
- [ ] enchanted book + stack >1 rejected
- [ ] enchanted book + single pick accepted

---

# 136. Key Pairing Matrix

- [ ] lock + blank in 2×2
- [ ] lock + blank in crafting table
- [ ] source lock returned unchanged
- [ ] output key ID matches
- [ ] paired key + blank duplicates key
- [ ] exactly one blank consumed
- [ ] shift-crafting works
- [ ] two blanks rejected
- [ ] two sources rejected
- [ ] unrelated item rejected
- [ ] unrelated item with legacy `Id` custom data rejected
- [ ] Master Key rejected as source
- [ ] Key Ring rejected as source
- [ ] lock pick rejected as source
- [ ] creative-menu lock pairs first try
- [ ] placed lock cannot be copied with blank
- [ ] Hide Lock ID still hides numeric ID

---

# 137. Persistence Matrix

- [ ] state survives chunk unload/reload
- [ ] state survives server restart
- [ ] key relationship survives restart
- [ ] lock combo survives restart
- [ ] Awareness owner survives restart
- [ ] enchantments survive restart
- [ ] cross-chunk lock survives either chunk loading first
- [ ] removal while neighboring occupied chunk is unloaded does not resurrect lock
- [ ] new IDs stay above old maximum
- [ ] structure-saved lock survives structure round-trip

---

# 138. Compatibility Matrix

## No optional mods

- [ ] client boots
- [ ] dedicated server boots

## Curios

- [ ] detected
- [ ] key ring works
- [ ] removal gesture works
- [ ] absence safe

## Carry On

- [ ] unlocked block carries lock
- [ ] locked block behavior follows config
- [ ] authorization works
- [ ] no ghost lock
- [ ] same ID after placement
- [ ] same combo
- [ ] same enchantments
- [ ] same Awareness owner
- [ ] partial multi-block denied

## Respawning Structures

- [ ] integration initializes
- [ ] regenerated structures obtain intended locks
- [ ] no duplicate stale locks

---

# 139. Dedicated Server Release Gate

`runServer` must reach:

```text
Done
```

with no:

```text
NoClassDefFoundError: net.minecraft.client...
MixinApplyError
registry freeze error
missing data component
missing enchantment
missing damage type
invalid recipe
invalid biome modifier
invalid loot modifier
```

A client-only class loading on the server is a release blocker.

---

# 140. Datagen Release Gate

Run:

```bash
./gradlew runData
```

Require no validation errors.

Use datagen where practical for:

- tags;
- recipes;
- block loot;
- enchantment definitions where suitable;
- biome modifier references;
- GLM configuration.

Hand-authored files are acceptable where they are clearer, but they must be validated by the generated/runtime resource loader.

---

# 141. Build Release Gate

Require:

```bash
./gradlew clean test build
```

with no failures.

Then inspect JAR.

Confirm:

- correct version;
- correct `neoforge.mods.toml`;
- mixin configs included;
- data-component registration;
- no duplicate legacy Forge metadata;
- no `net.minecraftforge` class references in compiled mod code;
- no accidental 1.20.1 resources where directory names changed.

---

# 142. Recommended Refactoring Layout

Suggested result:

```text
melonslise.locks
├── Locks.java
├── client
│   ├── LocksClient.java
│   ├── event
│   ├── gui
│   └── render
├── common
│   ├── attachment
│   │   ├── LocksAttachments.java
│   │   ├── ChunkLockData.java
│   │   └── Selection.java
│   ├── component
│   │   ├── LocksDataComponents.java
│   │   ├── LocksItemData.java
│   │   └── KeyRingContents.java
│   ├── data
│   │   ├── LocksSavedData.java
│   │   └── LocksLevelServices.java
│   ├── event
│   ├── item
│   ├── lock
│   ├── network
│   │   ├── LocksPayloads.java
│   │   ├── clientbound
│   │   └── serverbound
│   ├── container
│   ├── compat
│   │   ├── curios
│   │   ├── carryon
│   │   └── respawningstructures
│   ├── config
│   ├── init
│   ├── migration
│   │   ├── LegacyItemMigration.java
│   │   ├── LegacyChunkMigration.java
│   │   └── LocksDataVersions.java
│   ├── steel
│   └── util
└── mixin
```

A full package move is optional. The important part is architectural separation.

---

# 143. Suggested Implementation Phases

## Phase 1: Build Skeleton

- create NeoForge workspace;
- Java 21;
- metadata;
- main entrypoint;
- registries;
- basic client/server boot.

**Gate:** empty/basic Locks mod boots.

---

## Phase 2: Content Registries

Port:

- blocks;
- items;
- sounds;
- menu types;
- creative tabs;
- recipes;
- custom dynamic lock definition discovery.

**Gate:** all expected IDs present.

---

## Phase 3: Data Components

Implement:

- lock ID;
- open;
- length;
- owner;
- key ring contents;
- component helpers.

Port item logic.

**Gate:** lock/key/key-ring component unit tests.

---

## Phase 4: Lock Storage

Implement:

- chunk attachment;
- level service;
- SavedData;
- global canonicalization;
- load/unload lifecycle;
- dirty tracking.

**Gate:** place/persist/reload simple lock.

---

## Phase 5: Legacy Migration

Implement:

- item custom-data migration;
- key-ring migration;
- old chunk capability importer;
- structure-data importer;
- migration tests.

**Gate:** actual 1.7.4 fixture upgrades.

Do this before extensive feature work so compatibility failures are discovered early.

---

## Phase 6: Networking

Port all payloads and synchronization.

**Gate:** client sees locks across chunk loads and state changes.

---

## Phase 7: Interaction and Menus

Port:

- right-click behavior;
- keys;
- key ring;
- master key;
- lock placement;
- selection;
- picking menus;
- physical picking;
- itemless picking.

**Gate:** core gameplay loop complete.

---

## Phase 8: Enchantments

Create data-driven definitions and port every effect query.

**Gate:** all 12 enchantments function.

---

## Phase 9: Protection

Port:

- block breaking;
- door AI;
- redstone;
- hopper/automation;
- piston;
- explosions;
- invalid-block cleanup.

**Gate:** protection matrix complete.

---

## Phase 10: Worldgen and Loot

Port:

- generated locks;
- loot-value calculation;
- native steel;
- biome modifiers;
- GLM loot integration;
- villager/wanderer trades.

**Gate:** newly generated world behaves correctly.

---

## Phase 11: Structures and Async Safety

Port:

- ProtoChunk handoff;
- structure templates;
- C2ME protections;
- cross-chunk operations.

**Gate:** async/worldgen stress tests.

---

## Phase 12: Optional Compatibility

Port:

- Curios;
- Carry On;
- Respawning Structures.

**Gate:** each works both installed and absent.

---

## Phase 13: Final QA

Run:

```text
unit tests
game tests
runData
clean build
client boot
dedicated server boot
legacy upgrade
manual regression matrix
```

Only then declare the port feature-complete.

---

# 144. Prohibited Shortcuts

The coding agent must **not**:

- replace every `net.minecraftforge` import and call the port finished;
- disable failing mixins without replacing their behavior;
- throw away old lock data;
- regenerate old lock IDs;
- expose combos to client;
- switch lock storage to block entities;
- eliminate multi-chunk support;
- run global handler mutations from async chunk workers;
- use blocking `getChunk` calls throughout gameplay as an easy fix;
- remove native steel;
- remove custom lock definitions;
- remove optional integrations;
- make Curios mandatory;
- make Carry On mandatory;
- hardcode only vanilla containers;
- let one malformed packet crash the server;
- let one malformed legacy lock corrupt an entire chunk load;
- make disabled enchantments continue functioning;
- lose pristine lock-pick stacking;
- damage an entire stack of lock picks;
- allow an enchanted book to enchant 64 picks at once;
- reintroduce the Awareness owner lockout;
- allow blank keys to copy placed locks;
- reintroduce villager door bypass.

---

# 145. Definition of Done

The 1.21.1 NeoForge port is complete only when all of the following are true:

### Platform

- [ ] Minecraft 1.21.1
- [ ] NeoForge 21.1.x
- [ ] Java 21
- [ ] no Forge runtime dependencies

### Content

- [ ] every intended block ID present
- [ ] every item ID present
- [ ] every sound present
- [ ] every recipe present
- [ ] every model/texture present
- [ ] native steel present
- [ ] dynamic definitions present

### Storage

- [ ] chunk attachments work
- [ ] level loaded index works
- [ ] last ID persists
- [ ] cross-chunk locks work
- [ ] no stale resurrection
- [ ] legacy chunks migrate

### Item Data

- [ ] lock IDs migrate
- [ ] key IDs migrate
- [ ] key rings migrate
- [ ] owner migrates
- [ ] lock length migrates
- [ ] open state migrates

### Gameplay

- [ ] locks place
- [ ] locks remove
- [ ] keys work
- [ ] Master Key works
- [ ] key rings work
- [ ] physical picking works
- [ ] itemless picking works
- [ ] Awareness works
- [ ] every enchantment works

### Protection

- [ ] break protection
- [ ] hopper/automation protection
- [ ] piston protection
- [ ] explosion protection
- [ ] redstone protection
- [ ] villager/AI door protection

### World

- [ ] generated locks
- [ ] loot scaling
- [ ] loot injection
- [ ] villager trades
- [ ] wanderer trades
- [ ] native steel worldgen
- [ ] structure template locks

### Compatibility

- [ ] Curios
- [ ] Carry On
- [ ] Respawning Structures
- [ ] all three safely absent

### Quality

- [ ] unit tests pass
- [ ] datagen passes
- [ ] clean build passes
- [ ] client boots
- [ ] dedicated server boots
- [ ] actual 1.7.4 world upgrades
- [ ] restart after migration succeeds
- [ ] manual regression matrix passes
- [ ] no known data-loss regression

---

# 146. Final Technical Direction

The central rule for this port should be:

> **Modernize the platform integration while preserving Locks Reforged's mature gameplay and persistence model.**

The 1.20.1 implementation contains several years' worth of edge-case handling that should not be discarded simply because NeoForge now offers cleaner APIs.

The preferred 1.21.1 architecture is therefore:

```text
Item state
    → Data Components

Per-chunk persistent lockables
    → NeoForge Data Attachment

Per-level loaded/canonical lock index
    → dedicated runtime Level service

Persistent ID high-water mark
    → SavedData

Portable key-ring inventory interoperability
    → Data Component backing + NeoForge Item Capability

Networking
    → CustomPacketPayload + StreamCodec

Enchantments
    → data-driven 1.21 enchantment registry

Loot injection
    → Global Loot Modifiers

Configuration
    → NeoForge ModConfigSpec

Registries
    → NeoForge DeferredRegister

Mixins
    → retained only where no robust NeoForge event/API replaces them
```

NeoForge 1.21.1's own architecture strongly supports this division: data attachments cover chunk/entity extension data while level-wide persistent information belongs in `SavedData`; item state belongs in data components; portable inventories can expose the item-handler capability; menu extra data can use `RegistryFriendlyByteBuf`; and networking is built around registered payload codecs.

Most importantly, **do not consider the port finished when it compiles**. Locks Reforged's correctness depends on interaction precedence, authoritative networking, canonical multi-chunk storage, persistent IDs, intentional force-load versus non-blocking-query distinctions, and a collection of compatibility fixes that are easy to lose during a loader transition.

The release should only be considered complete when a real 1.20.1/1.7.4 world containing representative locks, keys, key rings, enchantments, Awareness ownership, and cross-chunk lockables can be upgraded to 1.21.1, saved, restarted, and continue behaving identically.