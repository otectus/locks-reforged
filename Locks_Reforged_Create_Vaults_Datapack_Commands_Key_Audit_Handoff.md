# Locks Reforged: Create Vaults, Datapack Commands, and Key Reliability

Coding-agent implementation handoff • 1 November 2026

## 1. Objective and evidence baseline

Implement three connected improvements:

1. Make Create Item Vaults lockable as complete inventories, including automated access and the ways their multiblocks can change or move.
2. Provide coordinate-based commands that datapack functions, command blocks, and server consoles can use to reset boss-arena locks reliably.
3. Correct inconsistencies throughout key creation, copying, storage, authorization, upgrades, movement, and persistence.

Deliver working code, regression coverage, player documentation, and a usable example datapack. Preserve existing worlds, valid keys, item IDs, and the lock-picking game.

### Inspected source

| Project | Inspected reference | Meaning |
| --- | --- | --- |
| `otectus/locks-reforged` | `main`, commit `51b7a7d93fffbeab4ee49883dc19b727c1b4273b` | `gradle.properties` declares **1.7.5**, Minecraft **1.20.1**, Forge **47.2.0**, Java **17**. The README still says 1.7.3 and the changelog starts at 1.7.4. |
| Create, modern 1.20.1 implementation | `mc1.20.1/dev`, commit `588124239141029c5321afd38d20c2eaf872b32b` | Build properties declare **6.0.8**. This is an inspected source snapshot, not a claim that it is the latest published artifact. |
| Create, older 1.20.1 implementation | `mc1.20.1/0.5.1`, commit `d39f89983a6c36dcacda6635c2094c826703ed49` | Build properties declare **0.5.1.j**. Vault mounting differs substantially from the 6.x implementation. |

This is a **static source review**. Minecraft was not launched and the reported scenarios were not reproduced in-game during preparation. “Confirmed” below means the implementation is directly visible in the inspected source; conditional consequences still need the specified runtime tests. Do not present this document as proof that a released binary has passed those tests.

First inspect the implementation checkout and its applicable instructions. If a newer checkout already contains `/locks` commands, target resolvers, a persistence migration, or door compatibility, **extend and test those systems**. Do not duplicate them or replace newer work with the older snapshot reviewed here. Preserve existing command syntax and aliases where commands already exist. No NeoForge or Fabric source set was present in the inspected tree; do not invent port-specific findings. Mirror the final behavior into additional supported source sets only when they actually exist.

The inspected release commit explicitly deferred persistence migration, record revisions, and UUID credentials. Coordinate these changes with that work rather than creating competing implementations. [L-release] [L-build]

## 2. Findings to resolve

Priority meanings: **P0** prevents loss, duplication, or a protection bypass; **P1** completes the requested behavior; **P2** improves maintainability, diagnostics, and documentation. These priorities describe implementation order, not claims of demonstrated exploitation.

| ID | Priority | Evidence and consequence |
| --- | --- | --- |
| V1 | P1 | **Confirmed:** no Create adapter or Create mixin exists in the inspected tree. Default lockable tags/patterns do not explicitly include `create:item_vault`; Easy Lock only expands vanilla-like chest/door structures. Adding a tag alone cannot protect a vault's shared inventory. [L-placement] [L-config] [L-tags] |
| V2 | P0 | **Confirmed architectural gap:** inventory capability vetoes target vanilla container classes. Create's vault extends `SmartBlockEntity`, exposes its own handler, and shares a combined handler through its controller. A lock on one component cannot be assumed to cover every component. [L-capability] [C-vault] |
| V3 | P0 | **Confirmed architectural gap:** current capability guards refuse new lookups while locked; they do not revoke a handler already obtained while unlocked. Reproduce the cached-handler bypass with both vaults and ordinary arena chests. [L-capability] [L-chestcap] |
| A1 | P1 | **Confirmed:** no coordinate command registration was found in the inspected Java tree. `RespawningStructuresCompat` reacts to that mod's event; it is not a general datapack API. Its remove-and-regenerate algorithm must not become the implementation of an ordinary relock command. [L-respawn] |
| K1 | P1 | **Confirmed:** `KeyRecipe.assemble` initializes a missing source ID by mutating the input stack. Recipe previews and automation may call assembly more than once. Forge's recipe contract treats input containers as immutable. [L-keyrecipe] [F-recipes] |
| K2 | P0 | **Confirmed, conditional on a stackable source:** `getRemainingItems` copies the source's entire count instead of the single consumed item. Built-in locks/keys stack to one, but the pairing classifier also admits tagged third-party items. A count-N source can therefore return N items after only one was consumed. [L-keyrecipe] [L-keypairing] |
| K3 | P0 | **Confirmed cross-mod mismatch:** in both inspected Create families, mechanical crafting assembles the recipe result but collects item-level crafting remainders. Locks returns its source through `KeyRecipe.getRemainingItems`, not an item-level remainder. The source lock/key can be consumed by that route. Reproduce and correct it. [C-crafter6] [C-crafter5] [L-keyrecipe] |
| K4 | P0 | **Confirmed:** `KeyRingInventory.insertItem` does not call `isItemValid`; direct capability users can insert items the GUI refuses. `KeyRingItem.containsId` scans raw NBT without verifying item type, slot bounds, count, or integer tag type. Curios scans call mutating `getOrSetId` on stored items. Held-ring, worn-ring, and Carry On authorization consequently disagree. [L-ringinv] [L-ringitem] [L-curios] [L-carryon] |
| K5 | P0 | **Confirmed lifecycle weakness; reproduce loss/duplication:** ring-menu validity checks only whether the captured stack is nonempty. The menu does not bind itself to a particular live player/Curios slot or protect that backing ring from movement. Client Curios opening independently chooses the first ring. [L-ringmenu] |
| K6 | P1 | **Confirmed event mismatch:** the Curios empty-hand shortcut subscribes to `RightClickItem`, whereas Forge documents empty-hand air clicks through the client-only `RightClickEmpty` event. Implement the correct client-to-server opening request; test against the exact Forge artifact. [L-events] [F-events] |
| K7 | P1 | **Confirmed:** regular keys and rings gate initial authorization on the first locked record at the position. Ring loops can then act on the first matching stored key, and several branches invert each record independently. Mixed open/closed records can flip in opposite directions or make interaction depend on iteration order. Normal placement rejects overlaps, but migrated/template data and compatibility targets still need deterministic handling. [L-events] |
| K8 | P1 | **Confirmed:** Easy Lock and manual placement copy the stored lock stack before `Lock.from` initializes identity and length on the original stack. A never-initialized source can leave the placed record and its recoverable item inconsistent. Also, `Lockable.fromNbt` does not reconcile its lock data with its stored item. [L-placement] [L-lock] [L-lockable] |
| K9 | P1 | **Upgrade risk requiring reproduction:** netherite upgrades use vanilla `smithing_transform`; previously placed diamond locks carry baked `Length` NBT. Verify that identity survives and the upgraded tier receives the intended pin count instead of retaining the diamond value. [L-upgrade] [L-placement] |
| K10 | P0 | **Confirmed persistence risk:** state changes dirty currently loaded chunks; reconciliation chooses the first loaded copy as canonical. An unloaded overlapping chunk can retain older state. This matters especially for large vaults and arena locks across chunk boundaries. Test restart/load order and fix the authority model. [L-handler] |
| K11 | P1 | **Confirmed:** structure placement with randomization disabled reuses `lkb.stack` even though lock objects are now independent. State changes write the item's `Open` tag, so placements can still share mutable item metadata. Copy the stack for every placement. [L-template] [L-lockable] |
| K12 | P2 | **Confirmed:** credentials are random 32-bit integers. Collisions remain possible; initialization can also silently replace wrongly typed IDs. Add typed validation and a compatible path to larger new credentials without invalidating legacy keys. [L-identity] |

