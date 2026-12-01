# arena:failed -- the reset could not lock the chest (an unloaded chunk, a missing chest, or a lock of another type).
# Nothing new was put into the chest and no further cycle is scheduled. Fix the cause and run arena:start again.
# Operators who want this message: /tag @s add arena_admin
scoreboard players set #failed arena_reset 1
tellraw @a[tag=arena_admin] {"text":"[arena] Reset failed: the arena chest at 100 64 100 could not be locked. The loop is stopped; run /locks info 100 64 100, fix the cause, then /function arena:start.","color":"red"}
