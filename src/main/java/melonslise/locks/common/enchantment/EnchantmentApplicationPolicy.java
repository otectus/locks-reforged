package melonslise.locks.common.enchantment;

import java.util.Map;
import java.util.function.Predicate;

/**
 * Deliberate application (anvils) of disabled enchantments, as a pure rule over before/after enchantment maps.
 *
 * <p>An operation may carry a disabled enchantment along — repairing, renaming, or combining with something that does
 * not raise it keeps the item's NBT exactly as it was — but it may never newly add a disabled enchantment or raise its
 * level. Frequency weights play no part here: an enabled book is applied deliberately, never randomly refused.
 */
public final class EnchantmentApplicationPolicy
{
	private EnchantmentApplicationPolicy() {}

	/** Whether {@code after} has any disabled enchantment at a higher level than {@code before} (absent counts as 0). */
	public static <K> boolean raisesDisabled(Map<K, Integer> before, Map<K, Integer> after, Predicate<K> disabled)
	{
		for(Map.Entry<K, Integer> entry : after.entrySet())
		{
			K key = entry.getKey();
			if(key == null || !disabled.test(key))
				continue;
			int level = entry.getValue() == null ? 0 : entry.getValue();
			Integer previous = before.get(key);
			if(level > (previous == null ? 0 : previous))
				return true;
		}
		return false;
	}
}
