# Locks Reforged: administration guide

Arena resets with `/locks`, enchantment controls, and generated barrel and door locks. Minecraft 1.20.1 and Forge 47.x. These features were added in 1.8.0.

- [Lock records and keys](#lock-records-and-keys)
- [The `/locks` command](#the-locks-command)
- [Loaded chunks, budgets and boundaries](#loaded-chunks-budgets-and-boundaries)
- [What a reset does to players and blocks](#what-a-reset-does-to-players-and-blocks)
- [`ensure`, removed locks and arena design](#ensure-removed-locks-and-arena-design)
- [Enchantment controls](#enchantment-controls)
- [Generated locks: chests, barrels and doors](#generated-locks-chests-barrels-and-doors)
- [Configuration reference](#configuration-reference)
- [Upgrading from 1.7.x](#upgrading-from-17x)
- [Limits and compatibility boundaries](#limits-and-compatibility-boundaries)

## Lock records and keys

A placed lock is a **record**: a protected box of blocks (a chest, both halves of a double chest, both halves of a door, a barrel, or a free-form manual selection), plus the lock item and its state. Each record has two different numbers:

- The **record number** (`Record #57` in `/locks info`) identifies that placed record within its dimension. Commands count and deduplicate records by this number.
- The **key credential** is what keys and key rings carry. Two records can share a credential when a player pairs one key to several locks. Commands never print it.

Records may also carry an **origin**: `player`, `worldgen`, `command`, `structure_template`, or `legacy_unknown`. Locks saved before 1.8.0 have no origin and show as `legacy_unknown`. That means *unknown*, never "generated".

## The `/locks` command

Every subcommand requires permission level 2. That covers operators, the server console, RCON, command blocks and datapack functions; ordinary players cannot use any part of the tree, diagnostics included.

```text
/locks relock <pos> [keep|reroll]
/locks unlock <pos>
/locks query <pos> <exists|locked|unlocked|count>
/locks info <pos>

/locks area relock <from> <to> [keep|reroll]
/locks area unlock <from> <to>
/locks area preview <from> <to>

/locks ensure <pos> <lock_item>
```

Positions are normal block positions: absolute, `~` relative or `^` local, resolved from the command source's position and rotation. The command acts in the source's dimension, so `execute in minecraft:the_nether run locks ...` works on the Nether, and the same coordinates in two dimensions never refer to the same record. No player is needed.

A point command selects every record whose protected box contains the block, so either half of a double chest or a door finds the same record. A record that covers more blocks is changed as a whole, and `/locks info` shows its full bounds. Area commands are described [below](#loaded-chunks-budgets-and-boundaries).

| Command | What it does | Integer result |
| --- | --- | --- |
| `relock <pos>` or `relock <pos> keep` | Locks every record covering the block again and keeps its combination. | Records whose state changed: they were unlocked, or their door stood open. An already locked, closed record counts 0. |
| `relock <pos> reroll` | The same, and also gives each record a new combination. The key credential, tier, pin count, owner, enchantments and placement are kept, so existing keys still fit. | Records processed. A one-pin lock has only one possible combination; it keeps it and still counts. |
| `unlock <pos>` | Unlocks every record covering the block. It does not open inventories, resolve loot, start the minigame or hand out items, and it never forces a door open. | Records that were locked. |
| `query <pos> exists` | Is at least one record here? | `1` or `0`. |
| `query <pos> locked` | Is any record here locked? | `1` or `0`. |
| `query <pos> unlocked` | Are there records here, and are all of them unlocked? No record is **not** an unlocked lock. | `1` or `0`. |
| `query <pos> count` | How many distinct records cover the block? | The count. |
| `info <pos>` | Lists up to 8 records: record number, lock item, pin count, state, target kind (`single_chest`, `double_chest`, `barrel`, `door`, `custom`, or `unloaded` when part of the record is not loaded), origin, bounds, whether an Awareness owner is recorded, and each enchantment with its effective enabled or disabled status. It never shows the pin order, the key credential, the secret salt, the raw item data or an owner's UUID. | Records described. |
| `area relock <from> <to> [keep\|reroll]` | `relock` for every record wholly inside the region. | Sum of the point results. |
| `area unlock <from> <to>` | `unlock` for every record wholly inside the region. | Sum of the point results. |
| `area preview <from> <to>` | Changes nothing. Reports how many records lie wholly inside (locked and unlocked), and lists up to 8 records that cross the boundary and would be left alone. | Records eligible for change. |
| `ensure <pos> <lock_item>` | See [`ensure`](#ensure-removed-locks-and-arena-design). | Records relocked, or `1` when it created a lock; `0` when nothing was needed. |

**Result versus success.** `execute store result` stores the integer above. `execute store success` stores `1` whenever the command ran without an error, *including* when the result is 0. Errors are malformed arguments, an unloaded chunk, a position outside the world, an exceeded budget, an invalid record, or (for `ensure`) a target it cannot lock. An error stores success `0` and result `0`, and nothing is changed.

```mcfunction
execute store result score #changed arena run locks area relock 112 60 -40 128 72 -24
execute store success score #ok arena run locks area relock 112 60 -40 128 72 -24
```

**Feedback.** Each command sends one feedback message through the command source, so the usual feedback rules apply. Command blocks follow `commandBlockOutput`, datapack and scheduled functions produce no chat or log output, and changes made by operators or the console are logged like other admin commands. Queries, `info` and `preview` are never broadcast. A relock that changes nothing makes no sound and does not mark chunks for saving.

## Loaded chunks, budgets and boundaries

Commands **only act on chunks that are already loaded**. They never load or generate terrain and never add chunk tickets. Before anything changes, a command checks that:

- every chunk of the region, and every chunk a selected record occupies, is fully loaded. This includes a neighbouring chunk that holds the other half of a double chest;
- the region fits the budgets below;
- each selected record still protects at least one existing block.

If any check fails, the command reports the problem and changes **nothing**. For an unloaded chunk it names the chunk and dimension. Load the arena first: have players present, use your arena system's own loading, or add vanilla chunk tickets yourself. A ticket added with `forceload add` loads its chunk on a later tick, not during the command, so add the tickets, run the reset a moment later, then remove them:

```mcfunction
# locks_demo:load_and_reset
execute in minecraft:overworld run forceload add 112 -40 128 -24
schedule function locks_demo:reset_and_release 2s replace

# locks_demo:reset_and_release
function locks_demo:reset
execute in minecraft:overworld run forceload remove 112 -40 128 -24
```

Both functions are in the [example datapack](../examples/arena_reset_datapack/README.md).

Area endpoints are **inclusive** and may be given in either order. An area command only touches records whose **whole** protected box lies inside the region. A double chest or door leaf that crosses the region's edge is excluded, never half-changed; `area preview` lists such records so you can widen the region.

| Budget (server config, `[Commands]`) | Default | Hard maximum |
| --- | --- | --- |
| `Max Region Volume` (blocks, inclusive) | 1,048,576 | 16,777,216 |
| `Max Region Chunks` (chunk columns touched) | 64 | 1,024 |
| `Max Affected Records` (per command) | 1,024 | 16,384 |

Commands find records through the chunks' own lock lists, never by visiting every block, so a full-size region resolves almost instantly. Split very large arenas into several regions, for example several lines of one function.

This is not a transaction across chunk files. Normal saving gives no such guarantee. It does guarantee that a refused command changes nothing, and if an unexpected error stops a command part-way, the error says how many records had already changed.

## What a reset does to players and blocks

An arena reset takes effect even while somebody is using the arena.

- **Players picking a lock.** Every explicit `relock` or `unlock` ends all picking sessions on that record, for every player, even when the record was already locked and keeps its combination. Each record carries a session revision that changes with every reset, and a pin attempt or a late packet from before the reset is refused instead of finishing the old session, charging pick durability or reopening the lock. A config reload that changes which enchantments apply also ends open sessions, because a session caches the lock's enchantment levels.
- **Players with the inventory open.** When a reset newly locks a chest, double chest or barrel, anyone viewing it has the screen closed. Their cursor stack goes back to them through the normal close. Beyond that, a chest-style view stops working the moment its inventory is locked against the viewer, by anyone and by any means: the server refuses further slot clicks, including a click already in flight, and closes the screen on the next tick. Only views of that exact inventory close; a crafting table or a chest next door stays open. The Awareness owner keeps their own view, as at the block. Supported views are vanilla chest-style menus: chests, trapped chests, double chests, barrels, and modded containers that reuse the vanilla chest menu. Other menu types are only protected against being opened.
- **Pipes and other automation.** A container stops serving items to hoppers and to capability lookups while locked. When it becomes locked, the item handler other mods may have cached is revoked, and access returns once it is unlocked.
- **Doors.** Relocking always closes an open door, even when its lock already reports locked, with the normal sound and game event. A locked door hears no redstone and stores no power. Unlocking only releases the lock; the door then reacts to redstone exactly as vanilla would, so a door with a powered button or lever next to it opens, and an unpowered door stays shut.

`relock` never creates a missing lock, never duplicates one, never rerolls unless asked, never changes a key, never takes items from anyone, and never refills a chest or resets a boss. Run your loot and boss reset first, then relock.

## `ensure`, removed locks and arena design

`/locks ensure <pos> <lock_item>` is the explicit recovery path for an arena whose reset replaced a chest and with it the old lock.

- The lock item is checked every time, even when a lock already exists. It must be a registered lock item, including custom lock types; air, lock picks, other items and malformed ids are refused.
- If any record covers the block, it is locked again, exactly like `relock keep`, and **the existing lock wins**: its tier, enchantments, key credential and combination are kept.
- Only when no record covers the block does it create **one plain lock** of that item on a supported target: a single chest, a double chest whose halves match, a barrel, or a door leaf. Either half of a double chest or door may be given. The whole target must be loaded, must not partly overlap another lock, and must be lockable under `Lockable Blocks`, `Lockable Tags` and `Max Lockable Volume`. It does not roll any chance and needs no loot table. A new lock on a door closes it.
- **A created lock is a new lock with a new key credential.** No command can recover the identity or combination of a record that was deleted, so keys made for the old lock will not open the new one. The command says so when it creates one.

The existing `Allow Removing Locks` option (on by default) lets players take an *unlocked* lock off with an empty hand while sneaking. A removed lock no longer exists, so `relock` cannot restore it. For arenas, either run `ensure` for each lock position in the reset function, or turn `Allow Removing Locks` off if no lock on the server should ever be removable. Locks Reforged never changes that setting for you.

A runnable example is in [`examples/arena_reset_datapack/`](../examples/arena_reset_datapack/README.md).

## Enchantment controls

All of these settings live in the per-world server config, `<world>/serverconfig/locks-server.toml`, except `Generation Enchant Chance`, which stays in `config/locks-common.toml` where it always was.

### Enabled or disabled

An enchantment is **effectively enabled** only when `Enable Locks Enchantments` (the new master switch) **and** its own existing `Enable ...` switch are both true. A disabled enchantment:

- never enters any random acquisition pool: the enchanting table, loot, librarian books, wandering-trader locks or generated locks;
- has **no effect** on existing locks, lock picks or books, including ones created with commands or by other mods. With Shocking disabled, the "every lock shocks" option (`Shocking Requires Enchantment = false`) does nothing either;
- cannot be newly added or raised at an anvil, including in creative mode and book-on-book merges. Repairing, renaming or combining an item that already carries it still works and keeps its NBT;
- keeps its registry entry, and every item keeps its saved enchantment. Turning it back on restores the effect, and no inventory is ever cleaned.

Items carrying a disabled enchantment show a short grey tooltip line, "Disabled on this server: ...". It is hidden from the floating lock HUD when `Hide HUD Enchantments` is on.

### How often enchantments appear

Frequency and strength are separate. Effect strength (`[Enchantments."Lock Pick"]`, `[Enchantments.Shocking]`) is unchanged. Frequency is set per acquisition source and per enchantment:

```text
effective weight = source baseline weight × source Appearance Multiplier × enchantment Acquisition Weight Multiplier
```

| Source (`[Enchantments.Acquisition.<source>]`) | Covers | Baseline |
| --- | --- | --- |
| `enchanting_table` | Enchanting-table offers for locks, lock picks and books | Rarity weight (weighted) |
| `random_loot` | `enchant_with_levels` and `enchant_randomly` loot functions, including random enchanted books | Rarity weight for `enchant_with_levels`; equal for `enchant_randomly` |
| `villager_books` | Newly generated librarian enchanted-book offers | Equal (vanilla picks uniformly) |
| `wandering_trader_locks` | Enchantments on newly generated wandering-trader lock offers | Rarity weight |
| `generated_locks` | Enchantments on locks placed by world generation | Rarity weight |

Each source has `Enabled` (default `true`) and `Appearance Multiplier` (default `1.0`). `[Enchantments.Acquisition."Acquisition Weight Multipliers"]` has one multiplier per enchantment, default `1.0`. Multipliers are finite values from 0.0 to 100.0, and an invalid value is logged and treated as 1.0.

- **A multiplier is a weight, not a percentage.** A candidate's chance is its weight divided by the total weight of every candidate in that pool. With weights 1 and 3, the two are chosen about 25% and 75% of the time. Multiplying every candidate by the same factor changes nothing. Vanilla and other mods' enchantments keep their odds relative to each other.
- **0 means never randomly acquired**, without touching the effect on items that already have it. A source's `Enabled = false` removes all Locks Reforged enchantments from that source only. Neither setting disables an effect; only the `Enable ...` switches do.
- **Absolute frequency** for generated locks is `Generation Enchant Chance`, rolled once per generated lock, as before. For wandering-trader locks it is the new `Lock Enchant Chance` (default `1.0`, keeping the old always-enchanted offers). A trader lock that ends up unenchanted is sold at its plain base price without the enchantment surcharge. Whether traders sell locks at all is still `[Trades."Wandering Trader"] Enable Wandering Trader Lock Trades`.
- At the defaults every source offers the same enchantments with the same odds as before. The enchanting table, loot functions, librarian books and trader offers also keep vanilla's exact random sequence.
- Settings apply to **future** rolls only. Explored loot, placed locks and saved villager trades are never rerolled. Commands, `/give` with NBT, `set_enchantments` and other fixed datapack items are administrator-authored and are never filtered; disabled effects on them stay inert.

### Reloading

Forge reloads a config file when it notices that the file changed on disk. Some editors save by replacing the file, which Forge may not notice; if a change does not take effect, save the file in place or restart. `/reload` reloads datapacks, not TOML files. When the server config reloads, the enchantment policy is rebuilt and swapped in as a whole, connected clients receive the new values through Forge's normal server-config sync (used only for tooltips and similar presentation; the server never trusts them), and picking sessions end if an enchantment was switched on or off. The policy resets when the world closes, so a second world opened in the same game never inherits the first world's settings.

## Generated locks: chests, barrels and doors

These switches live in `config/locks-common.toml` under `[Generation Targets]`. On a server, the server's copy decides. They control **automatic generation only**, never manual placement, locks that already exist, or `/locks ensure`. They apply to chunks generated from now on, and to Respawning Structures respawns.

| Setting | Default | Meaning |
| --- | --- | --- |
| `Chests.Generate Chest Locks` | `true` | Lock eligible generated chests: those with an unresolved loot table. Unchanged behaviour. |
| `Lock Generation Chance` (top level) | `1.0` | Base chance for eligible containers. Existing key and value kept. |
| `Barrels.Generate Barrel Locks` | **`true`** | Lock eligible generated barrels. |
| `Barrels.Barrel Generation Chance` | `-1.0` | `-1` inherits `Lock Generation Chance`; otherwise a chance from 0 to 1. |
| `Barrels.Barrel Requires Loot Table` | `true` | Like chests, only barrels with an unresolved loot table. `false` also locks other barrels found during generation and respawns, never player-placed ones; they use the random `Generated Locks` pool. |
| `Doors.Generate Door Locks` | **`false`** | Lock doors in generated structures. **Off by default.** Turning it on can shut players without lock picks out of village houses and similar buildings. |
| `Doors.Door Generation Chance` | `0.10` | Per door leaf, rolled once when it is generated. |
| `Doors.Door Structure Only` | `true` | Only doors inside the pieces of generated structures. `false` also includes doors placed by other generation features. |
| `Doors.Door Generated Locks` / `Door Generated Lock Weights` | wood, copper, iron / 4, 3, 1 | The door tier pool. Doors have no loot to value. |
| `Doors.Door Structure Allowlist` / `Denylist` | empty | Empty allowlist means every structure. Deny entries win. |
| `Generation Dimension Denylist` | empty | No automatic locks in these dimensions. |
| `Container Loot Table Denylist` | empty | Chests and barrels with these loot tables never get a generated lock, for example starter or reward chests. |

The block tag **`locks:generation_blacklist`** (empty by default) excludes block types from all automatic generation, whatever the category. List entries use explicit, documented matching, never substring guesses: an exact id `namespace:path`, a prefix ending in `*` (`mymod:chests/rewards/*`, `mymod:*`), and for the structure lists a structure tag `#namespace:tag` (`#minecraft:village`). An invalid entry is logged once per load, naming the key and the value.

**Chests and barrels.** Barrels are `BarrelBlock` blocks and blocks in the tag **`locks:barrel_targets`** (empty by default). Either way the block must hold a loot-container block entity; a tag alone never qualifies a block. A barrel lock protects the barrel's own block, on whichever of its six faces it opens toward, including up and down. The tier comes from the container's own loot table through the existing loot-value estimate. The loot itself is never unpacked or changed, low-value containers still get no lock, and when no estimate is available the random `Generated Locks` pool is used. A joined double chest gets one lock covering both halves, owned by its left half, so the neighbouring chunk never rolls it again. Lootr containers are always single targets. This is decided per block (a block from the `lootr` namespace) and no longer by whether Lootr is installed, so an ordinary double chest in a Lootr pack keeps one joined lock. A Locks lock stays shared world state; Lootr does not make it per-player.

**Doors.** Each door leaf gets at most one record, covering both halves, so a pair of doors is two separate locks. Discovery runs once per newly generated chunk at the last decoration step. With door generation off it reads nothing; with structure-only eligibility it skips chunks that no qualifying structure piece touches, uses the pieces' actual bounding boxes rather than a structure's overall box, and skips chunk sections whose palette contains no door. Doors of any facing, hinge, open or closed state and power state are supported; an open or powered door is closed and unpowered as it is locked, before anyone can reach it. Vanilla and modded doors built on the vanilla `DoorBlock` work. Multi-block door systems that bypass the vanilla door state need their own compatibility work. A locked door can be picked or opened with its key from either side; the lock model sits on the face toward where the door was placed from. Villagers, redstone and, with `Protect Lockables` on, door-breaking zombies cannot get through it while it is locked.

Generated locks are created on world-generation threads (including under C2ME) from an immutable copy of the settings. Locks queued on a chunk that is still generating are saved with that chunk, so a server stop does not lose a lock that was already rolled, and they join the live world on the server thread.

**Respawning Structures.** When that mod respawns a structure, Locks Reforged applies the same rules to the structure's piece boxes. A generated or template lock on a target that is still the same target is relocked with a fresh combination (same record, same key). If its target was replaced, only that record is removed, without dropping an item, and the new target generates normally. A pre-1.8 lock of unknown origin on an unchanged target is only relocked, never removed. Player and command locks, and locks reaching outside the regenerated footprint, are left alone, and repeated respawns never stack locks.

## Configuration reference

| Option | File | Default | Applies to | Notes |
| --- | --- | --- | --- | --- |
| `Enable Locks Enchantments` | server, `[Enchantments]` | `true` | effects and acquisition | New master switch; AND-ed with each `Enable ...`. |
| `Enable Shocking` ... `Enable Last Catch` | server, `[Enchantments]` | `true` | effects and acquisition | Existing keys, unchanged. |
| `<source>.Enabled` | server, `[Enchantments.Acquisition.<source>]` | `true` | random acquisition only | Never disables an effect. |
| `<source>.Appearance Multiplier` | same | `1.0` | random acquisition only | A weight, 0 to 100. |
| `Acquisition Weight Multipliers.<enchantment>` | server | `1.0` | random acquisition only | A weight, 0 to 100; 0 means never randomly acquired. |
| `wandering_trader_locks.Lock Enchant Chance` | server | `1.0` | new trader lock offers | Unenchanted offers use the base price. |
| `Generation Enchant Chance` | common, top level | `0.4` | generated locks | Existing key, existing file. |
| `Max Region Volume`, `Max Region Chunks`, `Max Affected Records` | server, `[Commands]` | 1,048,576 / 64 / 1,024 | `/locks` | Hard maximums 16,777,216 / 1,024 / 16,384. |
| `Generate Chest Locks` ... `Door Structure Denylist` | common, `[Generation Targets]` | see [above](#generated-locks-chests-barrels-and-doors) | future generation and respawns | Never manual placement or `ensure`. |
| `locks:generation_blacklist` | block tag (datapack) | empty | automatic generation | `/reload` applies tag changes. |
| `locks:barrel_targets` | block tag (datapack) | empty | barrel targets | The block entity must also be a loot container. |

Server config changes reload while the server runs ([see above](#reloading)). Common config changes affect generation from the next generated chunk. Tag changes apply after `/reload`.

## Upgrading from 1.7.x

- Existing config keys, values, registry ids, the `locks:lock_chests` feature, the `locks:chest` placement and saved locks all keep working. New keys are added with their defaults on first start.
- **Barrels are locked by default from now on**, for newly generated chunks only. **Doors stay unlocked** unless you enable them.
- Nothing is rescanned or relocked when you install the update or change a setting. Already explored areas keep exactly the locks they had.
- Saved locks gain no origin until something creates a new record; old records show `legacy_unknown`.
- Enchantment frequency defaults reproduce the previous behaviour. Effect strength is untouched.
- Network protocol stays `4`: no packet changed. A 1.7.5 client can still join a 1.8.0 server, but updating both is recommended.
- Saves written by 1.8.0 add only optional tags, which 1.7.5 ignores. Going back to 1.7.5 is not a tested or supported path.

## Limits and compatibility boundaries

- Commands never load chunks; arenas must be loaded when a reset runs.
- No command can restore a deleted record's identity or combination; `ensure` creates a new lock.
- Open-view protection covers vanilla chest-style menus. Other mods' custom container menus need an adapter.
- A mod that cached the resolved item-handler object itself, rather than Forge's capability optional, is outside what revoking can reach.
- Mods that replace blocks directly, or break them through means other than the vanilla door-breaking AI, are not covered by the zombie door guard.
- Respawning Structures support follows that mod's `forge1.20.1` callback API (`StructureRespawnEvents.AFTER_RESPAWN_EVENT`, version 4.4). If its API changes, the integration logs a warning and stays off.
