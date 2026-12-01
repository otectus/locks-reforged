# Arena reset example datapack

A runnable Minecraft 1.21.1 datapack (pack format 48, functions in `data/arena/function/`, the load tag in
`data/minecraft/tags/function/`) that resets a boss arena every five minutes with Locks Reforged's `/locks` commands: it
locks the reward chest again, puts fresh rewards in, respawns a demo boss and schedules the next reset. It needs Locks
Reforged **1.8.2** or later on NeoForge 21.1.x, and no player, held key or fake player.

| Function | Purpose |
| --- | --- |
| `arena:load` | Runs on every load and `/reload` (through `#minecraft:load`). Only creates the `arena_reset` objective. |
| `arena:start` | Starts the loop: clears any pending cycle, then runs `arena:cycle`. |
| `arena:stop` | Stops the loop. Nothing else changes. |
| `arena:cycle` | One reset (see below), then exactly one next cycle in 6000 ticks (five minutes at 20 TPS). |
| `arena:refill_and_respawn` | **Demo** refill and boss respawn. Replace it with your own system. |
| `arena:failed` | Stops the loop, records `#failed`, and tells tagged admins why. |
| `arena:status` | Shows how many locked records the chest has and whether the last reset failed. |
| `arena:setup_demo` | Optional, for a test world: places the demo chest. |

## Install

1. Change the coordinates and dimension to your arena's. The demo uses a chest at `100 64 100` and a boss at
   `100 65 104` in `minecraft:overworld`. They appear in `cycle`, `refill_and_respawn`, `failed`, `status` and
   `setup_demo`.
2. Copy the `arena_reset_datapack` folder into `<world>/datapacks/` and run `/reload`. `/datapack list` should show
   `file/arena_reset_datapack`.
3. Optional, to receive failure messages: `/tag @s add arena_admin`.
4. Start it once: `/function arena:start`.

To try it in a test world first: stand near `100 64 100`, run `/function arena:setup_demo`, then `/function arena:start`.

## What one cycle does

```mcfunction
scoreboard players set #ready arena_reset 0
execute in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 in minecraft:overworld run function arena:refill_and_respawn
execute if score #ready arena_reset matches 1 in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false
execute if score #ready arena_reset matches 1 run schedule function arena:cycle 6000t replace
execute unless score #ready arena_reset matches 1 run function arena:failed
```

1. **Lock first.** `locks ensure` locks the chest's existing lock again, or creates a fixed iron lock if the old one is
   gone. Anyone who still has the chest open loses the view, and anyone picking the lock loses their progress, **before**
   new rewards go in. Keys made for the existing lock keep working.
2. **Refill and respawn** only if the chest is locked. The demo kills only its own tagged boss, clears the chest and puts
   the rewards into fixed slots, so nothing piles up over cycles, then spawns one new boss.
3. **Confirm** the lock again (idempotent: an already locked lock just stays locked).
4. **Schedule exactly one** next cycle (`replace` drops a pending one), or stop and report.

`removable false` makes the arena's lock a fixture: it can be picked and opened as usual, but players cannot take it home
with sneak + empty hand, and Carry On cannot carry the chest away. You do not need to turn `Allow Removing Locks` off for
the whole server.

## Things to know

- **The arena's chunks must be loaded** when a cycle runs: players nearby, or your own chunk loading. Locks never loads or
  generates chunks. If a chunk is not loaded, `ensure` fails, nothing new is put in the chest, and the loop stops with a
  message. This pack adds no chunk tickets and changes no server setting.
- **Scheduled functions have no player.** They run as the server, with no position and no dimension of their own, which is
  why every command names its dimension with `execute in` and uses absolute coordinates.
- **`/reload` is safe.** Reloading only runs `arena:load`, which creates the objective if it is missing. It never refills,
  spawns or schedules anything. A pending cycle keeps its schedule.
- **A failure stops the loop.** A missing chest, an unloaded chunk or a lock of another type on the chest (`ensure` never
  replaces a lock) makes the cycle report the failure and schedule nothing. Check `/locks info 100 64 100`, fix it, then run
  `/function arena:start` again.
- **If your arena rebuilds its structure** (block replacement, a structure regeneration that takes several ticks), call the
  final `ensure` from the step that runs after the rebuild has completed and any lock cleanup has run, and keep players out
  until then. A lock created before a delayed cleanup can be removed again by it on a later tick.
- **Your own refill**: replace `arena:refill_and_respawn` with your loot and boss system, keeping the order: lock, refill,
  confirm, schedule.

## Reading results

- `execute store success` records whether a `/locks` command ran without an error: 1 or 0. The cycle uses it as its
  "is the chest locked" gate.
- `execute store result` records the number: for `ensure`, `relock` and `unlock`, how many lock records are in the
  requested state afterwards; for `query`, a count (0 is an ordinary answer). See the
  [command reference](../../docs/commands.md).

## Tested

On a NeoForge 21.1.248 development dedicated server with Locks Reforged 1.8.2, driven from RCON: `/function arena:start` relocked an open
chest before refilling it; a second cycle replaced the rewards without accumulating them and left one boss; exactly one
cycle was pending afterwards; `/reload` spawned nothing; a `schedule function` run relocked the chest; a repeating command
block ran `locks query`; and with the chest removed the cycle stopped with `#failed` set and nothing scheduled. When the
lock had been removed, the cycle created a new fixed lock.