Existing fixes are part of the baseline: two occupied slots already permit pairing in the 2×2 grid; blanks cannot copy placed locks; `Lock.setLocked` is already idempotent; Awareness ownership already has pass-through behavior; 1.7.5 separates secret pin combinations from public key IDs and uses protocol 4. Preserve these rather than advertising them as new fixes. [L-keypairing] [L-lock] [L-events] [L-network]

## 3. Shared implementation rules

### 3.1 Keep three identities separate

- **Record identity:** identifies a placed lock record in a dimension and supports indexing and synchronization.
- **Credential:** the value shared by a lock and its matching keys. Multiple locks can intentionally share it.
- **Picking session identity/revision:** identifies the particular state against which a player is attempting pins.

Never use a credential as a record ID, never invalidate keys merely to cancel a picking session, and never derive a secret combination from either public identity.

Introduce or extend a small shared service boundary, using the project's naming conventions:

| Responsibility | Required behavior |
| --- | --- |
| Target resolution | Resolve the complete protected target from a member block; distinguish unsupported, incomplete, conflicting, and valid targets. |
| Credential validation | Read validated credentials without mutation; classify legitimate key items consistently. |
| State mutation | Set a desired state, handle sessions/open menus, dirty persistence, update automation, and synchronize clients. |
| Placement/ensure | Validate a full target before consuming an item or registering anything. |
| Optional Create adapter | Resolve vault membership and guard Create-specific access/lifecycle paths without making Create mandatory. |

Reuse `LocksUtil.setLocked`, `ILockableHandler`, and existing storage/packet plumbing where appropriate. Avoid copying the event handler's authorization loops into commands or Create mixins.

### 3.2 Make state changes complete

All authoritative mutations run on the server thread and operate on canonical records. Preserve the existing “locked door must be physically closed” rule and any newer door adapters.

When relocking:

1. Preflight target validity and required loaded chunks.
2. Invalidate affected picking sessions, including a session already making progress on a still-locked lock.
3. Revoke unauthorized open-container access. Closing the visible screen alone is insufficient: reject stale slot actions against a newly protected inventory. Preserve Awareness owner's deliberate access rules.
4. Change the desired lock state and update its serialized item metadata before publishing notifications.
5. Persist the authoritative result and update affected chunk indexes.
6. Invalidate/revise affected external inventory views and Create inventory-version tracking.
7. Send bounded state updates and feedback once per affected record/target.

Use an explicit mutation reason so administrative reset can cancel progress even when the boolean state was already `locked`. That does not require rerolling either the combination or the credential. Repeated resets must preserve items, records, and keys.

For open-menu enforcement, resolve the menu's actual backing container(s), including both halves of a double chest. Use an explicit adapter for nonstandard menus; do not close unrelated menus by proximity. Vanilla chests must be covered for the boss-arena use case.

### 3.3 Persistence across chunks

Do not introduce further blocking chunk loads into capability queries, rendering, authorization, or ticking. A command can reject an incomplete target instead of loading it.

For persistent cross-chunk records, implement or reuse a durable canonical record/revision system. A per-dimension authoritative SavedData store, with chunk indexes as references, is a suitable design. If the existing migration instead uses a durable mutation journal, it must retain latest revisions and deletion tombstones until stale chunk copies cannot resurrect them.

Required properties:

- A later-loaded stale copy never overwrites a newer lock state or credential.
- Deletion and relocation cannot resurrect a record from an unloaded chunk.
- A save followed by restart restores the same state regardless of chunk-load order.
- Legacy records migrate without losing keys; conflicting legacy records are reported rather than silently assigned new credentials.
- New/changed records are canonical before clients or automation can see them.
- Background chunk deserialization remains local and thread-safe; no world lookups or SavedData access from those worker threads.

Use complete, bounded preflight for commands while the persistence work is underway. Do not claim that “mark all currently loaded chunks dirty” solves unloaded copies.

## 4. Create Item Vault compatibility

### 4.1 Supported behavior

The default experience should be: place one lock on any member of a stationary vault, protect its entire inventory, unlock/pick it normally, and relock it using the same key or a command. Create remains optional.

Vaults do not gain a new chest GUI. The inspected Create implementation deliberately does not open vault inventories through ordinary interaction or mounted-storage interaction. Keep Create's funnels, chutes, hatches, and logistics workflow. [C-vaultblock] [C-mounted6]

Explicitly support and test one pinned 0.5.1.j artifact and one pinned supported 6.x artifact for Forge 1.20.1. Record actual artifact versions/hashes in the compatibility report. If the final implementation checkout supports only one family, state that boundary and reject unsupported adapters visibly; do not silently apply one family's mixins to another.

### 4.2 Resolve the actual multiblock

Use Create's controller/membership data and connection axis. Do not flood-fill every touching vault block: adjacent independent inventories must remain independent.

The inspected geometry is width up to 3 and length up to three times width, giving a largest ordinary footprint of 3×3×9 = **81 blocks**. Compute sizes from the supported API and validate every actual member. Do not copy unrelated inventory bounds without checking inclusive/exclusive coordinates. [C-vault]

Resolution must:

- Work when clicking the controller or any non-controller member, in either horizontal axis and at negative coordinates.
- Check loaded availability before calling methods that can fetch another chunk.
- Verify block type, controller relationship, axis, dimensions, and complete membership.
- Return a stable target description containing dimension, controller/anchor, member set/bounds, and a topology fingerprint or revision.
- Distinguish a temporarily unavailable controller from a single-block vault. Never fail open or fall back to protecting only the clicked block.
- Cover keys, picking, placement, commands, break/explosion checks, and automation through the same target resolution.

