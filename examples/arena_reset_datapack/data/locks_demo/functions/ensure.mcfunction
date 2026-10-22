# data/locks_demo/functions/ensure.mcfunction
# Use this deliberately if your reset deleted the old record.
# If a lock already covers the chest it is simply locked again and kept as it was (tier, enchantments, key).
# Only when no lock exists is a new plain iron lock created. A new lock has a NEW key credential: keys made for
# the deleted lock will not open it, and no command can bring the old one back.
execute in minecraft:overworld run locks ensure 120 64 -30 locks:iron_lock
