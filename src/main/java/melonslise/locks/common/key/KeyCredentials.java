package melonslise.locks.common.key;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

import melonslise.locks.common.capability.KeyRingInventory;
import melonslise.locks.common.init.LocksItemTags;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.init.LocksTagHelper;
import melonslise.locks.common.item.KeyItem;
import melonslise.locks.common.item.KeyRingItem;
import melonslise.locks.common.item.LockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The one credential policy for every place that reads or creates a lock or key credential: held keys, held and worn
 * key rings, Carry On, key pairing, commands, placement and saved-data validation.
 *
 * <p>Classification is by item identity first and tag second, so a datapack that puts the Master Key, a key ring, a
 * blank or a lock pick into {@code locks:keys} never turns it into an ordinary key. Reading never writes: a credential
 * is only created by {@link #initializeLock}, on the server, for a Locks lock that has none.
 */
public final class KeyCredentials
{
	private KeyCredentials() {}

	public enum Kind
	{
		NONE,
		/** A Locks lock item, or an item a pack added to {@code locks:locks}. */
		LOCK,
		/** An ordinary key: {@code locks:key} or an item a pack added to {@code locks:keys}. */
		KEY,
		MASTER_KEY,
		KEY_RING,
		KEY_BLANK,
		LOCK_PICK,
		OTHER
	}

	public static Kind classify(ItemStack stack)
	{
		if(stack.isEmpty())
			return Kind.NONE;
		Item item = stack.getItem();
		// Explicit identities before any tag: these items have their own rules and must never pass as a key or a lock.
		if(item == LocksItems.MASTER_KEY.get())
			return Kind.MASTER_KEY;
		if(item instanceof KeyRingItem)
			return Kind.KEY_RING;
		if(item == LocksItems.KEY_BLANK.get())
			return Kind.KEY_BLANK;
		if(LocksTagHelper.isLockPick(stack))
			return Kind.LOCK_PICK;
		if(item instanceof LockItem)
			return Kind.LOCK;
		if(item instanceof KeyItem)
			return Kind.KEY;
		if(stack.is(LocksItemTags.LOCKS))
			return Kind.LOCK;
		if(stack.is(LocksItemTags.KEYS))
			return Kind.KEY;
		return Kind.OTHER;
	}

	/** The stack's credential and its status, read without any change. An empty stack reads as missing. */
	public static Credential.Read read(ItemStack stack)
	{
		if(stack.isEmpty())
			return Credential.read(null);
		return Credential.read(stack.getTag());
	}

	/** The credential an ordinary key presents, or empty for anything else, an unpaired key or a malformed one. */
	public static Optional<Credential> keyCredential(ItemStack stack)
	{
		if(classify(stack) != Kind.KEY)
			return Optional.empty();
		Credential.Read read = read(stack);
		return read.valid() ? Optional.of(read.credential()) : Optional.empty();
	}

	/** Whether this key presents exactly this credential. */
	public static boolean keyMatches(ItemStack stack, Credential credential)
	{
		return credential != null && keyCredential(stack).map(credential::equals).orElse(false);
	}

	/** Whether a stack may live in a key ring: an ordinary paired key with a well-formed credential, nothing else. */
	public static boolean isRingStorable(ItemStack stack)
	{
		return keyCredential(stack).isPresent();
	}

	/**
	 * Every distinct credential a key ring presents, from its validated logical contents (never its raw NBT), in slot
	 * order. Rings, blanks, picks, malformed and unpaired keys stored by older builds present nothing.
	 */
	public static Set<Credential> ringCredentials(ItemStack ring)
	{
		Set<Credential> out = new LinkedHashSet<>();
		if(classify(ring) != Kind.KEY_RING)
			return out;
		for(ItemStack key : KeyRingInventory.validatedContents(ring))
			keyCredential(key).ifPresent(out::add);
		return out;
	}

	/**
	 * The server-side creation path for a lock item: a Locks lock that has no credential yet gets a fresh modern one.
	 * Returns the credential the stack ends up with, or empty when it is malformed (left exactly as it is, since inventing
	 * a replacement would silently orphan its keys) or the stack is not a Locks lock. Never called for keys: an unpaired
	 * key stays inert.
	 */
	public static Optional<Credential> initializeLock(ItemStack stack)
	{
		if(stack.isEmpty() || !(stack.getItem() instanceof LockItem))
			return Optional.empty();
		Credential.Read read = read(stack);
		if(read.status() == Credential.Status.VALID)
			return Optional.of(read.credential());
		if(read.status() == Credential.Status.MALFORMED)
			return Optional.empty();
		Credential fresh = Credential.generate();
		Credential.write(stack.getOrCreateTag(), fresh);
		return Optional.of(fresh);
	}

	/** A new paired key carrying {@code credential} and nothing copied from its source. */
	public static ItemStack newKey(Credential credential)
	{
		ItemStack key = new ItemStack(LocksItems.KEY.get());
		Credential.write(key.getOrCreateTag(), credential);
		return key;
	}
}
