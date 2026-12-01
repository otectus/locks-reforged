package melonslise.locks.common.recipe;

import melonslise.locks.common.item.LocksItemData;
import net.minecraft.world.item.ItemStack;

/**
 * What an identity-preserving tier upgrade (a diamond lock smithed into a netherite one) keeps and what it re-derives.
 * Works on the upgraded copy only.
 *
 * <p>Kept: the credential (so existing keys still open the upgraded lock), custom name, enchantments, owner, open state
 * and any other data the item carries. Re-derived: the pin count. A lock that was placed and taken back off has the old
 * tier's {@code lock_length} baked into it, and nothing in the item can tell a baked default from a deliberate override,
 * so the value is dropped and the new tier's own length applies when the lock is next placed.
 */
public final class LockUpgradePolicy
{
	private LockUpgradePolicy() {}

	/** Removes tier-derived data from an upgraded lock, in place. */
	public static void rebake(ItemStack upgraded)
	{
		if(upgraded.isEmpty())
			return;
		LocksItemData.clearLength(upgraded);
	}
}
