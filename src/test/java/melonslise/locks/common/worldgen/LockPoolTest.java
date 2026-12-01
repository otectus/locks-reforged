package melonslise.locks.common.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/**
 * Parsing of the generation lists. Invalid entries are dropped with a diagnostic that names the key and value, zero
 * weights quietly exclude, and an empty pool is legal. Strings stand in for items. No Bootstrap.
 */
public class LockPoolTest
{
	private static Function<String, String> knownLocks(List<String> diagnostics)
	{
		return id ->
		{
			if(id.startsWith("locks:"))
				return id;
			diagnostics.add("'Generated Locks' entry '" + id + "' is not a lock item; ignored");
			return null;
		};
	}

	@Test
	void weightedPickFollowsCumulativeWeights()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("Door Generated Locks", List.of("locks:wood", "locks:copper", "locks:iron"),
			"Door Generated Lock Weights", List.of(4, 3, 1), knownLocks(diag), diag);
		assertTrue(diag.isEmpty());
		assertEquals(8, pool.totalWeight());
		assertEquals("locks:wood", pool.pick(0));
		assertEquals("locks:wood", pool.pick(3));
		assertEquals("locks:copper", pool.pick(4));
		assertEquals("locks:copper", pool.pick(6));
		assertEquals("locks:iron", pool.pick(7));
		assertNull(pool.pick(8));
		assertNull(pool.pick(-1));
	}

	@Test
	void zeroWeightsExcludeSilently()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("k", List.of("locks:a", "locks:b"), "w", List.of(0, 2), knownLocks(diag), diag);
		assertTrue(diag.isEmpty());
		assertEquals(List.of("locks:b"), pool.values());
	}

	@Test
	void invalidEntriesAreDroppedWithNamedDiagnostics()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("Generated Locks", List.of("minecraft:stick", "locks:a", "locks:b"),
			"Generated Lock Chances", Arrays.asList(5, -2, 3), knownLocks(diag), diag);
		assertEquals(List.of("locks:b"), pool.values());
		assertEquals(2, diag.size());
		assertTrue(diag.stream().anyMatch(d -> d.contains("minecraft:stick")));
		assertTrue(diag.stream().anyMatch(d -> d.contains("Generated Lock Chances") && d.contains("-2")));
	}

	@Test
	void misalignedListsUseOnlyThePairsAndSaySo()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("Generated Locks", List.of("locks:a", "locks:b", "locks:c"), "Generated Lock Chances", List.of(1, 1),
			knownLocks(diag), diag);
		assertEquals(2, pool.size());
		assertEquals(1, diag.size());
		assertTrue(diag.get(0).contains("Generated Locks") && diag.get(0).contains("Generated Lock Chances"));
	}

	@Test
	void totalWeightOverflowStopsAtTheOverflowingEntry()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("k", List.of("locks:a", "locks:b", "locks:c"), "w",
			List.of(Integer.MAX_VALUE - 5, 10, 1), knownLocks(diag), diag);
		assertEquals(List.of("locks:a"), pool.values());
		assertEquals(Integer.MAX_VALUE - 5, pool.totalWeight());
		assertTrue(diag.get(0).contains("exceeds"));
	}

	@Test
	void emptyPoolIsLegalAndYieldsNothing()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("k", List.of(), "w", List.of(), knownLocks(diag), diag);
		assertTrue(pool.isEmpty());
		assertNull(pool.pick(0));
		assertTrue(LockPool.<String>empty().isEmpty());
	}

	@Test
	void fractionalWeightsAreRejected()
	{
		List<String> diag = new ArrayList<>();
		LockPool<String> pool = LockPool.parse("k", List.of("locks:a", "locks:b"), "w", List.<Number>of(1.5d, 2), knownLocks(diag), diag);
		assertEquals(List.of("locks:b"), pool.values());
		assertEquals(1, diag.size());
	}
}
