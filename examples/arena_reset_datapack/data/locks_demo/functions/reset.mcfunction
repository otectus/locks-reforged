# data/locks_demo/functions/reset.mcfunction
# Call after your own boss and loot reset has completed.
# The arena's chunks must already be loaded; if one is not, that command fails and changes nothing.
# Coordinates are examples: replace them with your arena's. Dimensions and positions are explicit on purpose,
# because a scheduled function has no player context to be relative to.

# Lock the chest at 120 64 -30 again, keeping its combination (keys and learned pin orders still work).
execute in minecraft:overworld run locks relock 120 64 -30

# Lock the chest at 124 64 -30 again and give it a new combination. Its key still fits.
execute in minecraft:overworld run locks relock 124 64 -30 reroll

# Lock every lock that lies entirely inside the arena box. Locks crossing the box's edge are left alone.
# #changed receives the number of locks that were open (or whose door was open) and are now locked.
execute in minecraft:overworld store result score #changed locks_demo run locks area relock 112 60 -40 128 72 -24

# 1 if a lock at 120 64 -30 is locked, 0 if it is unlocked or there is no lock there at all.
execute in minecraft:overworld store result score #locked locks_demo run locks query 120 64 -30 locked