Add an optional `create:item_vault` entry to the lockable block tag only when the working adapter is included. The inspected default `Max Lockable Volume` is 6; resolve this deliberately. Prefer a bounded exception/configuration for a verified vault target, up to its validated size, instead of increasing every arbitrary manual selection to 81 blocks. Report size rejection before consuming a lock.

Manual selection must identify one whole vault or be refused with a useful explanation. Existing partial vault locks should at least protect their current resolved shared inventory; migrate them to complete footprints only after conflict checks. Multiple legacy locks on one vault must all remain enforceable until deliberately resolved.

### 4.3 Guard live inventory operations

Wrap the shared external item handler even while the vault is unlocked. Every operation must re-evaluate current protection, so consumers holding an old reference lose transfer access immediately after relocking.

Default policy: a locked vault refuses **insertion and extraction**, consistent with current container capability denial. Any later insertion-only policy must be explicit and consistently applied; it is not needed for this implementation.

| Handler operation | Locked or invalid target behavior |
| --- | --- |
| `insertItem`, simulation or real | Return the full unaccepted input; mutate nothing. |
| `extractItem`, simulation or real | Return empty; mutate nothing. |
| Exposed `setStackInSlot` | Refuse external mutation; do not leave an unguarded modifiable-handler route. |
| Slot count/limits | Remain internally consistent for an active wrapper; an obsolete topology wrapper must safely reject access. |
| Read-only contents | May remain visible, but never return a mutable route that bypasses protection. Do not promise secret inventory contents. |

Do not interfere with Create's trusted NBT loading, saving, comparator updates, or internal topology bookkeeping by blindly replacing its raw storage everywhere. Keep external transfer guards distinct from internal restoration paths.

Preserve the inventory-wrapper contracts used by Create, including version tracking. Increment/invalidate the appropriate inventory version on lock changes even when no items moved, so a packager that cached “nothing extractable” retries after unlocking. Invalidate capability wrappers on controller changes, topology revisions, removal, and unload; reject stale wrappers on every operation rather than relying only on cooperative invalidation listeners. [C-versioned] [C-packager] [F-caps]

Apply the same operation-time principle to the existing vanilla chest/container capability protection. Adding a Create-only wrapper would leave the user's refillable vanilla arena chests exposed to cached automation.

### 4.4 Prevent structural and movement bypasses

Use the following default policy for this release: **a vault with an attached lock must have that lock removed before its footprint changes or it becomes a moving contraption**. Unlocking restores item transfer; removing the lock permits rebuilding/moving the vault. This is a clear compatibility boundary, not a claim of portable lock support.

- Reject wrench rotation/dismantling and merge/split operations that would change a protected footprint while a lock remains attached.
- Also handle adding a new adjacent vault: automatic merging must not extend an exposed shared inventory outside the recorded protection.
- Allow normal connectivity reconstruction on load when the resulting membership is unchanged. Do not freeze all Create connectivity updates indiscriminately.
- Reject contraption assembly **before storage capture or world removal**, with an actionable error. A capability wrapper alone cannot protect mounted storage: both inspected Create families have special vault storage paths. [C-mounted6] [C-mounted5]
- Prefer Create's supported movement checks when available. The inspected 6.x API exposes `BlockMovementChecks.registerMovementAllowedCheck`; verify its coverage and interaction with other registrations. Add a bounded authoritative preflight where needed, rather than trusting a callback that another integration can override. [C-movement]
- Cover bearings, pistons, gantries, pulleys/elevators, minecart assemblers, and trains in the applicable version. A failed assembly leaves every block, item, and lock unchanged.
- Consider all intersecting Locks records during movement checks, including locked arena chests, so the new adapter does not merely protect vaults while allowing the same arena inventory to be moved through another path.
- Respect the project's deliberate break-protection configuration. If destructive removal is explicitly permitted, clean up the affected lock records exactly once; never duplicate drops, strand items, or leave ghost protection.
- Retain existing Carry On authorization and transfer behavior. Partial-vault pickup must not detach one component from a protected shared inventory. Validate interactions when both integrations are present.

Do not implement moving locks by serializing the public item stack alone: authoritative lock state, credentials, secret combination, record identity, and ownership would all need an explicit transfer protocol. Full moving-vault lock support is outside this stationary-vault implementation.

### 4.5 Optional integration packaging

Use version-gated adapters, compile-only development dependencies, and dedicated optional mixin configuration where required. No Create types may be eagerly loaded in the no-Create path. Keep Create 0.5 and 6.x class/method differences isolated.

The shipped artifact must contain the adapter it advertises. Do not silently exclude Create compatibility because a developer lacks a local ignored JAR. Add a release-time check of the JAR/config/refmap contents and dedicated-server smoke tests with and without Create.

## 5. Datapack and command API for arenas

### 5.1 Required command contract

The following grammar is a **proposed API to implement**, not a claim that it exists in the inspected release. If equivalent commands already exist in a newer checkout, retain their syntax and implement the semantics below through compatible additions.

| Command | Required behavior/result |
| --- | --- |
| `/locks relock <pos>` | Put every applicable record at the resolved target into the locked state; preserve credentials, combination, tier, owner, and enchantments. Cancel old picking sessions. |
| `/locks unlock <pos>` | Set applicable records to unlocked. Do not reroll or generate/refill loot. |
| `/locks query <pos> [locked\|unlocked\|present]` | Return the number of distinct records matching the predicate; default predicate is `locked`. Zero is a normal numeric result. |
| `/locks info <pos>` | Explain the resolved target, lock count/state, tier, coverage, and availability problems. Never print pin combinations or private migration salt. |
| `/locks area relock <from> <to>` | Relock distinct records whose protected footprints intersect the inclusive region. |
| `/locks area unlock <from> <to>` | Equivalent bounded region operation for unlock. |
| `/locks area query <from> <to> [locked\|unlocked\|present]` | Count distinct records, not blocks or chunk copies. |
| `/locks ensure <pos> <lock_item> [removable <boolean>]` | Reuse and relock an existing compatible target; otherwise create exactly one lock of the specified valid type on the fully resolved target. Optional removal policy supports fixed arena locks. |

For state-changing commands, return the number of distinct records successfully brought to the requested state, including records already in that state. Report `matched`, `changed`, and `created` counts in human feedback where useful. This makes retries idempotent and keeps “already locked” from looking like failure. Do not invent a successful nonzero count when no target exists.

