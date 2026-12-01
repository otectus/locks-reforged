package melonslise.locks.common.util;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.world.item.ItemStack;

/**
 * The lock item a record stores: the item a player gets back when the lock is removed, and the source of its tier,
 * enchantments and owner. It must always describe the same lock as the record itself.
 */
public final class LockStacks
{
	private LockStacks() {}

	/**
	 * Normalizes the single stack a record is about to store, before its Lock is built from it: a fresh lock gets its
	 * credential (only ever on this, the creation path) and its tier's pin count is baked in. Idempotent. A malformed
	 * credential is left as it is; {@link Lock#from} then refuses the stack.
	 */
	public static void prepare(ItemStack stack)
	{
		KeyCredentials.initializeLock(stack);
		LockItem.bakeLength(stack);
	}

	/** The stack's well-formed credential, or null. Reads only. */
	@Nullable
	public static Credential credentialOf(ItemStack stack)
	{
		Credential.Read read = KeyCredentials.read(stack);
		return read.valid() ? read.credential() : null;
	}

	/**
	 * Brings a loaded record's stored item back in line with the record, where the record is clearly the authority: an
	 * item saved without a credential or pin count (the pre-1.8.2 placement order copied the item before the lock was
	 * initialized) receives the record's. Everything else on the item is left alone. An item that carries a different,
	 * well-formed credential is reported and not changed: which of the two its owner's keys follow cannot be told from the
	 * save. Touches only this freshly read stack, so it is safe while a chunk is deserialized off the main thread.
	 *
	 * @return whether the stack was changed
	 */
	public static boolean reconcile(int recordId, Lock lock, ItemStack stack)
	{
		if(stack.isEmpty())
			return false;
		boolean changed = false;
		Credential.Read read = KeyCredentials.read(stack);
		if(read.status() == Credential.Status.MISSING)
		{
			LocksItemData.writeCredential(stack, lock.credential);
			changed = true;
		}
		else if(read.status() == Credential.Status.MALFORMED || !lock.credential.equals(read.credential()))
			Locks.LOGGER.warn("Lock record {} stores an item whose credential does not match the lock; the record's credential stays authoritative and the item is left unchanged", recordId);
		if(LocksItemData.getLength(stack).isEmpty() && lock.hasCombo())
		{
			LocksItemData.setLength(stack, lock.getLength());
			changed = true;
		}
		return changed;
	}
}
