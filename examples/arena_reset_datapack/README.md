# Arena reset example datapack

A small Minecraft 1.21.1 datapack (pack format 48, functions in `data/locks_demo/function/`) showing how an arena or dungeon can lock its chests and barrels again with the Locks Reforged `/locks` commands after its own loot and boss reset. It needs Locks Reforged 1.8.0 or later, and no player, held key or fake player.

| Function | Purpose |
| --- | --- |
| `locks_demo:setup` | Run once. Creates the `locks_demo` scoreboard objective. |
| `locks_demo:reset` | The reset: two point relocks (one keeps the combination, one rerolls it), an area relock of the whole arena box, and a query. Results go to `#changed` and `#locked` on `locks_demo`. |
| `locks_demo:ensure` | Recovery for a reset that deleted a lock: relocks the existing lock, or creates a new plain iron lock if none is left. |
| `locks_demo:schedule_reset` | **One-shot**: runs `locks_demo:reset` once, five minutes from now. |
| `locks_demo:recurring_reset` | Optional repeating wrapper: resets now and schedules itself again in five minutes. |
| `locks_demo:load_and_reset`, `locks_demo:reset_and_release` | Optional: load the arena with chunk tickets, reset two seconds later, then remove the tickets. |

## Install

1. Change the coordinates in the `.mcfunction` files to your arena's. The examples use chests at `120 64 -30` and `124 64 -30` inside the box `112 60 -40` to `128 72 -24`, in the overworld.
2. Copy the `arena_reset_datapack` folder into `<world>/datapacks/`.
3. Run `/reload`, and check that `/datapack list` shows `file/arena_reset_datapack`.
4. Run `/function locks_demo:setup` once.

## Use

Call `/function locks_demo:reset` from your own reset, **after** it has restored the loot and the boss. Relocking never refills a chest, resets a boss or hands out items; it only locks again what is already there. After it runs:

- `#changed locks_demo` is the number of locks in the box that were open (or whose door was open) and are locked now. 0 means everything was already locked, which is an ordinary result, not an error.
- `#locked locks_demo` is `1` if a lock at `120 64 -30` is locked, and `0` if it is unlocked **or if there is no lock there at all**.

`execute store result` records those numbers. `execute store success` would record `1` for every command that ran without an error, even when its number is 0.

**The arena's chunks must already be loaded.** The commands never load or generate chunks. If a chunk is not loaded, that command fails, names the chunk, and changes nothing. Keep players in the arena, load it with your own arena system, or use `load_and_reset`, which adds vanilla `forceload` tickets, resets two seconds later (once the chunks have loaded), and removes the tickets again.

The functions use `execute in minecraft:overworld` and absolute coordinates on purpose. A function called by a player runs at that player, but a **scheduled** function runs as the server with no player context, so relative coordinates would point somewhere else.

## Scheduling

```mcfunction
/schedule function locks_demo:reset 300s replace
```

This is **one-shot**: the reset runs once, five minutes (300 seconds) later, and never again. `replace` cancels a pending run of the same function first, so scheduling twice does not stack resets. `locks_demo:schedule_reset` does exactly this.

Nothing repeats unless a function schedules itself again. `locks_demo:recurring_reset` does that: it resets, then schedules itself for five minutes later. Start it with `/function locks_demo:recurring_reset` and stop it with `/schedule clear locks_demo:recurring_reset`. Do not put a reset in a `tick` function: it would relock everything every tick, making the arena impossible to loot.

## When a lock was deleted: `ensure`

`relock` only acts on locks that still exist. If your reset replaced a chest, or a player took an unlocked lock off (the `Allow Removing Locks` option), the old lock is gone. `locks_demo:ensure` handles that:

```mcfunction
execute in minecraft:overworld run locks ensure 120 64 -30 locks:iron_lock
```

- If a lock still covers the chest, it is simply locked again and **kept as it was**: its tier, enchantments, key and combination.
- Only if no lock is left does it create **a new plain iron lock**. A new lock has a **new key**: keys made for the deleted lock will not open it, and no command can bring the old lock back.
- `ensure` works on a single chest, a double chest, a barrel or a door. It refuses a target that partly overlaps another lock, a chunk that is not loaded, and anything that is not a lock item (`locks:iron_lock`, `locks:wood_lock`, a custom lock type, and so on).

If your arena should never lose a lock, run `ensure` for each lock position in your reset, or turn `Allow Removing Locks` off in the server config. That option applies to the whole server.

## More

See [docs/ADMINISTRATION.md](../../docs/ADMINISTRATION.md) for every `/locks` subcommand, the loaded-chunk and budget rules, what happens to players who are picking a lock or have the chest open during a reset, and the enchantment and generation settings.