`query` returns counts through `execute store result`; a zero count is not interchangeable with a syntax or availability error. Use command exceptions for invalid input, absent mutation targets, permissions, unsupported target resolution, or unloaded required chunks. Document `execute store success` for mutation success, separately from the numeric count.

### 5.2 Source, permissions, and scope

- Register via the proper Forge command-registration event and Brigadier.
- Require permission level 2 by default for management and diagnostic commands, configurable only if the project already has a permissions policy. Test a normal non-op player's denial.
- Accept player, console, command block, function, and `execute` command sources. Never require a player or held key.
- Use `CommandSourceStack.getLevel()` and standard block-position parsing. Respect `execute in`, relative coordinates, and local coordinates when the source context supplies a meaningful rotation.
- Do not add an unconditional Overworld fallback.
- Preserve key/owner checks for normal player interaction; administrative command authorization is its own explicit permission boundary.
- Supply completion for verbs, predicate names, and registered lock items; translated errors must identify the target and corrective action.

### 5.3 Target selection and safe batching

At a member of a double chest or vault, resolve the whole logical target. For an arbitrary existing lock volume, use its actual coverage, not only a rendered padlock's visual position. Multiple applicable records must not depend on hash-map order.

For regions, normalize reversed corners, use checked long arithmetic, enforce configurable region/chunk/record limits, and deduplicate by dimension plus record ID. Query chunk spatial indexes, not every block in a potentially huge cuboid or every lock in the dimension.

Preflight the whole batch before mutation. Include the complete footprints of records that cross outside the selected region. Default behavior is all-or-nothing when required chunks/targets are unavailable; no silent partial success. Do not force-load or generate terrain. Provide a clear unloaded-chunk error so pack authors can choose their own chunk-ticket strategy.

The existing handler's removal method can synchronously load chunks. Ordinary relocking must not call removal at all. `ensure` must not remove an existing lock as a shortcut to changing its state. [L-handler]

### 5.4 `ensure`, removal, and arena persistence

Distinguish two arena-reset situations:

| Arena implementation | Correct operation |
| --- | --- |
| Chest remains in place; contents and boss are refreshed | Relock existing records. Ordinary keys continue working. |
| Chest/structure or padlock was actually removed/recreated | Run `ensure` after reconstruction, using a known arena tier. A new record receives a new credential unless an explicit preserved template supplies it. |

For `ensure`:

1. Validate the supplied item against the supported lock type/stat definitions. Reject unrelated items even if they carry lock-shaped NBT.
2. Resolve and validate the full target before writing anything.
3. Preserve an existing record's identity, tier, metadata, and keys. If the requested tier conflicts, report the conflict; do not silently replace or “upgrade” it.
4. Create a missing lock through the same validated placement service, bypassing random world-generation chances. Administrative creation does not consume an arbitrary player's held item or spawn an item entity.
5. If `removable` is supplied, apply that explicit policy to the target's compatible record(s); if omitted, preserve existing policy and use the normal removable default only for newly created records.
6. Persist the per-record removal policy and apply it to player removal and relevant movement interactions. A fixed arena lock remains pickable/unlockable; it simply cannot be taken home with sneak + empty hand. Ordinary locks keep normal behavior.
7. Repeated calls create no duplicate records, sounds, or item drops. After a failed call, nothing is partially registered.

The current global `Allow Removing Locks = false` can be documented as a whole-server option, but do not require it merely to protect arena fixtures. Respect that global prohibition even when a record is marked removable.

Do not automatically reshuffle combinations on relock. Players retaining knowledge of a lock is existing gameplay. If an explicit combination-reset command already exists, keep it separate and preserve key credentials; adding one is not required by this request.

### 5.5 Example usage and example datapack

Document these examples after implementing the parser:

```mcfunction
# One existing lock; no loot generation or key changes.
execute in minecraft:overworld run locks relock 100 64 100

# All existing locks intersecting an arena; each record counts once.
execute in minecraft:overworld run locks area relock 96 60 96 112 75 112

# Readable state for a scoreboard-controlled arena.
execute in minecraft:overworld store result score #locked arena_reset run locks query 100 64 100 locked

# Recreate a missing fixture and make the padlock non-removable by players.
execute in minecraft:overworld run locks ensure 100 64 100 locks:iron_lock removable false
```

Ship a runnable Forge 1.20.1 example under `examples/arena_reset_datapack/`, with `pack_format: 15`, plural `functions/` directories, a load tag, documentation, and actual demonstration refill/respawn functions. Do not ship unresolved placeholder function references as a working example. The user can replace the demo refill/respawn function with their existing system.

Example cycle structure, with its scoreboard objective initialized by the example's load/setup function:

```mcfunction
# arena:cycle -- use absolute coordinates and explicit dimensions after scheduling.
execute in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 in minecraft:overworld run function arena:refill_and_respawn
execute if score #ready arena_reset matches 1 in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 run schedule function arena:cycle 6000t replace
```

Implementation notes for the example:

- `arena:refill_and_respawn` is a shipped demo function, not a proposed Locks command. It must remove only its own tagged demo boss before spawning the replacement, and deliberately replace/clear its own chest slots so old items are not accumulated or duplicated.
- Make the demo preserve the chest block. If adapting it to block replacement or asynchronous structure regeneration, run the final `ensure` from the regeneration-complete callback, after pending lock cleanup, before reopening the arena. A command issued before delayed cleanup can otherwise be undone on a later tick.
- Relock/ensure and revoke access before putting new rewards into an inventory that was previously open. Keep players out during multi-tick reconstruction.
- Scheduled functions do not preserve the original player's execution position/dimension; retain explicit contexts. `6000t` is five minutes at 20 TPS.
- On failure, stop that arena's cycle and provide a diagnostic; do not proceed to expose fresh rewards or silently restart a failed reset loop.
- State that all required chunks must be loaded. The example must not silently create permanent force-load tickets or change server configuration.
- `/reload` must not grant rewards or spawn a second boss. Make setup and scheduling behavior explicit and idempotent.

Test ordinary `/function`, `/schedule function`, a repeating command block, and console/RCON-style command sources without relying on a nearby operator.

## 6. Complete key-system correction

### 6.1 One credential policy everywhere

Replace ad hoc `Id` checks with a common, read-only credential matcher used by held keys, held rings, Curios, Carry On, recipes, commands that preserve identity, and saved-data validation.

Validation must check nonempty stack, recognized item type/tag, and a correctly typed credential. Master Keys, rings, blanks, and picks must not become ordinary keys merely because a datapack adds them to `locks:keys`. Preserve explicitly supported third-party key items through the documented adapter/tag contract.

Separate creation from reading:

