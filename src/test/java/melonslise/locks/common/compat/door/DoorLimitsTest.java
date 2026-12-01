package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Door limits: hard ceilings, exhaustion that stays exhausted, and overflow-safe span checks. */
public class DoorLimitsTest
{
	@Test
	void configuredValuesAreClampedToTheHardCeilings()
	{
		DoorLimits limits = new DoorLimits(Integer.MAX_VALUE, -5, 100_000);
		assertEquals(DoorLimits.HARD_MAX_MEMBERS, limits.maxMembers());
		assertEquals(1, limits.maxOperationBlocks());
		assertEquals(DoorLimits.HARD_MAX_SPAN, limits.maxSpan());
	}

	@Test
	void aBudgetStopsAtItsLimitAndStaysStopped()
	{
		DoorLimits.Budget budget = new DoorLimits(2, 3, 8).budget();
		assertTrue(budget.member());
		assertTrue(budget.member());
		assertFalse(budget.member(), "the third member is one too many");
		assertTrue(budget.exhausted());
		assertFalse(budget.write(), "an exhausted budget refuses everything");
	}

	@Test
	void spanChecksDoNotOverflow()
	{
		DoorLimits limits = new DoorLimits(10, 10, 64);
		assertTrue(limits.withinSpan(0, 63));
		assertFalse(limits.withinSpan(0, 64));
		assertFalse(limits.withinSpan(Integer.MIN_VALUE, Integer.MAX_VALUE), "the extreme difference does not wrap around");
	}
}
