# Locks Reforged: `/locks` command reference

Coordinate-based lock administration for operators, the server console, RCON, command blocks and datapack functions.
Minecraft 1.21.1, NeoForge 21.1.x, Locks Reforged 1.8.2. For arena design, enchantment settings and generated locks,
see the [administration guide](ADMINISTRATION.md).

- [Grammar](#grammar)
- [Who can run it, and where](#who-can-run-it-and-where)
- [Targets: what a position selects](#targets-what-a-position-selects)
- [Results and failures](#results-and-failures)
- [Subcommands](#subcommands)
- [Regions](#regions)
- [Arena examples](#arena-examples)
- [Changes from 1.8.0 and 1.8.1](#changes-from-180-and-181)

## Grammar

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

`query` without a predicate means `locked`. Every verb, predicate and `removable` keyword completes with Tab, and
`<lock_item>` suggests the registered lock items.

## Who can run it, and where

- **Permission level 2** for the whole tree, diagnostics included: operators, the server console, RCON, command blocks
  and datapack functions (functions run at the server's `function-permission-level`, 2 by default). An ordinary player
  without permission cannot see or run any of it.
- **No player is needed.** Nothing reads a held key or an inventory; the command is its own authority. Normal
  interaction keeps its own key and owner rules.
- **Dimension**: the command source's own dimension. `execute in minecraft:the_nether run locks ...` acts in the
  Nether. There is no fallback to the Overworld.
- **Positions** are ordinary block positions: absolute, `~` relative to the source's position, or `^` local to its
  rotation. A scheduled function has no player position or dimension, so use `execute in` and absolute coordinates there.
- **Loaded chunks only.** No subcommand loads, generates or force-loads a chunk. A mutation or query that needs an
  unloaded chunk fails and changes nothing; load the area your own way (players nearby, your arena system, or vanilla
  `forceload` tickets you add and remove yourself) and run it again.

## Targets: what a position selects

A position selects its whole logical target, and every lock record touching that target:

| Block at the position | Target |
| --- | --- |
| Chest, trapped chest | The chest, or both halves of a joined double chest (either half selects both). |
| Barrel | The barrel. |
| Door | Both halves of the door leaf; a recognised modded door (garage door, portcullis, big door, tall door, Create sliding door...) as the whole door. |
| Create item vault (Create 6.0.x) | The whole vault its controller describes, up to 3 x 3 x 9 blocks, from any of its blocks. |
| Anything else | The block itself, and every record whose protected volume contains it. |

A record that protects more than the target (a manual multi-block lock) is acted on whole. A record that protects only
part of the target (an older lock on one half of a double chest, or on one block of a vault) is found from every part
of the target too. Records are counted by their record number, so a lock on a chunk border or a double chest counts
once.

## Results and failures

| | `execute store result` | `execute store success` |
| --- | --- | --- |
| A mutation that worked | records now in the requested state | 1 |
| A query | the count, which may be 0 | 1 |
| Any failure | 0 | 0 |

- **Mutations** (`relock`, `unlock`, `ensure`, and their `area` forms) return the number of distinct records that are in
  the requested state afterwards, **including records that already were**. Repeating a reset returns the same number;
  an already locked lock never looks like a failure. The feedback line also says how many actually changed, and for
  `ensure` whether a lock was created.
- **Queries** return counts. 0 is an ordinary answer ("no locked lock here"), never an error.
- **Failures** throw a command error and change nothing: a malformed or unknown argument, no lock to act on, a target
  that is only partly loaded, a region over budget, too many records, an invalid record, a lock of a different type for
  `ensure`. The message names the target and what to do about it. The one exception is a door that would not close
  during a relock: that door's lock stays open and the command fails, but the other records are relocked (see
  [`relock`](#relock-pos-keepreroll)).

Feedback goes through the command source, so vanilla's feedback rules apply: functions are silent, command blocks follow
`commandBlockOutput`, and changes by operators are broadcast to other operators like any admin command. Queries, `info`
and `preview` are never broadcast.

## Subcommands

### `relock <pos> [keep|reroll]`

Puts every record on the target into the locked state. Kept as they are: the record, its key credential, combination
(with `keep`, the default), tier and pin count, owner, enchantments and removal policy. With `reroll`, each record also
gets a new server-side combination (keys still fit; a one-pin lock keeps its only combination). Fails when no record is
on the target.

What a relock does to players and automation:
- every player's picking session on each record ends, even when the record was already locked, so a pin attempt from
  before the reset cannot finish it;
- a record that was unlocked closes the screens of players viewing its inventory (chests, barrels, double chests,
  hoppers, dispensers, droppers, shulker boxes); from then on such a view of a locked inventory refuses every click,
  including one still in flight, and closes, except the lock's own Awareness owner's;
- an open door is closed first. A door that cannot close keeps its lock open, and the command fails naming the first
  such record and why; the other records on the target are still relocked, and the message says how many.

Item handlers that automation fetched from a vanilla container or a Create vault while it was unlocked stop working the
moment it is locked.

### `unlock <pos>`

Puts every record on the target into the unlocked state. It only releases the lock: it never opens an inventory, rolls or
refills loot, forces a door open or hands anything to anyone. Picking sessions on the records end. Fails when no record
is on the target.

### `query <pos> [predicate]`

| Predicate | Returns |
| --- | --- |
| `locked` (default) | records on the target that are locked |
| `unlocked` | records on the target that are unlocked |
| `present` | every record on the target |
| `exists` | 1 if any record is there, else 0 |
| `count` | same as `present` |

No record is not an unlocked lock: `unlocked` is 0 when nothing is there.

### `info <pos>`

Explains the position: the resolved target (kind and full volume; for a Create vault its size, controller and axis), any
availability problem, and up to eight records with their record number, lock item, pin count, state, target kind,
origin, bounds, whether they cover the whole target, the credential format (`legacy` or `uuid`), whether they are
removable or fixed, whether an Awareness owner is recorded, and their enchantments with their enabled status. It also
reports records in that chunk that were kept aside because they could not be read. It never prints a combination, a key
credential, the migration salt, raw item data or an owner's UUID.

### `area relock|unlock <from> <to>`

The point command for every record whose protected footprint **intersects** the inclusive region. A record reaching
outside the region is included and acted on whole; its whole footprint, including chunks outside the region, must be
loaded, or the command fails without changing anything. The feedback says how many records reach outside.

### `area query <from> <to> [predicate]`

Counts distinct records intersecting the region, with the same predicates as `query`.

### `area preview <from> <to>`

Changes nothing. Says how many records intersect the region (locked and unlocked), lists up to eight that reach outside
it (marking any whose chunks are not all loaded), and warns when the region holds more records than `Max Affected
Records` allows. Returns the number of records.

### `ensure <pos> <lock_item> [removable <true|false>]`

Makes sure the target is protected by a locked lock of `<lock_item>`:

1. The item must be a registered lock type (any data-driven lock, including custom ones). Anything else is refused, even
   with lock-shaped components or custom data, and this is checked every time.
2. The whole target is resolved and checked first; nothing is written before every check passed.
3. **Records already on the target win** when every one of them is of the requested type: they are kept (identity,
   tier, enchantments, credential, combination, keys) and locked again. A record of **another type** is a conflict: the
   command fails and changes nothing; it never replaces or "upgrades" a lock.
4. Only an unprotected target gets a new lock: one plain lock of `<lock_item>`, created through the same validated
   placement as a player's, on a single chest, a joined double chest, a barrel, a door (a recognised modded door as a
   whole) or a complete Create vault. No random chance, loot table, held item or dropped item is involved. A new lock has
   a **new key credential**: no command can bring back a deleted lock's identity.
5. `removable false` fixes the target's records in place: players cannot take them off with sneak + empty hand, Carry On
   cannot carry them, and contraptions cannot move them. They can still be picked, unlocked and relocked normally.
   `removable true` releases them. Without the argument, existing records keep their policy and a new lock is removable.
   The server-wide `Allow Removing Locks = false` still forbids removal for every lock.
6. Repeating it creates nothing further: no second record, no sound, no dropped item (picking sessions still end, as with
   every relock). A failed call registers no record.

Returns the records locked on the target (1 when one was created).

### `inspect door <pos>`, `inspect create`

Read-only diagnostics. `inspect door` explains how a door resolves and which locks touch it (see the
[administration guide](ADMINISTRATION.md#inspecting-doors)). `inspect create` shows the installed Create version, whether
vault locks and mechanical-crafter key pairing are supported, and the state of each Create hook. Both return a count of
what they found.

## Regions

- Corners may be given in either order; both are inside the region.
- Sizes are computed in 64-bit arithmetic, so a huge region is refused by its budget, never by an overflow.
- Records are found through the chunks' own lock lists, never by visiting every block, and each record counts once.
- Budgets (server config, `[Commands]`):

| Option | Default | Hard maximum |
| --- | --- | --- |
| `Max Region Volume` (blocks) | 1,048,576 | 16,777,216 |
| `Max Region Chunks` (chunk columns) | 64 | 1,024 |
| `Max Affected Records` (per command) | 1,024 | 16,384 |

- All or nothing: every chunk of the region and of every record found must be loaded before anything changes.

## Arena examples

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

A reset cycle that refuses to hand out new rewards unless the chest is locked:

```mcfunction
# arena:cycle -- explicit dimension and absolute coordinates: a scheduled function has no player context.
scoreboard players set #ready arena_reset 0
execute in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 in minecraft:overworld run function arena:refill_and_respawn
execute if score #ready arena_reset matches 1 in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 run schedule function arena:cycle 6000t replace
execute unless score #ready arena_reset matches 1 run function arena:failed
```

`6000t` is five minutes at 20 ticks per second. `replace` keeps exactly one pending cycle. The complete, runnable pack
(load tag, start/stop, demo refill and boss, failure report) is in
[`examples/arena_reset_datapack/`](../examples/arena_reset_datapack/README.md).

Which operation fits which arena:

| Your arena | Use |
| --- | --- |
| The chest stays; contents and boss are refreshed | `relock` (or `ensure`, which relocks an existing lock). Keys keep working. |
| The chest, structure or padlock is removed and rebuilt | `ensure`, after the rebuild has completed, with the arena's fixed tier. The new lock has a new credential. |

If your rebuild happens over several ticks (structure regeneration, delayed cleanup), run the final `ensure` from its
completion callback, after any lock cleanup, and keep players out until then: a command issued before a delayed cleanup
can be undone on a later tick.

## Changes from 1.8.0 and 1.8.1

The syntax of every existing command is unchanged. These results and selections changed in 1.8.2:

- `relock`, `unlock`, `ensure` and the `area` mutations return the records **in the requested state**, not only the
  ones that changed, so a repeated reset returns the same number. `relock` or `unlock` with no lock on the target, and
  an area mutation with no lock in the region, now **fail** instead of returning 0.
- `query ... locked` and `query ... unlocked` return **counts** instead of 0/1 (identical for a single lock). `query` has
  a default predicate (`locked`) and a new `present` predicate; `exists` and `count` are unchanged.
- Area commands act on records that **intersect** the region, after checking their whole footprint, instead of only
  records wholly inside it.
- A position selects its whole logical target, so a lock on the other half of a double chest, or anywhere on a Create
  vault, is found too.
- `ensure` refuses a target that already carries a lock of a different type instead of relocking it, and gained
  `removable <true|false>`.
- New: `area query`, `inspect create`.
