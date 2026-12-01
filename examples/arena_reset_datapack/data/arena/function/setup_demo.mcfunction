# arena:setup_demo -- OPTIONAL, for trying the pack in a test world: places the demo chest. Run it once while standing
# near 100 64 100 so the chunk is loaded. It adds no chunk tickets and changes no server setting.
execute in minecraft:overworld run setblock 100 64 100 minecraft:chest[facing=north]
