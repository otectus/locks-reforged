# data/locks_demo/functions/load_and_reset.mcfunction
# OPTIONAL: for an arena that nobody is standing in. Adds vanilla chunk tickets for the arena box, then runs the
# reset two seconds later, once the server has loaded those chunks (a ticket loads its chunk on a later tick, not
# during this command). reset_and_release removes the tickets again, so none are left behind.
execute in minecraft:overworld run forceload add 112 -40 128 -24
schedule function locks_demo:reset_and_release 2s replace