- Create identity only on an authorized server-side creation/initialization path.
- Never assign an ID during authorization, a tooltip/model lookup, ring scan, capability simulation, or client preview.
- Treat missing credentials and malformed credentials differently. A malformed existing credential is not permission to invent a replacement that silently breaks its matching key set.
- `ItemStack.EMPTY` and arbitrary foreign item NBT must remain untouched.
- A Key Blank remains stackable and contains no credential. An unpaired key is inert; it must not become a randomly paired “spare” just because a read function ran.

For new credentials, implement the planned versioned UUID/128-bit identity format or reuse it if already present. Retain the typed legacy integer format for old lock/key pairs. Match legacy to legacy by exact value and new to new by the complete identifier; never truncate a UUID into an integer or accept a legacy fallback for a new-credential lock. Do not individually randomize old locks and old keys during migration.

Existing integer collisions cannot be retrospectively separated without additional provenance: report this limitation honestly and preserve existing equivalence classes. A migration must not pretend it can identify which historical key was intended for which colliding lock.

Keep the public credential separate from server-only combination data. Preserve the existing 1.7.5 protections, packet direction checks, and legacy combination migration. Bump protocol/save-schema versions as necessary for changed packet/NBT layouts, and reject incompatible clients clearly.

### 6.2 Pairing and copying as one transaction

Retain the existing acquisition rules unless correcting a demonstrated defect:

| Item/process | Inspected rule to preserve |
| --- | --- |
| Key Blank | Shaped recipe using four iron nuggets and one iron ingot; this recipe needs a crafting table because its pattern is three rows tall. |
| Paired Key | Special `locks:crafting_key` recipe using a blank and an unplaced lock or paired key; pairing fits the 2×2 grid. |
| Key Ring | Shaped recipe using four iron nuggets; built-in capacity is nine slots. |
| Master Key | Registered as a distinct universal key; no survival crafting recipe was present in the inspected recipe tree. Do not add one accidentally as part of ordinary key support. |

Check recipe serializer registration, resource IDs, tag reloads, conditional recipes, language strings, and tooltip instructions together. Keep the distinction between crafting a blank and pairing it clear. Where an installed recipe viewer supports special-recipe explanations, show a pairing/copying example without substituting static recipe output that loses the credential.

Preserve the simple recipe: exactly one occupied source slot plus one occupied blank slot; one blank is consumed and one new key is produced. Accept unplaced supported locks and already-paired ordinary keys. Reject extra sources, multiple blank slots, unrelated items, unpaired key sources, and malformed credentials.

Implement a single validated pairing plan used by output and remainder production. It must identify the source slot, one consumed unit, output credential, and one source remainder. Both source and new key must agree even if the executor asks for remainders before/after assembly or evaluates previews repeatedly.

Fix the remainder count: return **one** source item, preserving its metadata. Let the crafting executor retain any unconsumed N−1 items. Either explicitly support stackable third-party sources this way or reject them before crafting; never return the whole source stack as a remainder.

Make recipe evaluation side-effect-free. The difficult case is a newly created lock with no identity: simply deleting the current fallback would restore the earlier fresh-lock pairing bug. Initialize that source once through a server-controlled container/creation hook before output evaluation, or an explicit executor transaction that commits a matching result and remainder together. Cover inventory crafting, crafting tables, and the Create adapter. Do not store per-player mutable transaction state on the shared recipe singleton, generate unrelated IDs separately in output and remainder calls, or depend only on `onCraftedBy`, which machines may not call.

If an unsupported automation executor cannot honor this contract for an uninitialized source, refuse before consuming anything and document the requirement to use an initialized source. That is a fallback for unintegrated executors, not permission to leave the supported vanilla/Create routes broken.

Preserve source enchantments, name, owner data, supported third-party tags/capabilities, and open state. The new key receives the credential and only appropriate key metadata, not a copied lock's owner/enchantments or inventory contents. Test output-taking by normal click, shift-click, drag, and full-inventory cases; preview cancellation must not consume anything.

### 6.3 Create mechanical crafting

Add a narrowly scoped integration for the actual **selected key-pairing recipe**. At the successful craft commit, calculate the validated pairing result and recipe remainder once and emit both the new key and the original source. Preserve the source's complete supported metadata and count of one.

Do not give every lock/key a universal self-returning item remainder. That would affect unrelated upgrade or consumption recipes and could introduce duplication. Do not substitute every special recipe in Create; apply the adapter only where Locks owns the semantics.

Respect `allowRegularCraftingInCrafter` and recipe exclusion policies. Do not enable recipes the pack disabled. Handle stalled output, save/reload during crafting, and machine breakage without consuming twice or outputting the source twice. Test both supported Create families separately.

Until the adapter can safely support a particular installed Create version, exclude the affected pairing recipe from that automation route before it consumes inputs and show a precise compatibility diagnostic. This containment does not satisfy the release's advertised supported-version acceptance test.

### 6.4 Ring storage, serialization, and GUI

Fix `KeyRingInventory` as a real inventory contract:

- Enforce validity and item/slot limits inside capability insertion, not just GUI slots.
- Validate slot indexes and reject nonpositive extraction amounts without changing counts.
- Keep simulation read-only, including tags and cached state.
- Reject nested rings, blanks, picks, unrelated items, and malformed keys. Master Keys remain a separate explicit item, not an accidental wildcard ring entry.
- Decode bounded slots/counts and validate item identities. Duplicate slots, invalid indexes, malformed item data, or excess counts must not create usable credentials.
- Recover malformed/legacy contents without silently deleting legitimate items. Use a documented bounded recovery/quarantine path; do not spawn repeated overflow drops every load.
- Invalidate slot/credential caches whenever NBT is replaced or inventory contents change; a cached index must not outlive its backing list.
- Make all matching paths scan the validated logical inventory. Remove the raw-NBT `containsId` shortcut or delegate it to the same validator.

Because `getStackInSlot` currently deserializes a copy, audit every menu mutation that modifies a returned stack and merely calls `setChanged`. Partial shift-transfers of stackable tagged keys need an explicit writeback to avoid stale source contents. Test against Forge's actual `SlotItemHandler` behavior. [L-ringinv] [L-ringmenu] [F-slots]

Bind each open menu to an exact owned ring location and stable instance identity: player inventory/hand slot or Curios slot identifier plus index. Opening packets must carry the chosen slot identity; the client must not independently select “the first ring.” Re-resolve on server validity checks and before mutations. Close safely if the ring is dropped, swapped, removed, replaced, transferred, or its capability invalidates.

Prevent backing-ring movement through number-key swaps, offhand swaps, drag, shift-click, double-click collection, and throw actions while editing, or support those transitions with a provably safe rebind. Do not leave a detached item-stack reference writable after the player no longer owns it. Bounds-check quick-move indexes and preserve carried cursor items on closure.

