package melonslise.locks.common.enchantment;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Integer weights for reshaped enchantment pools. Rolls are supplied directly so interval boundaries are tested
 * exactly, with no statistical thresholds. NaN marks candidates that are not Locks enchantments. No Bootstrap.
 */
public class EnchantmentWeightingTest
{
	private static final double OTHER = Double.NaN;

	@Test
	void identityLeavesEveryWeightUntouched()
	{
		int[] baseline = {10, 5, 2, 1};
		assertArrayEquals(baseline, EnchantmentWeighting.weights(baseline, new double[] {OTHER, 1d, 1d, OTHER}));
	}

	@Test
	void wholeNumberFactorsKeepVanillaWeightsExact()
	{
		// Doubling one Locks candidate needs no scaling: vanilla's weights, and therefore its random mapping, stay as is.
		int[] w = EnchantmentWeighting.weights(new int[] {10, 5}, new double[] {OTHER, 2d});
		assertArrayEquals(new int[] {10, 10}, w);
	}

	@Test
	void fractionalFactorsScaleEveryoneByTheSameAmount()
	{
		int[] w = EnchantmentWeighting.weights(new int[] {10, 2, 5}, new double[] {OTHER, OTHER, 0.5d});
		assertArrayEquals(new int[] {10 * EnchantmentWeighting.SCALE, 2 * EnchantmentWeighting.SCALE, 2500}, w);
		// Non-Locks candidates keep their ratio exactly.
		assertEquals(5d, (double) w[0] / w[1], 0d);
	}

	@Test
	void zeroFactorExcludesBeforeSelection()
	{
		int[] w = EnchantmentWeighting.weights(new int[] {5, 5, 10}, new double[] {0d, 1d, OTHER});
		assertEquals(0, w[0]);
		for(long roll = 0; roll < EnchantmentWeighting.total(w); ++roll)
			assertTrue(EnchantmentWeighting.select(w, roll) != 0, "an excluded candidate can never be selected");
	}

	@Test
	void tinyPositiveFactorNeverRoundsToExclusion()
	{
		int[] w = EnchantmentWeighting.weights(new int[] {1, 10}, new double[] {1e-9, OTHER});
		assertEquals(1, w[0], "only 0 excludes; a tiny weight stays selectable");
	}

	@Test
	void selectionBoundariesFollowCumulativeWeights()
	{
		int[] w = {1, 3};
		// Weights 1 and 3: one roll in four lands on the first candidate, three on the second (25% / 75%).
		assertEquals(0, EnchantmentWeighting.select(w, 0));
		assertEquals(1, EnchantmentWeighting.select(w, 1));
		assertEquals(1, EnchantmentWeighting.select(w, 3));
		assertEquals(-1, EnchantmentWeighting.select(w, 4), "a roll past the total selects nothing");
		assertEquals(-1, EnchantmentWeighting.select(w, -1));
	}

	@Test
	void multiplyingEveryCandidateChangesNothing()
	{
		int[] once = EnchantmentWeighting.weights(new int[] {1, 3}, new double[] {1d, 1d});
		int[] doubled = EnchantmentWeighting.weights(new int[] {1, 3}, new double[] {2d, 2d});
		assertEquals((double) once[0] / EnchantmentWeighting.total(once), (double) doubled[0] / EnchantmentWeighting.total(doubled), 0d);
	}

	@Test
	void emptyAndAllZeroPoolsSelectNothing()
	{
		assertEquals(0, EnchantmentWeighting.weights(new int[0], new double[0]).length);
		assertEquals(-1, EnchantmentWeighting.select(new int[0], 0));
		int[] zeros = EnchantmentWeighting.weights(new int[] {5, 2}, new double[] {0d, 0d});
		assertEquals(0L, EnchantmentWeighting.total(zeros));
		assertEquals(-1, EnchantmentWeighting.select(zeros, 0));
	}

	@Test
	void invalidInputsAreRefused()
	{
		assertThrows(IllegalArgumentException.class, () -> EnchantmentWeighting.weights(new int[] {1}, new double[] {1d, 1d}));
		assertThrows(IllegalArgumentException.class, () -> EnchantmentWeighting.weights(new int[] {-1}, new double[] {1d}));
		assertThrows(IllegalArgumentException.class, () -> EnchantmentWeighting.weights(new int[] {1}, new double[] {-0.5d}));
		assertThrows(IllegalArgumentException.class, () -> EnchantmentWeighting.weights(new int[] {1}, new double[] {Double.POSITIVE_INFINITY}));
	}

	@Test
	void hugePoolsAreBroughtUnderTheIntTotal()
	{
		int[] w = EnchantmentWeighting.weights(new int[] {Integer.MAX_VALUE, Integer.MAX_VALUE, 1}, new double[] {OTHER, OTHER, 0.5d});
		assertTrue(EnchantmentWeighting.total(w) <= Integer.MAX_VALUE);
		for(int weight : w)
			assertTrue(weight > 0, "positive weights stay positive after fitting");
	}
}
