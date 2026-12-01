# arena:status -- shows the arena's state to whoever runs it.
execute in minecraft:overworld store result score #locked arena_reset run locks query 100 64 100 locked
tellraw @s ["",{"text":"[arena] locked records at the chest: "},{"score":{"name":"#locked","objective":"arena_reset"}},{"text":", last reset failed: "},{"score":{"name":"#failed","objective":"arena_reset"}}]