Keep the existing nine-slot capacity unless intentionally changed elsewhere. Synchronize contents, model fill state, name, and tooltips after edits, reconnect, death/recovery, and Curios changes. Avoid redundant ring sounds during synchronization or mere slot-limit checks.

### 6.5 Fix the Curios shortcut and targeting

Handle the empty-hand air gesture through the correct client event and a small serverbound “open my equipped ring” request. The server must re-check sender, current menu state, sneaking, genuinely empty main hand, installed Curios integration, and the exact equipped ring selected by server policy. The client sends no inventory contents and cannot nominate another player's ring. Rate-limit repeated requests and reject invalid slot identities safely.

Do not hijack block clicks used for lock removal, ordinary chest opening, or itemless picking. Held-ring use should return an appropriate handled interaction result so processing cannot continue into an unintended second-hand action.

Retain the current principle that a worn ring does not automatically relock a chest as its owner tries to open it. Aim checks should resolve the actual target lock and obstruction/reach, not scan every loaded lock sharing an integer credential. Carry On's whole-inventory authorization remains intentional because its pickup gesture uses empty hands; reuse validation without imposing the normal aim requirement on that separate policy.

### 6.6 Deterministic key use

Resolve the applicable records and credential set before changing any state. If any record authorized by that action is locked, explicitly unlock the authorized target set; otherwise explicitly lock it. Do not independently toggle each record, and do not require the first encountered locked record to match before considering others.

Unmatched locks remain effective. Having one matching key never grants blanket access through another player's unmatched lock. An interaction should not open the inventory in the same action if another applicable record still denies it.

Deduplicate equal keys in rings and equal records across chunk indexes. Emit one meaningful result/sound per action. Master Key handling uses the same state-mutation service but bypasses ordinary credential matching by its explicit item identity.

Preserve the documented main-hand-first behavior unless the checkout already supports offhand credentials. If adding offhand support, resolve both hands once with explicit precedence and ensure Forge's two hand events cannot toggle twice. Document whichever contract ships, and test shields and unrelated offhand items.

Awareness plain-click access, sneak-empty-hand removal, held tools, Curios, and itemless picking must each retain an unambiguous gesture. Do not turn ring possession in an ordinary inventory slot into universal passive unlocking; current Carry On authorization is a separate context.

### 6.7 Placement, recovery, upgrades, and templates

Normalize the single stored lock stack **before** constructing its Lock and before copying it into a record. Keep record credential and recoverable-item credential consistent. Failed placement must not consume the held item; successful placement must not later drop an item with a different ID.

On loading an existing placed record, reconcile its recoverable item to a validated authoritative credential only where provenance is clear. Preserve all unrelated metadata. Do not silently replace malformed record credentials with zero or random values. Quarantine/report records that cannot be repaired safely.

For diamond-to-netherite upgrades, verify vanilla's NBT-copy behavior and implement an explicit upgrade policy if necessary:

- Preserve credential, custom name, legitimate enchantments, and supported metadata so existing keys still work.
- Update tier-derived pin count and other baked tier fields to the resulting tier's intended values.
- Preserve deliberate custom overrides only if the data model can identify them; do not confuse an old baked default with a user override.
- Consume one base, addition, and template exactly once. Neither the new Create remainder fix nor another key fix may make the base lock self-return here.

Audit anvil renaming/enchanting, grindstone behavior where applicable, creative copies, `/give`, loot/trade creation, removal/replacement, structure capture, and Carry On transfers. New independent locks receive new credentials; deliberate key copies and identity-preserving upgrades/moves do not.

In `StructureTemplateMixin`, copy the item stack for each placement as well as keeping lock objects independent. Preserve the documented randomization setting's credential semantics; ordinary relocking must not invoke that template randomization path. Ensure moved/captured records do not retain writable aliases or stale observers that update other records.

## 7. Verification and acceptance matrix

Use the repository's existing test constraints. The inspected `CLAUDE.md` specifies plain JUnit for pure data/policy classes and manual runtime QA for `ItemStack`, tags, menus, capabilities, and worlds; it does not provide a GameTest harness. Do not label mocked policy tests as live recipe/menu tests. If a newer checkout has a proper integration harness, use it.

Run the existing suite and the relevant build once changes are complete, then perform targeted multiplayer runtime validation. A dedicated-server title/Done smoke test verifies class loading, not gameplay correctness.

### 7.1 Automated policy/data tests

| Area | Required assertions |
| --- | --- |
| Credential codec | Valid legacy integer including 0/negative values; valid new UUID; missing, wrong type, oversized/malformed data; no cross-format accidental match. |
| Pairing plan | Exactly one source/blank slot; blank counts 1/64; reject multiple sources/blank slots; one-unit remainder; stable output/remainder identity. |
| State decision | Mixed locked/open states converge on one desired state; duplicates do not toggle twice; unmatched records remain blocking. |
| Commands | Normalized coordinates, predicates/counts, idempotent result semantics, region bounds/overflow, no duplicates from chunk indexes, all-or-nothing preflight. |
| Vault geometry | Axis X/Z; widths 1/2/3; lengths through each valid maximum; exact 81-member boundary; neighboring separate controllers; incomplete/invalid membership. |
| Persistence | Revision ordering, stale copy rejection, deletion tombstones, legacy migration, deep-copy isolation, metadata preserved across round-trips. |
| Sessions | Same record but new reset epoch rejects old pin packets; removed/replaced target rejects old session; menu/sequence checks stay intact. |

### 7.2 In-game crafting and key QA

Test on a dedicated server with two players, not only an integrated single-player world.

- Every built-in lock tier: craft blank → pair → place → unlock → relock → remove → replace; original key still works.
- Both 2×2 and 3×3 grids; fresh creative/given source placed directly into the grid without waiting for inventory tick.
- Copy from an existing key; shift-craft a stack of blanks; cancel previews; fill player inventory; switch grid layouts; rename/enchant sources.
- Tagged stackable third-party source: counts are conserved and each new key costs one blank.
- Invalid source/tag/NBT cases: reject safely, no source mutation, no fallback credential-zero key.
- Mechanical crafters in each supported Create version: source returns once; new key matches; regular-crafting-disabled setting respected; stalled output, chunk reload, and break-during-craft cause no loss or duplication.
- Pair a diamond lock before placement and after placement/removal; upgrade both to netherite. Compare pin count, credential, name, enchantments, and owner-related behavior.
- Held ring, Curios ring, direct key, wrong key, Master Key, and Awareness give consistent intended results.
- Ring GUI: every click/transfer mode, backing-ring swap/drop, multiple equipped rings, death/disconnect, full inventory, bad stored entries, partial transfers of stackable keys, cache refresh after NBT changes.
- Empty-hand Curios shortcut opens the correct ring; ordinary block clicks still perform their intended actions.
- Mixed/legacy overlapping records and duplicate keys cannot produce flip-flops or order-dependent authorization.
- Existing valid legacy keys work after save/restart, migration, Carry On movement, and supported structure-template operations.

