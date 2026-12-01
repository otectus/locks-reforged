package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockPool;
import melonslise.locks.common.worldgen.LootTierTable;
import melonslise.locks.common.worldgen.locks.GeneratedLockPolicy.Decision;
import melonslise.locks.common.worldgen.locks.GeneratedLockPolicy.ValueSource;
import melonslise.locks.common.worldgen.locks.LootEstimate.Basis;
import net.minecraft.util.RandomSource;

/**
 * Tier selection for an eligible container, with the shipped tiers (wood 3 ... netherite 60). Unknown loot is never
 * treated as empty loot: only a fully understood table may come out below every tier and stay unlocked.
 */
public class GeneratedLockPolicyTest
{
	private static final Function<String, String> ID = id -> id;
	private static final List<String> LOCKS = List.of("wood", "copper", "iron", "steel", "gold", "diamond", "netherite");
	private static final LootTierTable<String> TIERS = LootTierTable.parse("Generated Locks", LOCKS, "Loot Value Tiers",
		List.of(3.0, 6.0, 10.0, 16.0, 24.0, 40.0, 60.0), ID, new ArrayList<>());
	private static final LockPool<String> POOL = LockPool.parse("Generated Locks", LOCKS, "Generated Lock Chances", List.of(3, 3, 3, 2, 2, 1, 1), ID, new ArrayList<>());
	private static final LockPool<String> WOOD_ONLY = LockPool.parse("Generated Locks", List.of("wood"), "Generated Lock Chances", List.of(1), ID, new ArrayList<>());

	private static LootEstimate complete(double value)
	{
		return LootEstimate.complete(value, Basis.ESTIMATED);
	}

	private static LootEstimate partial(double knownPart)
	{
		return new LootEstimate(knownPart, Completeness.PARTIAL, Set.of("apotheosis:random_gem"), 0.25d, Basis.ESTIMATED, Set.of(), Set.of(), false);
	}

	private static LootEstimate unknown()
	{
		return LootEstimate.unknown(Basis.ESTIMATED);
	}

	private static Decision<String> select(LootEstimate estimate, LockPool<String> pool, UnknownLootPolicy policy, String configured)
	{
		return GeneratedLockPolicy.select(true, ValueSource.LOOT_TABLE, estimate, TIERS, pool, policy, configured, RandomSource.create(1L));
	}

	@Test
	void completeLootFollowsTheTiers()
	{
		assertEquals("iron", select(complete(12d), POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).lock());
		assertEquals("netherite", select(complete(600d), POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).lock());
		Decision<String> poor = select(complete(2.9d), POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null);
		assertNull(poor.lock(), "a fully understood poor chest still stays unlocked");
		assertEquals(Rejection.BELOW_VALUE_THRESHOLD, poor.rejection());
		assertEquals(Rejection.BELOW_VALUE_THRESHOLD, select(complete(0d), POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, "iron").rejection(),
			"a known zero is a known zero under every policy");
	}

	@Test
	void partialLootIsNeverWeakerThanItsKnownPart()
	{
		// The known part (12) already reaches iron. The weighted pool may draw anything; a draw below iron is raised.
		for(long seed = 0; seed < 200; ++seed)
		{
			Decision<String> d = GeneratedLockPolicy.select(true, ValueSource.LOOT_TABLE, partial(12d), TIERS, POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null,
				RandomSource.create(seed));
			assertTrue(LOCKS.indexOf(d.lock()) >= LOCKS.indexOf("iron"), "seed " + seed + " gave " + d.lock());
		}
		assertEquals("iron", select(partial(12d), WOOD_ONLY, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).lock(), "a wood draw is raised to iron");
		assertEquals("gold", select(partial(30d), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, "copper").lock(), "a configured tier below the known part is raised");
		assertEquals("diamond", select(partial(12d), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, "diamond").lock(), "and one above it is kept");
	}

	@Test
	void partialLootBelowEveryTierIsNotSuppressed()
	{
		Decision<String> d = select(partial(1d), WOOD_ONLY, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null);
		assertEquals("wood", d.lock(), "unpriced entries keep a low known part from meaning 'no lock'");
		assertEquals("iron", select(partial(0d), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, "iron").lock());
	}

