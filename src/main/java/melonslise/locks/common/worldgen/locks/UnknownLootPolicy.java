package melonslise.locks.common.worldgen.locks;

/**
 * What a generated container gets when its loot cannot be fully valued: a table using entry serializers the estimator
 * cannot price, a table that is loaded but unreadable, or a partly understood one whose known part reaches no tier.
 * Fully understood tables always follow 'Loot Value Tiers', including the "below the lowest threshold, no lock" rule.
 */
public enum UnknownLootPolicy
{
	/** Default. The ordinary generation chance has already applied; the tier comes from the weighted 'Generated Locks' pool. */
	WEIGHTED_RANDOM_LOCK,
	/** No lock, unless the understood part of a partial table already reaches a tier. */
	SKIP_UNKNOWN,
	/** The tier named by 'Unknown Loot Default Tier'. */
	USE_CONFIGURED_TIER
}
