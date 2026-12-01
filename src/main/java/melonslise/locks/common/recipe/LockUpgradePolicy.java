package melonslise.locks.common.recipe;

import javax.annotation.Nullable;

import melonslise.locks.common.item.LockItem;
import net.minecraft.nbt.CompoundTag;

/**
 * What an identity-preserving tier upgrade (a diamond lock smithed into a netherite one) keeps and what it re-derives.
 * Pure: works on the copied item tag only.
 *
 * <p>Kept: the credential (so existing keys still open the upgraded lock), custom name, enchantments, owner, open state
 * and any other data the item carries. Re-derived: the pin count. A lock that was placed and taken back off has the old
 * tier's {@code Length} baked into it, and nothing in the item can tell a baked default from a deliberate override, so
 * the value is dropped and the new tier's own length applies when the lock is next placed.
 */
public final class LockUpgradePolicy
{
	private LockUpgradePolicy() {}

	/** Removes tier-derived fields from an upgraded lock's tag, in place. Null-safe. */
	public static void rebake(@Nullable CompoundTag tag)
	{
		if(tag == null)
			return;
		tag.remove(LockItem.KEY_LENGTH);
	}
}
