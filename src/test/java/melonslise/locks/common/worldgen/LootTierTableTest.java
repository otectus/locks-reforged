package melonslise.locks.common.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/** Loot-scaled tiers: the highest threshold reached wins; below every threshold means no lock. No Bootstrap. */
public class LootTierTableTest
{
	private static final Function<String, String> ID = id -> id;

	@Test
	void highestReachedThresholdWins()
	{
		List<String> diag = new ArrayList<>();
		LootTierTable<String> t = LootTierTable.parse("Generated Locks", List.of("wood", "iron", "diamond"), "Loot Value Tiers", List.of(3.0, 10.0, 40.0), ID, diag);
		assertTrue(diag.isEmpty());
		assertNull(t.tierFor(2.99), "below every threshold: no lock (below_value_threshold)");
		assertEquals("wood", t.tierFor(3.0), "a threshold is inclusive");
		assertEquals("iron", t.tierFor(39.9));
		assertEquals("diamond", t.tierFor(1000));
		assertNull(t.tierFor(Double.NaN));
	}

	@Test
	void aChosenLockIsRaisedToAKnownFloor()
	{
		LootTierTable<String> t = LootTierTable.parse("Generated Locks", List.of("wood", "iron", "diamond"), "Loot Value Tiers", List.of(3.0, 10.0, 40.0), ID, new ArrayList<>());
		LootTierTable.Tier<String> iron = t.tierEntryFor(12.0);
		assertEquals(10.0, iron.threshold());
		assertEquals("iron", t.atLeast("wood", iron), "a weaker candidate is raised to the floor");
		assertEquals("diamond", t.atLeast("diamond", iron), "a stronger one is kept");
		assertEquals("iron", t.atLeast("custom", iron), "a lock without a tier ranks below every tier");
		assertEquals("wood", t.atLeast("wood", null), "no floor, no change");
		assertNull(t.tierEntryFor(1.0));
	}

	@Test
	void invalidThresholdsAreDroppedWithDiagnostics()
	{
		List<String> diag = new ArrayList<>();
		LootTierTable<String> t = LootTierTable.parse("Generated Locks", List.of("a", "b", "c"), "Loot Value Tiers", List.of(-1.0, Double.NaN, 5.0), ID, diag);
		assertEquals(2, diag.size());
		assertNull(t.tierFor(4.0));
		assertEquals("c", t.tierFor(5.0));
	}

	@Test
	void misalignedAndDuplicateThresholdsAreReported()
	{
		List<String> diag = new ArrayList<>();
		LootTierTable.parse("Generated Locks", List.of("a", "b"), "Loot Value Tiers", List.of(5.0, 5.0, 9.0), ID, diag);
		assertEquals(2, diag.size(), "one for the length mismatch, one for the repeated threshold");
	}
}
