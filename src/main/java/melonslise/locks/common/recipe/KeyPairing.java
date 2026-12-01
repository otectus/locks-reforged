package melonslise.locks.common.recipe;

import java.util.Optional;
import java.util.function.IntFunction;

import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;

/**
 * What a key-pairing craft accepts, and the one plan its result and its remainder are both made from.
 *
 * <p>Split into an adapter half that needs registries and tags ({@link #classify(ItemStack)}) and a pure half that does
 * not ({@link #isValidLayout}, {@link #plan(SlotKind[], IntFunction)}), so the rules can be unit-tested without a game.
 *
 * <p>Pairing is side-effect free. The plan only reads the grid; the new key and the returned source are both derived
 * from the same source slot and the same credential, however often and in whatever order a crafting executor asks for
 * them. A lock that has no credential yet is not a valid source here: the server gives it one before the result is
 * evaluated ({@link #prepareSources}), from the crafting grid and Create's mechanical crafter. Any other executor sees no
 * match for such a lock, so it consumes nothing.
 */
public final class KeyPairing
{
	public enum SlotKind
	{
		EMPTY,
		/** A Key Blank: the thing being cut. A slot is one blank whatever its stack size. */
		BLANK,
		/** An unplaced lock, or an already-paired key, to copy the credential from. */
		SOURCE,
		/** Anything else. Its presence fails the whole craft. */
		INVALID
	}

	/**
	 * A validated pairing: which slot is copied, which blank is cut, and the credential the new key gets. Exactly one
	 * blank is consumed; the source slot gets exactly one item back, so a stack of N sources stays N.
	 */
	public record Plan(int sourceSlot, int blankSlot, Credential credential) {}

	private KeyPairing() {}

	public static SlotKind classify(ItemStack stack)
	{
		return switch(KeyCredentials.classify(stack))
		{
			case NONE -> SlotKind.EMPTY;
			case KEY_BLANK -> SlotKind.BLANK;
			// Recognised by item identity and tag, never by the presence of an "Id" NBT field: the 1.7.1 check accepted
			// any item from any mod that happened to use a tag by that name.
			case LOCK, KEY -> SlotKind.SOURCE;
			// The Master Key, key rings, lock picks and unrelated items fail the craft, even when a datapack tags them.
			default -> SlotKind.INVALID;
		};
	}

	/** Exactly one source and exactly one blank, and nothing else in the grid. */
	public static boolean isValidLayout(SlotKind[] kinds)
	{
		int sources = 0, blanks = 0;
		for(SlotKind kind : kinds)
		{
			if(kind == SlotKind.INVALID)
				return false;
			if(kind == SlotKind.BLANK)
				++blanks;
			else if(kind == SlotKind.SOURCE)
				++sources;
			if(sources > 1 || blanks > 1)
				return false;
		}
		return sources == 1 && blanks == 1;
	}

	/**
	 * The plan for a grid, or empty. Pure: {@code credentials} reads a slot's credential without changing anything. A
	 * source whose credential is missing (an unpaired key, an uninitialized lock) or malformed has no plan: a malformed
	 * credential is never replaced, and a key never becomes a "spare" for a credential it does not have.
	 */
	public static Optional<Plan> plan(SlotKind[] kinds, IntFunction<Credential.Read> credentials)
	{
		if(!isValidLayout(kinds))
			return Optional.empty();
		int source = -1, blank = -1;
		for(int a = 0; a < kinds.length; ++a)
			if(kinds[a] == SlotKind.SOURCE)
				source = a;
			else if(kinds[a] == SlotKind.BLANK)
				blank = a;
		Credential.Read read = credentials.apply(source);
		if(read == null || !read.valid())
			return Optional.empty();
		return Optional.of(new Plan(source, blank, read.credential()));
	}

	public static SlotKind[] classify(CraftingContainer inv)
	{
		SlotKind[] kinds = new SlotKind[inv.getContainerSize()];
		for(int a = 0; a < kinds.length; ++a)
			kinds[a] = classify(inv.getItem(a));
		return kinds;
	}

	public static Optional<Plan> plan(CraftingContainer inv)
	{
		return plan(classify(inv), slot -> KeyCredentials.read(inv.getItem(slot)));
	}

	public static boolean matches(CraftingContainer inv)
	{
		return plan(inv).isPresent();
	}

	/** The new key: the plan's credential and nothing else from the source (no owner, enchantments or contents). */
	public static ItemStack result(Plan plan)
	{
		return KeyCredentials.newKey(plan.credential());
	}

	/** Exactly one of the source, with all of its own data, for the plan's source slot. */
	public static ItemStack sourceRemainder(CraftingContainer inv, Plan plan)
	{
		return inv.getItem(plan.sourceSlot()).copyWithCount(1);
	}

	/**
	 * The server-controlled initialization point: before a grid's result is evaluated, a Locks lock with no credential
	 * that is the single source of an otherwise valid pairing gets its credential, so the source and every key cut from
	 * it agree. Call on the logical server only. Returns whether a stack was changed.
	 */
	public static boolean prepareSources(int size, IntFunction<ItemStack> slots)
	{
		SlotKind[] kinds = new SlotKind[size];
		for(int a = 0; a < size; ++a)
			kinds[a] = classify(slots.apply(a));
		if(!isValidLayout(kinds))
			return false;
		for(int a = 0; a < size; ++a)
			if(kinds[a] == SlotKind.SOURCE)
			{
				ItemStack source = slots.apply(a);
				if(KeyCredentials.read(source).status() != Credential.Status.MISSING)
					return false;
				return KeyCredentials.initializeLock(source).isPresent();
			}
		return false;
	}
}
