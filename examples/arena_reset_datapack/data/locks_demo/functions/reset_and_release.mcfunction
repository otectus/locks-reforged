# data/locks_demo/functions/reset_and_release.mcfunction
# Runs the reset, then removes the chunk tickets load_and_reset added.
function locks_demo:reset
execute in minecraft:overworld run forceload remove 112 -40 128 -24
