package melonslise.locks.common.worldgen;

import javax.annotation.Nullable;

import melonslise.locks.common.worldgen.locks.ContainerSettings;
import melonslise.locks.common.worldgen.locks.LootValueSettings;
import net.minecraft.world.item.Item;

/**
 * The compiled, immutable generation policy: scalar settings plus validated lock pools and id matchers. Built from
 * {@code locks-common.toml} on every config load or reload and published whole, so world-generation worker threads
 * (including C2ME's) only ever see one complete policy.
 *
 * @param containers          '[Generated Containers]' plus 'Generate Trapped Chest Locks'
 * @param lootValues          the loot valuation formula and its override lists
 * @param randomPool          'Generated Locks' / 'Generated Lock Chances' — chests and barrels without loot scaling
 * @param tiers               'Generated Locks' / 'Loot Value Tiers' — loot-scaled chests and barrels
 * @param unknownTier         'Unknown Loot Default Tier', or null when it names no registered lock item
 * @param doorPool            'Door Generated Locks' / 'Door Generated Lock Weights'
 * @param containerBlockAllow 'Generated Container Block Allowlist'; empty allows every supported container
 * @param containerBlockDeny  'Generated Container Block Denylist'; wins over the allowlist
 */
public record GenerationConfig(LockGenerationPolicy.Settings settings, ContainerSettings containers, boolean lootScaled, LootValueSettings lootValues,
	LockPool<Item> randomPool, LootTierTable<Item> tiers, @Nullable Item unknownTier, LockPool<Item> doorPool, IdMatcher dimensionDeny,
	IdMatcher lootTableDeny, IdMatcher lootTableAllow, BlockMatcher containerBlockAllow, BlockMatcher containerBlockDeny,
	IdMatcher doorStructureAllow, IdMatcher doorStructureDeny)
{
	/** Used before the common config first loads: generation does nothing rather than guessing. */
	public static final GenerationConfig INACTIVE = new GenerationConfig(
		new LockGenerationPolicy.Settings(false, false, false, 0d, -1d, true, 0d, true, 0d), ContainerSettings.INACTIVE, false, LootValueSettings.DEFAULTS,
		LockPool.empty(), LootTierTable.empty(), null, LockPool.empty(), IdMatcher.none(), IdMatcher.none(), IdMatcher.none(), BlockMatcher.NONE,
		BlockMatcher.NONE, IdMatcher.none(), IdMatcher.none());

	/** Whether any container category can generate at all, so discovery can skip the block-entity scan entirely. */
	public boolean anyContainers()
	{
		return this.containers.enabled() && (this.settings.chests() || this.settings.barrels());
	}
}
