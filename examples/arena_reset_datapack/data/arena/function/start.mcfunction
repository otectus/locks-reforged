# arena:start -- run by an operator (or your own trigger) to start the reset loop.
# Clears any pending cycle first, so starting twice never runs two loops.
schedule clear arena:cycle
scoreboard players set #failed arena_reset 0
function arena:cycle
