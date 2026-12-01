package melonslise.locks.common.worldgen.locks;

import java.util.Locale;

import javax.annotation.Nullable;

import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockPool;
import melonslise.locks.common.worldgen.LootTierTable;
import net.minecraft.util.RandomSource;

/**
 * Chooses the lock tier for an eligible generated container that has passed its chance roll. Pure and generic, like
 * {@link LootTierTable} and {@link LockPool}, so every branch is unit-tested. It never touches the world.
 *
 * <p>The precedence, applied in this order:
 * <ol>
 * <li>Loot scaling off, or nothing to value (a barrel without a loot table, allowed by 'Barrel Requires Loot Table'
 * = false): the weighted 'Generated Locks' pool, as before.</li>
 * <li>{@link Completeness#COMPLETE} loot, from a table or a container's stored items: the highest tier its value
 * reaches. Below the lowest threshold there is no lock ({@code below_value_threshold}), the deliberate "poor chests stay
 * unlocked" rule, which a known zero (an empty table) also follows.</li>
 * <li>{@link Completeness#PARTIAL} loot: the unknown-loot policy decides, but the lock is never weaker than the tier
 * the understood part already reaches (its <em>known lower bound</em>). So unpriced entries can never suppress a lock
 * that the priced entries justify, and never pull it below that tier.</li>
 * <li>{@link Completeness#UNKNOWN} loot: the unknown-loot policy alone.</li>
 * </ol>
 * Unknown-loot policies: {@link UnknownLootPolicy#WEIGHTED_RANDOM_LOCK} draws from the weighted pool;
 * {@link UnknownLootPolicy#USE_CONFIGURED_TIER} uses 'Unknown Loot Default Tier'; {@link UnknownLootPolicy#SKIP_UNKNOWN}
 * gives no lock ({@code value_unknown}) unless a partial table's known part reaches a tier.
 *
 * <p>The random source must be the candidate's deterministic decision source (see {@link GenerationRolls}), so the
 * same container gets the same tier however many passes evaluate it. It is consumed only by a weighted draw.
 */
public final class GeneratedLockPolicy
{
	private GeneratedLockPolicy() {}

	public enum ValueSource
	{
		/** The container's unresolved loot table. */
		LOOT_TABLE,
		/** The items already stored in a prefilled generated container. */
		CONTENTS,
		/** Nothing to value. */
		NONE
	}

	/** A lock, or the reason there is none. {@code basis} is a short operator-facing explanation. */
	public record Decision<T>(@Nullable T lock, @Nullable Rejection rejection, String basis)
	{
		static <T> Decision<T> lock(T lock, String basis)
		{
			return new Decision<>(lock, null, basis);
		}

		static <T> Decision<T> skip(Rejection rejection, String basis)
		{
			return new Decision<>(null, rejection, basis);
		}

		public boolean locks()
		{
			return this.lock != null;
		}
	}

	/**
	 * @param estimate       the valuation for {@link ValueSource#LOOT_TABLE} or {@link ValueSource#CONTENTS}; ignored
	 *                       otherwise, and treated as unknown when missing
	 * @param configuredTier 'Unknown Loot Default Tier', or null when it does not name a registered lock item
	 */
	public static <T> Decision<T> select(boolean lootScaled, ValueSource source, @Nullable LootEstimate estimate, LootTierTable<T> tiers,
		LockPool<T> pool, UnknownLootPolicy policy, @Nullable T configuredTier, RandomSource rng)
	{
		if(!lootScaled)
			return pick(pool, null, tiers, rng, "loot scaling is off: weighted 'Generated Locks' pool");
		if(source == ValueSource.NONE)
			return pick(pool, null, tiers, rng, "no loot to value: weighted 'Generated Locks' pool");
		if(estimate == null)
			return unknown(policy, null, tiers, pool, configuredTier, rng, "loot could not be valued");
		double value = estimate.expectedValue();
		switch(estimate.completeness())
		{
			case COMPLETE:
			{
				LootTierTable.Tier<T> tier = tiers.tierEntryFor(value);
				if(tier == null)
					return Decision.skip(Rejection.BELOW_VALUE_THRESHOLD, "value " + format(value) + " is below the lowest tier");
				return Decision.lock(tier.value(), "value " + format(value) + " reaches the " + format(tier.threshold()) + " tier");
			}
			case PARTIAL:
				return unknown(policy, tiers.tierEntryFor(value), tiers, pool, configuredTier, rng,
					"partly unpriced loot (known part " + format(value) + ", " + Math.round(estimate.unknownShare() * 100d) + "% unpriced)");
			default:
				return unknown(policy, null, tiers, pool, configuredTier, rng, "unpriced loot");
		}
	}

	private static <T> Decision<T> unknown(UnknownLootPolicy policy, @Nullable LootTierTable.Tier<T> floor, LootTierTable<T> tiers, LockPool<T> pool,
		@Nullable T configuredTier, RandomSource rng, String what)
	{
		String raised = floor == null ? "" : ", at least the " + format(floor.threshold()) + " tier its known part reaches";
		switch(policy)
		{
			case SKIP_UNKNOWN:
				if(floor != null)
					return Decision.lock(floor.value(), what + ": SKIP_UNKNOWN keeps the tier the known part reaches");
				return Decision.skip(Rejection.VALUE_UNKNOWN, what + ": SKIP_UNKNOWN");
			case USE_CONFIGURED_TIER:
				if(configuredTier == null)
				{
					if(floor != null)
						return Decision.lock(floor.value(), what + ": 'Unknown Loot Default Tier' is not a lock item, the known part's tier is used");
					return Decision.skip(Rejection.LOCK_TIER_UNAVAILABLE, what + ": 'Unknown Loot Default Tier' is not a registered lock item");
				}
				return Decision.lock(tiers.atLeast(configuredTier, floor), what + ": configured tier" + raised);
			default:
				return pick(pool, floor, tiers, rng, what + ": weighted 'Generated Locks' pool" + raised);
		}
	}

	private static <T> Decision<T> pick(LockPool<T> pool, @Nullable LootTierTable.Tier<T> floor, LootTierTable<T> tiers, RandomSource rng, String basis)
	{
		T picked = pool.isEmpty() ? null : pool.pick(rng.nextInt(pool.totalWeight()));
		if(picked == null)
		{
			if(floor != null)
				return Decision.lock(floor.value(), basis + "; the pool is empty, so the known part's tier is used");
			return Decision.skip(Rejection.EMPTY_POOL, basis + "; the pool is empty");
		}
		return Decision.lock(tiers.atLeast(picked, floor), basis);
	}

	private static String format(double value)
	{
		return String.format(Locale.ROOT, "%.1f", value);
	}
}
