# arena:load -- runs on every world load and every /reload (through #minecraft:load).
# It only makes sure the scoreboard objective exists. It never refills, spawns or schedules anything, so a /reload can
# never hand out rewards or start a second boss. (If the objective already exists this line fails harmlessly.)
scoreboard objectives add arena_reset dummy