### 7.3 Vault QA

For both supported Create families, test single-block, 1×1×3, 2×2×6, and 3×3×9 vaults, both horizontal axes, every outer face, controller/non-controller clicks, negative coordinates, and chunk boundaries.

| Scenario | Expected result |
| --- | --- |
| Place/key/pick/relock on any member | Exactly one intended target; whole vault protected; no accidental neighboring-vault protection. |
| Hopper, chute, funnel, mechanical arm, supported pipes | No insertion/extraction while locked; immediate normal transfer after unlocking. |
| Cached handler acquired before locking | Cannot transfer after lock/reset, including simulation and modifiable-handler attempts. |
| Create 6.x packager/stock logistics and item hatch | Cannot move items through a locked vault; unlocking invalidates stale inventory availability caches. |
| Wrench, adjacent vault addition, merge/split | No route extends or detaches an accessible portion of protected inventory. Same-topology reload still works. |
| Contraption assembly variants | Refused before capture/removal while a lock is attached; no missing/duplicate inventory or lock. |
| Controller/member unload or replacement | No crash, forced terrain load, or exposed temporary inventory; stale handlers rejected. |
| Restart with opposite chunk-load order | Identical lock state and credential; no ghost/duplicate record. |
| Create absent / Curios absent | Normal Locks gameplay and server startup work with no optional-class errors. |

Only include systems actually present in the tested Create version. Document unsupported third-party vault addons or alternate inventory APIs instead of claiming universal coverage from one successful funnel test.

### 7.4 Arena QA

- Plain chest, both halves of double chest, barrel, and Create vault.
- Functions with no player nearby, `/execute in` another dimension, relative/local coordinate contexts, command blocks, console, and scheduled functions.
- Repeated relock and ensure calls: record count and credentials stay constant; item and loot counts do not change unless the arena's refill function deliberately changes them.
- Player keeps a chest menu open during reset: cannot take new rewards through the old menu or stale packets.
- Player is one pin from completion during reset: the previous attempt cannot finish the new round.
- Automation obtained its handler while unlocked: reset immediately blocks further transfer.
- A player removes an ordinary open padlock: relock reports missing; ensure restores it. A fixed arena padlock cannot be removed by that gesture.
- Chest replacement/structure regeneration with delayed cleanup: final ensure survives and occurs only after reconstruction completes.
- Region intersects a lock spanning an extra chunk outside the selection: preflight includes that chunk and rejects safely if unavailable.
- Oversized regions, overflow, invalid item, unrecognized target, unavailable chunks, and non-op callers fail without partial changes.
- Save/restart and `/reload` preserve locks without duplicating bosses or rewards; example timer schedules exactly one future cycle.

Record exact versions, server/client logs, steps, expected/actual outcome, and any remaining limitations. Do not declare the three requested areas complete until their runtime matrix has passed.

## 8. Implementation order and final deliverables

1. **Reconcile the checkout.** Record the actual commit, release metadata, existing command/resolver work, supported loaders, and optional-mod versions. Convert this finding list into tracked implementation/checklist items.
2. **Repair key correctness first.** Unify credential validation; fix ring capability/menu handling, pairing conservation, Curios opening, and template stack isolation. Add compatible identity handling without breaking legacy pairs.
3. **Finish shared state/persistence guarantees.** Establish canonical revisions and session invalidation, guard cached inventory access, and ensure stored item metadata agrees with its lock.
4. **Implement the command API.** Reuse the shared target/mutation services, then validate real function/schedule and open-menu reset behavior.
5. **Implement Create adapters.** Full target resolution, live inventory guards, topology/movement checks, and recipe-specific mechanical-crafting remainders. Test both chosen version families.
6. **Ship the example and documentation.** Update README, CurseForge description, changelog, known-issues/QA report, configuration comments, and translations with one consistent version and truthful support claims.

Final repository deliverables:

- Compiling implementation with all required optional integration code packaged.
- Focused policy/codec/regression tests and a completed runtime QA report.
- `docs/commands.md` with grammar, dimensions, permission levels, return values, failure behavior, and copy-paste arena examples.
- `docs/create-compatibility.md` with exact tested versions, supported vault interactions, and the unlock/remove-before-rebuild/movement rule.
- `docs/key-system.md` documenting blanks, copying, rings, Curios gestures, Master Keys, upgrades, legacy compatibility, and malformed-data recovery.
- Runnable `examples/arena_reset_datapack/`, isolated from normal world progression and configurable to the pack author's coordinates/boss/loot system.
- Release notes separating fixes, new commands, compatibility, migration implications, and genuinely untested paths.

Completion means the user's arena can refill and relock unattended, Create vault contents cannot be extracted through another member or stale handler while locked, and a valid crafted/copied key remains valid through the supported lifecycle without loss, duplication, or inconsistent authorization.

## 9. Source map

All Locks and Create links below point to inspected commits. Forge documentation links describe the relevant platform contracts; verify exact runtime APIs against the artifact selected for implementation.