	@Test
	void unknownLootFollowsThePolicy()
	{
		assertEquals("wood", select(unknown(), WOOD_ONLY, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).lock());
		assertEquals("steel", select(unknown(), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, "steel").lock());
		Decision<String> skip = select(unknown(), POOL, UnknownLootPolicy.SKIP_UNKNOWN, "steel");
		assertNull(skip.lock());
		assertEquals(Rejection.VALUE_UNKNOWN, skip.rejection());
	}

	@Test
	void skipUnknownStillKeepsATierThePricedPartReaches()
	{
		assertEquals("copper", select(partial(7d), POOL, UnknownLootPolicy.SKIP_UNKNOWN, null).lock());
		assertEquals(Rejection.VALUE_UNKNOWN, select(partial(1d), POOL, UnknownLootPolicy.SKIP_UNKNOWN, null).rejection());
	}

	@Test
	void unusableFallbacksReportTheirReason()
	{
		assertEquals(Rejection.LOCK_TIER_UNAVAILABLE, select(unknown(), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, null).rejection());
		assertEquals("copper", select(partial(7d), POOL, UnknownLootPolicy.USE_CONFIGURED_TIER, null).lock(), "the known part's tier stands in");
		assertEquals(Rejection.EMPTY_POOL, select(unknown(), LockPool.empty(), UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).rejection());
		assertEquals("copper", select(partial(7d), LockPool.empty(), UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null).lock());
	}

	@Test
	void withoutLootScalingOrSomethingToValueThePoolDecides()
	{
		Decision<String> off = GeneratedLockPolicy.select(false, ValueSource.LOOT_TABLE, complete(0d), TIERS, WOOD_ONLY, UnknownLootPolicy.SKIP_UNKNOWN, null,
			RandomSource.create(3L));
		assertEquals("wood", off.lock(), "loot scaling off keeps the old weighted behaviour, even for a worthless table");
		Decision<String> none = GeneratedLockPolicy.select(true, ValueSource.NONE, null, TIERS, WOOD_ONLY, UnknownLootPolicy.SKIP_UNKNOWN, null, RandomSource.create(3L));
		assertEquals("wood", none.lock(), "a table-less barrel with the loot-table requirement off uses the pool");
	}

	@Test
	void prefilledContentsAreValuedLikeCompleteLoot()
	{
		LootEstimate contents = LootEstimate.complete(45d, Basis.CONTENTS);
		assertEquals("diamond", GeneratedLockPolicy.select(true, ValueSource.CONTENTS, contents, TIERS, POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null,
			RandomSource.create(0L)).lock());
		LootEstimate junk = LootEstimate.complete(1d, Basis.CONTENTS);
		assertEquals(Rejection.BELOW_VALUE_THRESHOLD, GeneratedLockPolicy.select(true, ValueSource.CONTENTS, junk, TIERS, POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK,
			null, RandomSource.create(0L)).rejection());
	}

	@Test
	void theSameCandidateGetsTheSameDecisionOnEveryVisit()
	{
		long seed = GenerationRolls.seed(1234L, "minecraft:overworld", 99L, 0L);
		List<String> first = new ArrayList<>(), second = new ArrayList<>();
		for(int visit = 0; visit < 2; ++visit)
		{
			List<String> into = visit == 0 ? first : second;
			for(long pos = 0; pos < 50; ++pos)
				into.add(GeneratedLockPolicy.select(true, ValueSource.LOOT_TABLE, unknown(), TIERS, POOL, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK, null,
					GenerationRolls.forCandidate(1234L, "minecraft:overworld", pos, 0L)).lock());
		}
		assertEquals(first, second, "a second pass over the same containers rerolls nothing");
		assertFalse(first.stream().distinct().count() == 1, "different containers still get varied tiers");
		assertTrue(seed != GenerationRolls.seed(1234L, "minecraft:overworld", 99L, 1L));
	}
}
