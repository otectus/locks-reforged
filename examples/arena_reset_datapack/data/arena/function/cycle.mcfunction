# arena:cycle -- one arena reset, then the next one five minutes later.
# Explicit dimension and absolute coordinates on purpose: a scheduled function has no player, position or dimension.
# The arena's chunks must be loaded (players nearby, or your own chunk loading); Locks never loads or creates chunks.

# 1. Lock the chest again (or create its fixed iron lock if it was removed). Players with the chest open lose their
#    view, and pickers mid-attempt lose their progress, BEFORE any new reward is put in.
scoreboard players set #ready arena_reset 0
execute in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false

# 2. Only if the chest is locked: replace the rewards and respawn the boss.
execute if score #ready arena_reset matches 1 in minecraft:overworld run function arena:refill_and_respawn

# 3. Confirm the lock once more after the refill (cheap and idempotent: an already locked lock just stays locked).
execute if score #ready arena_reset matches 1 in minecraft:overworld store success score #ready arena_reset run locks ensure 100 64 100 locks:iron_lock removable false

# 4. Schedule exactly one next cycle ('replace' drops any pending one), or stop and report the failure.
execute if score #ready arena_reset matches 1 run schedule function arena:cycle 6000t replace
execute unless score #ready arena_reset matches 1 run function arena:failed