- **L-release:** [Locks 1.7.5 release commit and explicitly deferred work](https://github.com/otectus/locks-reforged/commit/51b7a7d93fffbeab4ee49883dc19b727c1b4273b)
- **L-build:** [Locks build/version configuration](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/gradle.properties)
- **L-placement:** [LockItem — placement, initialization order, baked length](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockItem.java#L112)
- **L-config:** [LocksServerConfig — lockable blocks and volume limits](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksServerConfig.java#L108)
- **L-tags:** [Default lockable block tag](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/resources/data/locks/tags/blocks/lockable.json)
- **L-capability:** [BaseContainerBlockEntity capability guard](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/BaseContainerBlockEntityMixin.java)
- **L-chestcap:** [ChestBlockEntity capability guard](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/ChestBlockEntityMixin.java)
- **L-respawn:** [Respawning Structures event integration](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java#L91)
- **L-keyrecipe:** [KeyRecipe — assembly and remaining items](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/recipe/KeyRecipe.java#L40)
- **L-keypairing:** [KeyPairing — accepted sources and slot-layout rules](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/recipe/KeyPairing.java#L29)
- **L-ringinv:** [KeyRingInventory — NBT storage, insertion, extraction](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/KeyRingInventory.java)
- **L-ringitem:** [KeyRingItem — raw matching and held use](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/KeyRingItem.java#L37)
- **L-curios:** [CuriosCompat — ring credential scanning](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/CuriosCompat.java#L15)
- **L-carryon:** [CarryOnCompat — authorization scope](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/CarryOnCompat.java#L109)
- **L-ringmenu:** [KeyRingContainer — validity, transfers, opening payload](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/container/KeyRingContainer.java#L57)
- **L-events:** [LocksForgeEvents — interaction, ring behavior, Curios shortcut](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java#L374)
- **L-lock:** [Lock — public credential, secret combination, state](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lock.java)
- **L-lockable:** [Lockable — stack storage, serialization, notifications](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lockable.java#L101)
- **L-upgrade:** [Netherite lock smithing recipe](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/resources/data/locks/recipes/netherite_lock.json)
- **L-handler:** [LockableHandler — indexing, reconciliation, dirtying](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/LockableHandler.java)
- **L-template:** [StructureTemplateMixin — independent placements and stack aliasing](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java#L99)
- **L-identity:** [LockingItem — legacy IDs, initialization, reads](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockingItem.java#L30)
- **L-network:** [LocksNetwork — protocol 4 and packet directions](https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/init/LocksNetwork.java)
- **C-vault:** [Create 6.x ItemVaultBlockEntity — controller, geometry, capability](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultBlockEntity.java)
- **C-vaultblock:** [Create 6.x ItemVaultBlock — wrenching and lifecycle](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultBlock.java)
- **C-mounted6:** [Create 6.x ItemVaultMountedStorage — raw storage capture](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultMountedStorage.java)
- **C-mounted5:** [Create 0.5.1.j MountedStorage — vault-specific storage access](https://github.com/Creators-of-Create/Create/blob/d39f89983a6c36dcacda6635c2094c826703ed49/src/main/java/com/simibubi/create/content/contraptions/MountedStorage.java)
- **C-crafter6:** [Create 6.x MechanicalCrafterBlockEntity — remainder handling](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/kinetics/crafter/MechanicalCrafterBlockEntity.java#L268)
- **C-crafter5:** [Create 0.5.1.j MechanicalCrafterBlockEntity — remainder handling](https://github.com/Creators-of-Create/Create/blob/d39f89983a6c36dcacda6635c2094c826703ed49/src/main/java/com/simibubi/create/content/kinetics/crafter/MechanicalCrafterBlockEntity.java#L261)
- **C-versioned:** [Create VersionedInventoryWrapper](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/inventory/VersionedInventoryWrapper.java)
- **C-packager:** [Create 6.x PackagerBlockEntity — inventory availability/transfer](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/packager/PackagerBlockEntity.java)
- **C-movement:** [Create 6.x public movement-check API](https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/api/contraption/BlockMovementChecks.java)
- **F-recipes:** [Forge 1.20.1 custom-recipe contract](https://docs.minecraftforge.net/en/1.20.1/resources/server/recipes/custom/)
- **F-caps:** [Forge 1.20.1 capability lifecycle contract](https://docs.minecraftforge.net/en/1.20.1/datastorage/capabilities/)
- **F-events:** [Forge 1.20.x PlayerInteractEvent — RightClickEmpty vs RightClickItem](https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/src/main/java/net/minecraftforge/event/entity/player/PlayerInteractEvent.java)
- **F-slots:** [Forge 1.20.x SlotItemHandler — explicit mutation/writeback](https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/src/main/java/net/minecraftforge/items/SlotItemHandler.java)

[L-release]: https://github.com/otectus/locks-reforged/commit/51b7a7d93fffbeab4ee49883dc19b727c1b4273b
[L-build]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/gradle.properties
[L-placement]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockItem.java#L112
[L-config]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/config/LocksServerConfig.java#L108
[L-tags]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/resources/data/locks/tags/blocks/lockable.json
[L-capability]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/BaseContainerBlockEntityMixin.java
[L-chestcap]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/ChestBlockEntityMixin.java
[L-respawn]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/RespawningStructuresCompat.java#L91
[L-keyrecipe]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/recipe/KeyRecipe.java#L40
[L-keypairing]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/recipe/KeyPairing.java#L29
[L-ringinv]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/KeyRingInventory.java
[L-ringitem]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/KeyRingItem.java#L37
[L-curios]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/CuriosCompat.java#L15
[L-carryon]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/compat/CarryOnCompat.java#L109
[L-ringmenu]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/container/KeyRingContainer.java#L57
[L-events]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/event/LocksForgeEvents.java#L374
[L-lock]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lock.java
[L-lockable]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/util/Lockable.java#L101
[L-upgrade]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/resources/data/locks/recipes/netherite_lock.json
[L-handler]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/capability/LockableHandler.java
[L-template]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/mixin/StructureTemplateMixin.java#L99
[L-identity]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/item/LockingItem.java#L30
[L-network]: https://github.com/otectus/locks-reforged/blob/51b7a7d93fffbeab4ee49883dc19b727c1b4273b/src/main/java/melonslise/locks/common/init/LocksNetwork.java
[C-vault]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultBlockEntity.java
[C-vaultblock]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultBlock.java
[C-mounted6]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/vault/ItemVaultMountedStorage.java
[C-mounted5]: https://github.com/Creators-of-Create/Create/blob/d39f89983a6c36dcacda6635c2094c826703ed49/src/main/java/com/simibubi/create/content/contraptions/MountedStorage.java
[C-crafter6]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/kinetics/crafter/MechanicalCrafterBlockEntity.java#L268
[C-crafter5]: https://github.com/Creators-of-Create/Create/blob/d39f89983a6c36dcacda6635c2094c826703ed49/src/main/java/com/simibubi/create/content/kinetics/crafter/MechanicalCrafterBlockEntity.java#L261
[C-versioned]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/inventory/VersionedInventoryWrapper.java
[C-packager]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/content/logistics/packager/PackagerBlockEntity.java
[C-movement]: https://github.com/Creators-of-Create/Create/blob/588124239141029c5321afd38d20c2eaf872b32b/src/main/java/com/simibubi/create/api/contraption/BlockMovementChecks.java
[F-recipes]: https://docs.minecraftforge.net/en/1.20.1/resources/server/recipes/custom/
[F-caps]: https://docs.minecraftforge.net/en/1.20.1/datastorage/capabilities/
[F-events]: https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/src/main/java/net/minecraftforge/event/entity/player/PlayerInteractEvent.java
[F-slots]: https://github.com/MinecraftForge/MinecraftForge/blob/1.20.x/src/main/java/net/minecraftforge/items/SlotItemHandler.java
