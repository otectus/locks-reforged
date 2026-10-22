package melonslise.locks.common.worldgen;

import net.minecraft.world.item.Item;

/**
 * The compiled, immutable generation policy: scalar settings plus validated lock pools and id matchers. Built from
 * {@code locks-common.toml} on every config load or reload and published whole, so world-generation worker threads
 * (including C2ME's) only ever see one complete policy.
 *
 * @param randomPool    'Generated Locks' / 'Generated Lock Chances' — chests and barrels without loot scaling
 * @param tiers         'Generated Locks' / 'Loot Value Tiers' — loot-scaled chests and barrels
 * @param doorPool      'Door Generated Locks' / 'Door Generated Lock Weights'
 */
public record GenerationConfig(LockGenerationPolicy.Settings settings, boolean lootScaled, LockPool<Item> randomPool,
	LootTierTable<Item> tiers, LockPool<Item> doorPool, IdMatcher dimensionDeny, IdMatcher lootTableDeny,
	IdMatcher doorStructureAllow, IdMatcher doorStructureDeny)
{
	/** Used before the common config first loads: generation does nothing rather than guessing. */
	public static final GenerationConfig INACTIVE = new GenerationConfig(
		new LockGenerationPolicy.Settings(false, false, false, 0d, -1d, true, 0d, true, 0d), false,
		LockPool.empty(), LootTierTable.empty(), LockPool.empty(), IdMatcher.none(), IdMatcher.none(), IdMatcher.none(), IdMatcher.none());

	/** Whether any container category can generate at all, so discovery can skip the block-entity scan entirely. */
	public boolean anyContainers()
	{
		return this.settings.chests() || this.settings.barrels();
	}
}
