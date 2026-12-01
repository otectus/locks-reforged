# Locks Reforged: administration guide

Arena resets with `/locks`, enchantment controls, and generated chest, barrel and door locks, including the loot containers of modded structures. Minecraft 1.21.1 and NeoForge 21.1.x. These features were added in 1.8.0; 1.8.2 refined the command results and target selection, added fixed (non-removable) locks and Create vault support. They match Locks Reforged 1.8.2 for Forge 1.20.1; where NeoForge 1.21.1 works differently, this guide says so.

Companion references: [`/locks` command reference](commands.md), [Create compatibility](create-compatibility.md), [keys, key rings and credentials](key-system.md).

- [Lock records and keys](#lock-records-and-keys)
- [The `/locks` command](#the-locks-command)
- [Loaded chunks, budgets and boundaries](#loaded-chunks-budgets-and-boundaries)
- [What a reset does to players and blocks](#what-a-reset-does-to-players-and-blocks)
- [`ensure`, removed locks and arena design](#ensure-removed-locks-and-arena-design)
- [Enchantment controls](#enchantment-controls)
- [Generated locks: chests, barrels and doors](#generated-locks-chests-barrels-and-doors)
- [Configuration reference](#configuration-reference)
- [Upgrading from 1.8.0 or 1.8.1](#upgrading-from-180-or-181)
- [Upgrading from 1.7.x](#upgrading-from-17x)
- [Limits and compatibility boundaries](#limits-and-compatibility-boundaries)

## Lock records and keys

A placed lock is a **record**: a protected box of blocks (a chest, both halves of a double chest, both halves of a door, a barrel, a whole Create vault, or a free-form manual selection), plus the lock item and its state. Each record has two different identities:

- The **record number** (`Record #57` in `/locks info`) identifies that placed record within its dimension. Commands count and deduplicate records by this number.
- The **key credential** is what keys and key rings carry. Two records can share a credential when a player pairs one key to several locks. Commands never print it. Locks made before 1.8.2 keep their integer credentials; new locks get 128-bit ones. See [keys, key rings and credentials](key-system.md).

Records may also carry an **origin**: `player`, `worldgen`, `command`, `structure_template`, or `legacy_unknown`. Locks saved before 1.8.0 have no origin and show as `legacy_unknown`. That means *unknown*, never "generated".

Since 1.8.2 a record also has a **removal policy** (removable, or fixed with `/locks ensure ... removable false`) and a persisted **revision** that grows with every saved change. A record spanning more than one chunk is also kept in the dimension's `data/locks_records.dat`, which decides between saved copies after a restart; see [Persistence across chunks](#persistence-across-chunks).

## The `/locks` command

Every subcommand requires permission level 2. That covers operators, the server console, RCON, command blocks and datapack functions; ordinary players cannot use any part of the tree, diagnostics included. The complete reference, with every result and failure, is [`docs/commands.md`](commands.md).

```text
/locks relock <pos> [keep|reroll]
/locks unlock <pos>
/locks query <pos> [locked|unlocked|present|exists|count]
/locks info <pos>

/locks area relock <from> <to> [keep|reroll]
/locks area unlock <from> <to>
/locks area query <from> <to> [locked|unlocked|present|exists|count]
/locks area preview <from> <to>

/locks ensure <pos> <lock_item> [removable <true|false>]

/locks inspect door <pos>
/locks inspect create

/locks generation inspect <pos>
/locks generation stats [dimension]
/locks generation explain-loot <loot_table>
```

Positions are normal block positions: absolute, `~` relative or `^` local, resolved from the command source's position and rotation. The command acts in the source's dimension, so `execute in minecraft:the_nether run locks ...` works on the Nether, and the same coordinates in two dimensions never refer to the same record. No player is needed.

A position selects its **whole logical target**: either half of a double chest selects both, any block of a door its whole door, any block of a Create vault the whole vault. Every record touching the target is acted on, including an older lock that covers only part of it, and a record covering more blocks is changed as a whole.

| Command | What it does | Integer result |
| --- | --- | --- |
| `relock <pos> [keep]` | Locks every record on the target again and keeps its combination. Fails when there is none. | Records locked afterwards, including ones that already were. |
| `relock <pos> reroll` | The same, and gives each record a new combination. Credential, tier, pin count, owner, enchantments and placement are kept, so keys still fit. | Records locked afterwards. |
| `unlock <pos>` | Unlocks every record on the target. Never opens an inventory, resolves loot, starts the minigame, hands out items or forces a door open. Fails when there is none. | Records unlocked afterwards. |
| `query <pos> [locked\|unlocked\|present]` | Counts records on the target in that state (`locked` when omitted). `exists` answers 1/0, `count` equals `present`. | The count; 0 is an ordinary answer. |
| `info <pos>` | The resolved target (for a vault its size, controller and axis), availability problems, and up to 8 records with number, item, pin count, state, target kind, origin, bounds, coverage, credential format, removal policy, Awareness owner and enchantments. Never shows pin orders, credentials, the salt, raw item data or owner UUIDs. | Records described. |
| `area relock\|unlock <from> <to>` | The point command for every record whose footprint intersects the region; records reaching outside it are changed whole. | Records in the requested state afterwards. |
| `area query <from> <to> [predicate]` | Counts records intersecting the region. | The count. |
| `area preview <from> <to>` | Changes nothing; reports the records intersecting the region and lists the ones reaching outside it. | Records found. |
| `ensure <pos> <lock_item> [removable <bool>]` | See [`ensure`](#ensure-removed-locks-and-arena-design). | Records locked on the target (1 when it created one). |
| `inspect door`, `inspect create` | Read-only diagnostics for door locks and the Create integration. | See there. |
| `generation inspect`, `stats`, `explain-loot` | Read-only diagnostics for automatic lock generation. See [Diagnostics](#diagnostics). | See there. |

**Result versus success.** `execute store result` stores the integer above. `execute store success` stores `1` whenever the command ran without an error, *including* a query answering 0. Errors are malformed arguments, no lock to act on, a target or record that is only partly loaded, a position outside the world, an exceeded budget, an invalid record, a lock of a different type for `ensure`, or a door that would not close. An error stores success `0` and result `0`, and nothing is changed.

```mcfunction
execute store result score #locked arena run locks area relock 112 60 -40 128 72 -24
execute store success score #ok arena run locks area relock 112 60 -40 128 72 -24
```

**Feedback.** Each command sends one feedback message through the command source, so the usual feedback rules apply. Command blocks follow `commandBlockOutput`, datapack and scheduled functions produce no chat or log output, and changes made by operators or the console are logged like other admin commands. Queries, `info` and `preview` are never broadcast. A relock that changes nothing makes no sound and does not mark chunks for saving.

## Loaded chunks, budgets and boundaries

Commands **only act on chunks that are already loaded**. They never load or generate terrain and never add chunk tickets. Before anything changes, a command checks that:

- every chunk of the region, every chunk of the target, and every chunk a selected record occupies is fully loaded. This includes a neighbouring chunk that holds the other half of a double chest, and the chunks of a record that reaches outside the region;
- the region fits the budgets below;
- each selected record still protects at least one existing block.

If any check fails, the command reports the problem and changes **nothing**. A query on a target that is only partly loaded fails too, instead of answering a misleading 0. For an unloaded chunk the message names the chunk and dimension. Load the arena first: have players present, use your arena system's own loading, or add vanilla chunk tickets yourself. A ticket added with `forceload add` loads its chunk on a later tick, not during the command, so add the tickets, run the reset a moment later (for example with `schedule function`), then remove them.

Area endpoints are **inclusive** and may be given in either order. An area command acts on every record whose protected footprint **intersects** the region. A record that reaches outside the region (a double chest across its edge, a large door) is acted on whole, never half-changed, after its whole footprint passed the checks above; `area preview` lists such records and marks any whose chunks are not all loaded.

| Budget (server config, `[Commands]`) | Default | Hard maximum |
| --- | --- | --- |
| `Max Region Volume` (blocks, inclusive) | 1,048,576 | 16,777,216 |
| `Max Region Chunks` (chunk columns touched) | 64 | 1,024 |
| `Max Affected Records` (per command) | 1,024 | 16,384 |

Commands find records through the chunks' own lock lists, never by visiting every block, so a full-size region resolves almost instantly. Split very large arenas into several regions, for example several lines of one function.

This is not a transaction across chunk files. Normal saving gives no such guarantee. It does guarantee that a refused command changes nothing, and if an unexpected error stops a command part-way, the error says how many records had already changed.

### Persistence across chunks

A record spanning two or more chunks is saved in each of them. Since 1.8.2 the dimension's `data/locks_records.dat` also holds the authoritative copy of every such record with its revision, and remembers deleted ones until every chunk they touched has been saved without them. When a chunk loads, an older copy of a record never replaces newer state, and a copy of a deleted or moved record is dropped, whatever order the chunks load in after a restart. Copies that disagree without either being newer (saves made before 1.8.2) are reported in the log, and the one in use is kept. Removing a lock no longer loads its other chunks to delete their copies.

## What a reset does to players and blocks

An arena reset takes effect even while somebody is using the arena.

- **Players picking a lock.** Every explicit `relock` or `unlock` ends all picking sessions on that record, for every player, even when the record was already locked and keeps its combination. Each record carries a session revision that changes with every reset, and a pin attempt or a late packet from before the reset is refused instead of finishing the old session, charging pick durability or reopening the lock. A config reload that changes which enchantments apply also ends open sessions, because a session caches the lock's enchantment levels.
- **Players with the inventory open.** When a reset newly locks a container, anyone viewing it has the screen closed. Their cursor stack goes back to them through the normal close. Beyond that, a view stops working the moment its inventory is locked against the viewer, by anyone and by any means: the server refuses further slot clicks, including a click already in flight, and closes the screen on the next tick. Only views of that exact inventory close; a crafting table or a chest next door stays open. The Awareness owner keeps their own view, as at the block. Covered views: chests, trapped chests, double chests (either half locked), barrels, modded containers that reuse the vanilla chest menu, hoppers, dispensers, droppers and shulker boxes. Other menu types are only protected against being opened. Create vaults have no screen.
- **Pipes and other automation.** A locked container offers no item handler to new lookups, and every handler it handed out earlier, including one another mod fetched while it was unlocked and kept, re-checks the lock on every operation, so it stops moving items the moment the container is locked and works again once it is unlocked. *NeoForge*: every lock change also invalidates the block capabilities over the lock, so mods holding a `BlockCapabilityCache` (Create's and most other mods' automation) fetch the handler again. A hopper also cannot reach a locked half of a double chest through its open half. Create vaults are covered the same way; see [Create compatibility](create-compatibility.md).
- **Doors.** Relocking always closes an open door, even when its lock already reports locked, with the normal sound and game event. A locked door hears no redstone and stores no power. Unlocking only releases the lock; the door then reacts to redstone exactly as vanilla would, so a door with a powered button or lever next to it opens, and an unpowered door stays shut.

`relock` never creates a missing lock, never duplicates one, never rerolls unless asked, never changes a key, never takes items from anyone, and never refills a chest or resets a boss. Lock first, then refill: the [example datapack](../examples/arena_reset_datapack/README.md) relocks before it puts new rewards in.

## `ensure`, removed locks and arena design

`/locks ensure <pos> <lock_item> [removable <true|false>]` makes sure a target is protected by a locked lock of a given type. It is the recovery path for an arena whose reset replaced a chest, and with it the old lock.

- The lock item is checked every time, even when a lock already exists. It must be a registered lock type, including custom lock types; air, lock picks, other items and malformed ids are refused, even if they carry lock-shaped data.
- The whole target is resolved and checked before anything is written.
- If records are already on the target and **all of them are of the requested type**, they are locked again, exactly like `relock keep`, and kept as they are: tier, enchantments, key credential and combination.
- A record of **a different type** on the target is a conflict: the command fails, names the record and changes nothing. It never replaces or "upgrades" a lock, which would silently break its keys.
- Only when no record is on the target does it create **one plain lock** of that item, through the same validated placement as a player's: a single chest, a double chest whose halves match, a barrel, a door leaf, a recognised **modded door** as a whole (closed and verified first, as with `/locks inspect door`), or a complete **Create vault**. The whole target must be loaded, must not partly overlap another lock, and must be lockable under `Lockable Blocks`, `Lockable Tags` and the volume limits. It rolls no chance, needs no loot table, takes nothing from a player and drops nothing.
- **A created lock is a new lock with a new key credential.** No command can recover the identity or combination of a record that was deleted, so keys made for the old lock will not open the new one. The command says so when it creates one.
- **`removable false`** fixes the target's lock in place: it can still be picked, unlocked and relocked, but players cannot take it off with sneak + empty hand, Carry On cannot carry it away, and contraptions cannot move it. `removable true` releases it. Without the argument, existing locks keep their policy and a new lock is removable. Repeated calls create nothing new, play no sound when the lock was already locked and drop nothing.

The existing `Allow Removing Locks` option (on by default) lets players take an *unlocked* lock off with an empty hand while sneaking; when it is off, no lock can be removed, fixed or not. For arenas you no longer need to turn it off for the whole server: make the arena's locks fixed with `ensure ... removable false`. A lock that was removed anyway no longer exists, so `relock` cannot restore it; `ensure` creates a new one.

Two kinds of arena reset:

| Your arena | Use |
| --- | --- |
| The chest stays in place; contents and boss are refreshed | `relock` (or `ensure`, which relocks the existing lock). Keys keep working. |
| The chest, structure or padlock is removed and rebuilt | `ensure` after the rebuild completed, with the arena's fixed tier. The new lock has a new credential. |

If the rebuild runs over several ticks, run the final `ensure` after it has completed and any lock cleanup has run, and keep players out until then.

A runnable example is in [`examples/arena_reset_datapack/`](../examples/arena_reset_datapack/README.md).

## Enchantment controls

All of these settings live in the server config, `config/locks-server.toml` (a copy placed in `<world>/serverconfig/` overrides it for that world), except `Generation Enchant Chance`, which stays in `config/locks-common.toml` where it always was.

### Enabled or disabled

An enchantment is **effectively enabled** only when `Enable Locks Enchantments` (the new master switch) **and** its own existing `Enable ...` switch are both true. A disabled enchantment:

- never enters any random acquisition pool: the enchanting table, loot, librarian books, wandering-trader locks or generated locks;
- has **no effect** on existing locks, lock picks or books, including ones created with commands or by other mods. With Shocking disabled, the "every lock shocks" option (`Shocking Requires Enchantment = false`) does nothing either;
- cannot be newly added or raised at an anvil, including in creative mode, book-on-book merges and other mods' anvil recipes. Repairing, renaming or combining an item that already carries it still works and keeps its data;
- keeps its enchantment definition (enchantments are datapack entries in 1.21), and every item keeps its saved enchantment. Turning it back on restores the effect, and no inventory is ever cleaned.

Items carrying a disabled enchantment show a short grey tooltip line, "Disabled on this server: ...". It is hidden from the floating lock HUD when `Hide HUD Enchantments` is on.

### How often enchantments appear

Frequency and strength are separate. Effect strength (`[Enchantments."Lock Pick"]`, `[Enchantments.Shocking]`) is unchanged, and an effect reads its level through the item's normal enchantment hook, so other mods that modify enchantment levels affect Locks Reforged enchantments as they affect vanilla ones. Frequency is set per acquisition source and per enchantment:

```text
effective weight = source baseline weight × source Appearance Multiplier × enchantment Acquisition Weight Multiplier
```

| Source (`[Enchantments.Acquisition.<source>]`) | Covers | Baseline |
| --- | --- | --- |
| `enchanting_table` | Enchanting-table offers for locks, lock picks and books | Each enchantment's weight (weighted) |
| `random_loot` | `enchant_with_levels` and `enchant_randomly` loot functions, including random enchanted books | Enchantment weight for `enchant_with_levels`; equal for `enchant_randomly`, which draws from its `options` (a tag such as `#minecraft:on_random_loot`, a list, or every enchantment) |
| `villager_books` | Newly generated librarian enchanted-book offers | Equal (vanilla picks uniformly from `#minecraft:tradeable`) |
| `wandering_trader_locks` | Enchantments on newly generated wandering-trader lock offers | Enchantment weight, from `#minecraft:on_traded_equipment` |
| `generated_locks` | Enchantments on locks placed by world generation | Enchantment weight, from `#locks:generated` |

Each source has `Enabled` (default `true`) and `Appearance Multiplier` (default `1.0`). `[Enchantments.Acquisition."Acquisition Weight Multipliers"]` has one multiplier per enchantment, default `1.0`. Multipliers are finite values from 0.0 to 100.0, and an invalid value is logged and treated as 1.0.

- **A multiplier is a weight, not a percentage.** A candidate's chance is its weight divided by the total weight of every candidate in that pool. With weights 1 and 3, the two are chosen about 25% and 75% of the time. Multiplying every candidate by the same factor changes nothing. Vanilla and other mods' enchantments keep their odds relative to each other.
- **0 means never randomly acquired**, without touching the effect on items that already have it. A source's `Enabled = false` removes all Locks Reforged enchantments from that source only. Neither setting disables an effect; only the `Enable ...` switches do.
- **Absolute frequency** for generated locks is `Generation Enchant Chance`, rolled once per generated lock, as before. For wandering-trader locks it is the new `Lock Enchant Chance` (default `1.0`, keeping the old always-enchanted offers). A trader lock that ends up unenchanted is sold at its plain base price without the enchantment surcharge. Whether traders sell locks at all is still `[Trades."Wandering Trader"] Enable Wandering Trader Lock Trades`.
- At the defaults every source offers the same enchantments with the same odds as before. The enchanting table, loot functions, librarian books and trader offers also keep vanilla's exact random sequence.
- Settings apply to **future** rolls only. Explored loot, placed locks and saved villager trades are never rerolled. Commands, `/give` with components, `set_enchantments` and other fixed datapack items are administrator-authored and are never filtered; disabled effects on them stay inert.
- In 1.21 the uniform pools are tags or a datapack's own list, and none of them passes an availability check, so a pool that contains a disabled Locks enchantment always leaves vanilla's code path, even at the default weights. The candidates and the random draw are otherwise vanilla's.

### Reloading

NeoForge reloads a config file when it notices that the file changed on disk. Some editors save by replacing the file, which may not be noticed; if a change does not take effect, save the file in place or restart. `/reload` reloads datapacks, not TOML files. When the server config reloads, the enchantment policy is rebuilt and swapped in as a whole, connected clients receive the new values through NeoForge's normal server-config sync (used only for tooltips and similar presentation; the server never trusts them), and picking sessions end if an enchantment was switched on or off. The policy resets when the world closes, so a second world opened in the same game never inherits the first world's settings.

## Generated locks: chests, barrels and doors

These switches live in `config/locks-common.toml`, under `[Generation Targets]` and `[Generated Containers]`. On a server, the server's copy decides. They control **automatic generation only**, never manual placement, locks that already exist, or `/locks ensure`. They apply to chunks generated from now on, and to Respawning Structures respawns.

| Setting | Default | Meaning |
| --- | --- | --- |
| `Chests.Generate Chest Locks` | `true` | Lock eligible generated chests: those with an unresolved loot table, and with `Include Prefilled Containers`, generated chests that ship with items. |
| `Chests.Generate Trapped Chest Locks` | `true` | Also lock trapped chests (the vanilla one, `TrappedChestBlock` subclasses and the `c:chests/trapped` tag). |
| `Lock Generation Chance` (top level) | `1.0` | Base chance for eligible containers. Existing key and value kept. |
| `Barrels.Generate Barrel Locks` | **`true`** | Lock eligible generated barrels. |
| `Barrels.Barrel Generation Chance` | `-1.0` | `-1` inherits `Lock Generation Chance`; otherwise a chance from 0 to 1. |
| `Barrels.Barrel Requires Loot Table` | `true` | Like chests, only barrels with an unresolved loot table (or trusted stored items). `false` also locks other barrels found during generation and respawns, never player-placed ones; they use the random `Generated Locks` pool. |
| `Doors.Generate Door Locks` | **`false`** | Lock doors in generated structures. **Off by default.** Turning it on can shut players without lock picks out of village houses and similar buildings. |
| `Doors.Door Generation Chance` | `0.10` | Per door leaf, rolled once when it is generated. |
| `Doors.Door Structure Only` | `true` | Only doors inside the pieces of generated structures. `false` also includes doors placed by other generation features. |
| `Doors.Door Generated Locks` / `Door Generated Lock Weights` | wood, copper, iron / 4, 3, 1 | The door tier pool. Doors have no loot to value. |
| `Doors.Door Structure Allowlist` / `Denylist` | empty | Empty allowlist means every structure. Deny entries win. |
| `Generation Dimension Denylist` | empty | No automatic locks in these dimensions. |
| `Container Loot Table Denylist` | empty | Chests and barrels with these loot tables never get a generated lock, for example starter or reward chests. |
| `Container Loot Table Allowlist` | empty | When not empty, only these loot tables qualify. The denylist always wins. |
| `Generated Containers.Enable Generated Container Locks` | `true` | Master switch for every automatic chest and barrel lock, from every pass. Doors are separate. |
| `Generated Containers.Include Prefilled Containers` | `true` | Structure containers that hold items but no loot table. See [Prefilled containers](#prefilled-containers). |
| `Generated Containers.Enable Modded Container Adapters` | `true` | Containers from other mods. See [Which containers qualify](#which-containers-qualify). |
| `Generated Containers.Include Lootr Containers` | **`false`** | Opt-in for Lootr containers. See [Which containers qualify](#which-containers-qualify). |
| `Generated Containers.Generated Container Block Allowlist` / `Denylist` | empty | Exact block ids, `*` prefixes or block tags. Empty allowlist means every supported container; deny entries win. |
| `Generated Containers.Unknown Loot Table Policy` | `WEIGHTED_RANDOM_LOCK` | What loot that cannot be fully valued gets. See [Unknown and partly priced loot](#unknown-and-partly-priced-loot). |
| `Generated Containers.Unknown Loot Default Tier` | `locks:iron_lock` | The lock `USE_CONFIGURED_TIER` uses. |
| `Generated Containers.Generation Diagnostics` | `OFF` | `OFF`, `SUMMARY` or `DEBUG` logging. See [Diagnostics](#diagnostics). |

The block tag **`locks:generation_blacklist`** (empty by default) excludes block types from all automatic generation, whatever the category. List entries use explicit, documented matching, never substring guesses: an exact id `namespace:path`, a prefix ending in `*` (`mymod:chests/rewards/*`, `mymod:*`), and for the structure and container-block lists a tag `#namespace:tag` (`#minecraft:village`, `#c:chests`). An invalid entry is logged once per load, naming the key and the value.

### Which containers qualify

A container gets a generated lock only when every one of these holds:

- an **adapter** handles its block. Built in: the vanilla chest, trapped chest and barrel; with `Enable Modded Container Adapters`, modded chests that use the vanilla chest properties and a loot-container block entity (for example wood-variant chests), modded barrels extending the vanilla barrel, blocks listed in **`#locks:barrel_targets`** (empty by default), and adapters other mods register through the [integration API](#for-mod-authors-the-generation-api); with `Include Lootr Containers`, Lootr's chests, trapped chests and barrels. A tag is never enough on its own: the block entity must be a loot container. Machines and other inventories are never locked just because they store items;
- its category, trapped-chest, dimension, blacklist-tag, block allow/deny and loot-table allow/deny settings let it through;
- **`Lockable Blocks` and `Lockable Tags`** (server config) allow the block, and its footprint fits **`Max Lockable Volume`**, so generation never creates a lock a player could not have placed. The generation lists never change what players may lock by hand;
- it has an unresolved loot table, or it is a [prefilled container](#prefilled-containers) in a freshly generated chunk, or it is a barrel and `Barrel Requires Loot Table` is off. An empty decorative container stays unlocked;
- no lock (and no [waiting decision](#the-new-chunk-pass)) already covers any of its blocks, and its chance roll passes.

A barrel lock protects the barrel's own block, on whichever of its six faces it opens toward, including up and down. A joined double chest gets one lock covering both halves, owned by its left half, so the neighbouring chunk never rolls it again. Lootr containers are always single targets; this is decided per block (a block from the `lootr` namespace), not by whether Lootr is installed, so an ordinary double chest in a Lootr pack keeps one joined lock. Lootr turns vanilla loot chests into its own containers some time after their chunk loads, and a vanilla chest that was locked before it was converted keeps its lock whatever `Include Lootr Containers` says. A locked double chest that Lootr converts becomes two independent Lootr chests, so since 1.8.3 its lock becomes one lock per chest, with the same keys, combination and state; locks left over two converted chests by older versions are split the next time their chunk loads. A Locks lock stays shared world state; Lootr does not make it per-player, and unlocking never rolls anyone's per-player loot.

**Chance and tier are deterministic per container**: they come from the world seed, the dimension and the container's position. Every pass therefore reaches the same decision for the same container, so a second pass never rerolls a chest the first one skipped. A structure respawn or an integration call is a new event and rolls again. Lock combinations and key credentials never come from the seed; they keep their own server-side randomness.

### How loot is valued

The tier comes from the container's own loot table through the loot-value estimate in `[Loot-Scaled Locks]`. The loot itself is never unpacked or changed: a generated lock leaves the container's `LootTable` in place, and the loot rolls normally when the container is opened after unlocking. Low-value containers still get no lock.

The estimate reads the table's JSON file the same way the game draws from it, at a luck of 0:

- entry types are matched on their **full id**. A missing namespace means `minecraft`, so `othermod:item` is not mistaken for a vanilla item entry;
- vanilla `item`, `tag`, `loot_table`, `empty`, `group`, `sequence` and `alternatives` entries are priced, and so is Placebo's **`placebo:stack_entry`**, used by Apotheosis's chest tables: its own `min` and `max` set the count, replacing the stack's count, and the enchantments in its stack count (`components` in 1.21 data, `nbt` in older data);
- the 1.21 formats are read: a nested `loot_table` entry names its table in `value`, item stacks are `{id, count, components}`, `random_chance` takes a number provider, and `random_chance_with_enchanted_bonus` counts at its `unenchanted_chance`, since an unopened chest has no attacker. The pre-1.21 spellings (`name`, `item`, `nbt`, `random_chance_with_looting`) are still read;
- group and sequence children join the weighted draw; alternatives use the first child that applies; `quality` and `bonus_rolls` scale with luck and do not count; random-chance conditions scale their entries; other conditions are assumed to pass. `set_count`, `limit_count` and the enchanting functions change a stack's value, other functions do not;
- every other entry type (for example `apotheosis:random_gem` or `minecraft:dynamic`) is **unpriced**. A nested table written inline instead of referenced by id has no id to look up and is reported as the entry type `minecraft:loot_table/inline`. It keeps its weight in the draw, and its share of the draws is reported; it never counts as an empty draw. The same goes for a table that includes itself, or includes a table that is not loaded.

The result is **complete** (everything priced), **partial** (some draws unpriced, so the value is a lower bound) or **unknown** (nothing priced). A table with no pools, zero rolls or only empty entries is complete and worth 0. Global loot modifiers from other mods only apply when loot is rolled, often depending on the player who opens the container, so they are not part of any estimate.

Two lists in `[Loot-Scaled Locks]`, in the same `namespace:id=value` format as `Item Value Overrides`, let you set values yourself. The order of precedence is fixed:

1. **`Loot Table Value Overrides`** replaces the estimate of an exact loot table, including where another table includes it: `apotheosis:chests/tome_tower=45.0`. A value below the lowest tier threshold means no lock.
2. The built-in prices above, and **`Loot Entry Type Values`**, the value of one draw of an entry type that has no built-in price: `apotheosis:random_gem=6.0`, `apotheosis:random_affix_item=8.0`. It cannot replace a built-in price.
3. Everything else is unpriced and follows `Unknown Loot Table Policy`.

Loot tables are read once per data load (server start and every `/reload`) into an immutable snapshot, and estimates are cached per table, so a decision is a lookup and never opens a file on a world-generation thread. Changes to the override lists and the value formula apply as soon as the config file reloads.

`Loot Table Injection Patterns` in the server config is unrelated: it only decides which loot tables receive lock picks and keys as extra loot. Adding a modded namespace there never makes that mod's containers receive locks.

### Unknown and partly priced loot

| Loot | `WEIGHTED_RANDOM_LOCK` (default) | `USE_CONFIGURED_TIER` | `SKIP_UNKNOWN` |
| --- | --- | --- | --- |
| Complete, value reaches a tier | The highest tier it reaches | same | same |
| Complete, below the lowest threshold (including a known 0) | No lock | No lock | No lock |
| Partial | A lock from the weighted `Generated Locks` pool, raised to the tier the priced part reaches if the draw is lower | `Unknown Loot Default Tier`, raised the same way | The tier the priced part reaches, or no lock if it reaches none |
| Unknown | A lock from the weighted pool | `Unknown Loot Default Tier` | No lock |
| Loot table not loaded on this server | No lock while loot scaling is on: the container would open empty | same | same |

So unpriced entries can never suppress a lock that the priced part of a table justifies, nor pull it below that tier. `Lock Generation Chance` applies first, as for every container, and with `Enable Loot-Scaled Locks = false` every eligible container uses the weighted pool as before. If `Unknown Loot Default Tier` is not a registered lock item, `USE_CONFIGURED_TIER` falls back to the priced part's tier, or gives no lock (`lock_tier_unavailable`).

### Prefilled containers

Some structures ship chests that already hold their items and have no loot table. With `Include Prefilled Containers` (on by default) those are locked too, valued from the items they hold, so a chest of junk still gets no lock. Stored items are only trusted where nobody can have touched them: in a chunk that is still generating, or by a new-chunk check that runs within a second of the chunk becoming complete. Respawned structures, integration calls and older chunks may hold players' containers, so their stored items never qualify. Lootr containers' shared inventories never qualify either.

### The new-chunk pass

The world-generation feature (`locks:lock_chests`, at the last decoration step) handles most containers while a chunk generates. It cannot see everything: a feature in one chunk may place a loot chest in a neighbouring chunk whose own pass has already run (vanilla dungeons and Apotheosis's do this near chunk borders), and a chunk saved part-way through generation keeps its containers as pending data. So every chunk also gets **one check when it first becomes complete**:

- it runs on the server thread at the end of the tick the chunk loads in, after other mods' load handlers and after the chunk's own locks are in place. It spends at most a few milliseconds per tick, so when many chunks load at once the rest wait for the next ticks;
- it reads the chunk's block-entity positions once, including block entities still stored as pending data, and applies exactly the same rules. Containers the feature already decided on get the same decision again, so they are never locked twice or rerolled;
- **only chunks generated now are checked.** A chunk read back from disk is never scanned, so chests players placed or opened in existing chunks, and every chunk of a world created before this version, are left alone. The one exception: if a new chunk unloads before its check runs, the pending check is saved with it and runs on its next load;
- a double chest whose far half is in a chunk that is not loaded yet is decided from its owning half, and the decision is saved on that chunk. It is committed once both chunks are loaded, after checking that the chest is still there, still the same shape and still unopened; otherwise it is dropped. Nothing waits on chunks being loaded on its behalf, and nothing is loaded or generated.

Containers that other mods place into chunks that already finished generating, after the fact, are not seen by either pass unless the mod reports them through the [generation API](#for-mod-authors-the-generation-api) or is Respawning Structures. Structures placed with `/place`, structure blocks or templates in existing chunks are never locked automatically: a player loading a template is not world generation. (A template's own saved locks still come with it, as before.)

### Diagnostics

| Command | What it shows |
| --- | --- |
| `/locks generation inspect <pos>` | The block and its block entity (live or pending), any lock records already covering it, the chunk's check state, the container's adapter, footprint and loot table, the loot estimate, and what the new-chunk pass would decide there, with its reason. A dry run on a loaded block. Returns 1 for a container, 0 otherwise. |
| `/locks generation stats [dimension]` | Decision counts since the server started, per dimension: containers found, eligible, locked (per pass), waiting for a neighbouring chunk, already locked, and every other outcome by reason. Returns the number locked. |
| `/locks generation explain-loot <loot_table>` | A table's value, completeness, unpriced share and entry types, references that are not loaded, conditions and functions read as neutral, and what an eligible container with that table gets under the current settings. Returns the value rounded down. |

All three are read-only and permission level 2 like the rest of `/locks`: they never load a chunk, unpack loot, reveal a combination or key credential, or change a setting.

`Generation Diagnostics` controls logging. `OFF` (the default) writes nothing per chunk or container; the counters behind `stats` are kept either way. `SUMMARY` logs one line per dimension every five minutes while generation is happening, and one when the server stops. `DEBUG` also logs every container decision with its pass, position, block, loot table, value and reason; use it while investigating a structure, then switch it back.

Reasons a container stays unlocked: `not_discovered`, `unsupported_target`, `disabled_category`, `excluded_dimension`, `blacklisted_block`, `excluded_block`, `not_lockable`, `unsupported_geometry`, `non_canonical_half`, `neighbor_not_ready`, `be_not_ready`, `no_loot_table`, `excluded_table`, `no_generated_loot`, `existing_lock`, `chance_failed`, `below_value_threshold`, `value_unknown`, `lock_tier_unavailable`, `empty_pool`, `persistence_failed` and `commit_rejected`. `staged` counts decisions waiting for a neighbouring chunk, and `replayed_<outcome>` how they were completed.

### Doors

Each door leaf gets at most one record, covering both halves, so a pair of doors is two separate locks. Discovery runs once per newly generated chunk at the last decoration step. With door generation off it reads nothing; with structure-only eligibility it skips chunks that no qualifying structure piece touches, uses the pieces' actual bounding boxes rather than a structure's overall box, and skips chunk sections whose palette contains no door. Doors of any facing, hinge, open or closed state and power state are supported; an open or powered door is closed and unpowered as it is locked, before anyone can reach it. Vanilla and modded doors built on the vanilla `DoorBlock` work. Multi-block door systems that bypass the vanilla door state need their own compatibility work. A locked door can be picked or opened with its key from either side; the lock model sits on the face toward where the door was placed from. Villagers, redstone and, with `Protect Lockables` on, door-breaking zombies cannot get through it while it is locked.

Generated locks are created on world-generation threads (including under C2ME) from an immutable copy of the settings. A lock handed to a chunk that is still generating lives in that chunk's lock attachment, which NeoForge saves with the unfinished chunk and copies to the finished one, so a server stop does not lose a lock that was already rolled; it joins the live world on the server thread.

### Respawning Structures

When that mod respawns a structure, Locks Reforged applies the same rules to the structure's piece boxes. A generated or template lock on a target that is still the same target is relocked with a fresh combination (same record, same key). If its target was replaced, only that record is removed, without dropping an item, and the new target generates normally, through the same container service as world generation, with a fresh roll. A pre-1.8 lock of unknown origin on an unchanged target is only relocked, never removed. Player and command locks, and locks reaching outside the regenerated footprint, are left alone, and repeated respawns never stack locks.

### For mod authors: the generation API

Two optional entry points in `melonslise.locks.common.worldgen.locks.LocksGeneratedContainers`. Guard calls with `ModList.get().isLoaded("locks")`; Locks Reforged never depends on the caller.

- **`registerPlacedRegion(ServerLevel level, BoundingBox box, String reason)`**: call it on the server thread after your mod has placed a structure into chunks that already finished generating, once its blocks and block-entity data are in place. The loot containers inside the box get locks under the normal rules. Only containers with an unresolved loot table qualify (stored items are never trusted in existing chunks), only loaded chunks are read, and a region may cover at most 1,024 chunk columns. A container that already has a lock never gets a second one, and repeated calls in the same tick reach the same decisions. A call from another thread is scheduled onto the server thread. It returns how many locks were created, are waiting for a neighbouring chunk, or were skipped.
- **`registerAdapter(GeneratedContainerAdapter adapter)`**: teach generation one of your container types. Register during mod setup. An adapter says which blocks it claims, their category, whether stored items can count as treasure, how to read the loot table from the live block entity or its pending NBT (without ever unpacking it), and optionally the footprint. Registered adapters are asked after the vanilla and Lootr ones, before the generic modded ones, and `Enable Modded Container Adapters` governs the blocks they report as modded.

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
| `Generate Chest Locks` ... `Door Structure Denylist` | common, `[Generation Targets]` | see [above](#generated-locks-chests-barrels-and-doors) | future generation and respawns | Never manual placement or `ensure`. Includes `Generate Trapped Chest Locks` and `Container Loot Table Allowlist`. |
| `Enable Generated Container Locks` ... `Generation Diagnostics` | common, `[Generated Containers]` | see [above](#generated-locks-chests-barrels-and-doors) | future generation, respawns and the API | `Include Lootr Containers` is off; `Unknown Loot Table Policy` is `WEIGHTED_RANDOM_LOCK`. |
| `Loot Table Value Overrides`, `Loot Entry Type Values` | common, `[Loot-Scaled Locks]` | empty | loot valuation | `namespace:id=value`; see [How loot is valued](#how-loot-is-valued). |
| `locks:generation_blacklist` | block tag (datapack) | empty | automatic generation | `/reload` applies tag changes. |
| `locks:barrel_targets` | block tag (datapack) | empty | barrel targets | The block entity must also be a loot container. |
| `Enable Door Compatibility`, `Enable Macaw's Doors` ... `Enable Create Doors` | server, `[Compatibility.Doors]` | `true` | new door locks only | Existing door locks stay enforced either way. |
| `Max Door Members`, `Max Door Operation Blocks`, `Max Door Span` | server, `[Compatibility.Doors]` | 1,024 / 2,048 / 64 | door resolution and operations | Hard maximums 4,096 / 8,192 / 256. Manual selections keep `Max Lockable Volume`. |
| `Log Door Compatibility Diagnostics` | server, `[Compatibility.Doors]` | `false` | logging | Rate-limited, one line per reason every 30 seconds. |
| `Enable Create Vaults` | server, `[Compatibility.Create]` | `true` | new vault locks only | Existing vault locks stay enforced either way. |
| `Max Vault Lock Volume` | server, `[Compatibility.Create]` | 81 | new vault locks | 1 to 81; replaces `Max Lockable Volume` for verified vaults only. |
| `Enable Mechanical Crafter Key Pairing` | server, `[Compatibility.Create]` | `true` | Create mechanical crafters | Off: pairing crafts are ejected unconsumed. |
| `Allow Removing Locks` | server, top level | `true` | sneak + empty-hand removal | Existing key. A fixed lock (`ensure ... removable false`) is never removable by hand. |

Server config changes reload while the server runs ([see above](#reloading)). Common config changes affect generation from the next generated chunk. Tag changes apply after `/reload`.

## Upgrading from 1.8.0 or 1.8.1

- **Command results changed meaning.** `relock`, `unlock`, `ensure` and the `area` mutations now return the number of records in the requested state, counting ones that already were, instead of only the ones that changed. `query ... locked|unlocked` returns counts instead of 1/0 (the same for a single lock). A `relock` or `unlock` with no lock at the position, and an area mutation with no lock in the region, now fail instead of returning 0. `execute store success` on such a relock is now 0 when no lock is there (1.8.0 and 1.8.1 reported success and a result of 0). A pack that compared a relock's result with 0 to detect "nothing changed" needs a `query` before the relock instead.
- **Area commands act on intersecting records** (whole, after checking their footprint) instead of only records wholly inside the region. Widen or narrow regions that relied on the old exclusion.
- **`ensure` refuses a different lock type** on the target instead of relocking it. Make sure your function names the tier your arena actually uses.
- **Network protocol 7** (NeoForge's own protocol line). Client and server must both run 1.8.2.
- **New 128-bit credentials** for every lock that gets a credential from now on (the `locks:credential` item component). Existing locks and keys keep their integer credentials and keep working. *NeoForge*: an older build cannot read the new components and refuses to load the items carrying them, so a world opened by 1.8.2 and then by an older build loses locks and keys with 128-bit credentials, rings with set-aside entries, and placed locks that store such an item: keep a backup before downgrading.
- **Unpaired keys stay unpaired.** A key without a credential (from `/give` or a creative tab) no longer picks up a random one in an inventory.
- **Key rings**: entries an older build let in that are not valid keys (a nested ring, a blank, an unpaired key) are no longer used as keys; they are handed back to the owner the next time they open the ring. A 1.20.1 ring's entries with a duplicate or out-of-range slot, which the earlier NeoForge migration dropped, are now set aside and handed back the same way.
- **The example datapack** was rewritten (namespace `arena`, load tag, start/stop, failure stop). The old `locks_demo` functions are gone.
- `data/locks_records.dat` appears in each dimension's folder; it is created automatically and older builds ignore it.

## Upgrading from 1.7.x

- Existing config keys, values, registry ids, the `locks:lock_chests` feature, the `locks:chest` placement and saved locks all keep working. New keys are added with their defaults on first start.
- **Barrels are locked by default from now on**, for newly generated chunks only. **Doors stay unlocked** unless you enable them.
- **Modded loot is valued properly now.** Chests whose modded loot tables used to count as worthless, such as ones built from Placebo stack entries, now get locks in newly generated chunks; loot that cannot be priced follows `Unknown Loot Table Policy`. Tables that were already priced before are valued as before, except that `bonus_rolls` no longer counts (it scales with luck, like `quality`, which never counted), a number range without a `type` is read as the uniform range it is, and group and sequence children are drawn from like other entries instead of being added up.
- **Newly generated chunks get a one-time check** that also locks loot containers the world-generation feature missed. Existing chunks are never checked.
- **Lootr containers are opt-in** (`Include Lootr Containers = false`). Earlier versions locked Lootr containers that generation found; vanilla chests locked before Lootr converts them keep their locks either way.
- **Generated locks now honour `Lockable Blocks`, `Lockable Tags` and `Max Lockable Volume`** from the server config, like manual locks. At the defaults this changes nothing.
- With a chance below 1.0, which containers pass is now decided per container from the world seed, so a given seed locks different containers than before.
- Nothing is rescanned or relocked when you install the update or change a setting. Already explored areas keep exactly the locks they had.
- Saved locks gain no origin until something creates a new record; old records show `legacy_unknown`.
- Enchantment frequency defaults reproduce the previous behaviour. Effect strength is untouched.
- The NeoForge payload protocol stays `5`: no payload changed. A 1.7.5 client can still join a 1.8.0 server, but updating both is recommended.
- Saves written by 1.8.0 add only an optional `Origin` tag on lock records and an optional `locks:pending_generated_locks` chunk attachment, which 1.7.5 ignores. Going back to 1.7.5 is not a tested or supported path.

## Inspecting doors

`/locks inspect door <pos>` explains a door without changing anything: which adapter claims the block, the door mod's installed version and whether Locks supports it, whether new locks are allowed on it, the door limits, how the door resolves (members, durable controls, anchor, bounds), every lock record touching it (plain or bound, locked or not, binding revision) and whether redstone or another automatic request would be refused right now. It never prints a combination, a key id or an owner. A door whose mod version is not supported is also named in the server log at startup.

The door settings are in `[Compatibility.Doors]` of `locks-server.toml`. They only govern new door locks: lowering a limit or switching a mod off never unlocks or drops an existing lock. Set `Log Door Compatibility Diagnostics` to see, rate-limited, why a door request was refused.

## Limits and compatibility boundaries

- Commands never load chunks; arenas must be loaded when a reset runs.
- No command can restore a deleted record's identity or combination; `ensure` creates a new lock.
- Open-view protection covers vanilla chest-style menus, hoppers, dispensers, droppers and shulker boxes. Other mods' custom container menus need an adapter.
- Item handlers re-check the lock on every operation for container block entities (chests, barrels, hoppers, dispensers, droppers, shulker boxes, furnaces, brewing stands, crafters and modded containers built on `BaseContainerBlockEntity`) and Create vaults, even when a mod kept the handler object itself outside a NeoForge `BlockCapabilityCache`. Any other modded container with its own item handler is only protected against new lookups while it is locked.
- Create support covers item vaults, mechanical-crafter key pairing and contraption assembly on Create 6.0.x; see [Create compatibility](create-compatibility.md#limits).
- Mods that replace blocks directly, or break them through means other than the vanilla door-breaking AI, are not covered by the zombie door guard.
- Respawning Structures support follows that mod's `neo1.21` callback API (`StructureRespawnEvents.AFTER_RESPAWN_EVENT`). If its API changes, the integration logs a warning and stays off.
- Automatic generation only covers chunks generated from now on. There is no retrofit of existing worlds: an already generated chest may have been opened, refilled, moved or deliberately left unlocked. Use `/locks ensure` for specific containers.
- Containers that a mod places into chunks that already finished generating are only locked if that mod calls the [generation API](#for-mod-authors-the-generation-api). Chest minecarts, chest boats and other entity inventories are not lockable.
- Loot estimates do not include global loot modifiers, which apply only when loot is rolled. Entry types without a price (for example Apotheosis's random gems and affix items) follow `Unknown Loot Table Policy` unless you give them a value.
