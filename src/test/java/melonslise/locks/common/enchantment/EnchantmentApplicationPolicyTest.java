package melonslise.locks.common.enchantment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The anvil rule for disabled enchantments: carry, never add or raise. Strings stand in for enchantments. No Bootstrap.
 */
public class EnchantmentApplicationPolicyTest
{
	private static final Set<String> DISABLED = Set.of("shocking");

	private static boolean raises(Map<String, Integer> before, Map<String, Integer> after)
	{
		return EnchantmentApplicationPolicy.raisesDisabled(before, after, DISABLED::contains);
	}

	@Test
	void newlyAddingADisabledEnchantmentIsRefused()
	{
		assertTrue(raises(Map.of(), Map.of("shocking", 1)));
	}

	@Test
	void raisingADisabledEnchantmentIsRefused()
	{
		assertTrue(raises(Map.of("shocking", 2), Map.of("shocking", 3)));
	}

	@Test
	void repairOrRenameKeepsTheDisabledEnchantment()
	{
		assertFalse(raises(Map.of("shocking", 2), Map.of("shocking", 2)), "carrying it along is allowed");
	}

	@Test
	void enabledBooksStillApplyAlongsideADisabledOne()
	{
		assertFalse(raises(Map.of("shocking", 2), Map.of("shocking", 2, "sturdy", 1)));
		assertFalse(raises(Map.of(), Map.of("sturdy", 3)), "a deliberately applied enabled book is never refused");
	}
}
