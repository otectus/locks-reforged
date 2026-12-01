# arena:refill_and_respawn -- the DEMO refill and boss respawn. Replace it with your own arena logic.
# It touches only its own chest and its own tagged boss, so nothing accumulates or duplicates across cycles.

# Remove the previous demo boss (only the one this pack spawned).
kill @e[type=minecraft:husk,tag=arena_demo_boss]

# Replace the chest's whole contents: clear it first, then put the rewards in fixed slots.
data merge block 100 64 100 {Items:[]}
item replace block 100 64 100 container.12 with minecraft:golden_apple 1
item replace block 100 64 100 container.13 with minecraft:diamond 3
item replace block 100 64 100 container.14 with minecraft:experience_bottle 8

# Spawn the replacement boss (a husk: it does not burn in daylight while the arena waits for players).
summon minecraft:husk 100 65 104 {Tags:["arena_demo_boss"],CustomName:'{"text":"Arena Boss"}',PersistenceRequired:1b}
