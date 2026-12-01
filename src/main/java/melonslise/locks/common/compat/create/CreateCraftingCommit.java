package melonslise.locks.common.compat.create;

import net.minecraft.world.item.ItemStack;

/**
 * The commit point of one Create mechanical-crafter craft, as seen by the key recipe. Create's crafter consumes every
 * grid item and keeps only item-level crafting remainders, so the source lock or key of a key pairing would be lost.
 * While the crafter evaluates its recipe (and only then), the crafter's hook opens a commit here; the key recipe's
 * assembly records the one source item to give back, and the hook adds it to the crafter's output exactly once.
 *
 * <p>Holds no Create types, so the key recipe can call it whether or not Create is installed: without an open commit,
 * {@link #recordPairing} does nothing.
 */
public final class CreateCraftingCommit
{
	/** Receives the source item of the pairing being committed. */
	public interface Sink
	{
		void acceptSourceRemainder(ItemStack remainder);
	}

	private static final ThreadLocal<Sink> ACTIVE = new ThreadLocal<>();

	private CreateCraftingCommit() {}

	public static void begin(Sink sink)
	{
		ACTIVE.set(sink);
	}

	public static void end()
	{
		ACTIVE.remove();
	}

	/** Called by the key recipe's assembly. Records the source remainder for the open commit, if there is one. */
	public static void recordPairing(ItemStack remainder)
	{
		Sink sink = ACTIVE.get();
		if(sink != null && !remainder.isEmpty())
			sink.acceptSourceRemainder(remainder.copy());
	}

	/** Safety net against a commit abandoned by an exception; called once per server tick. */
	public static void clearThread()
	{
		ACTIVE.remove();
	}
}
