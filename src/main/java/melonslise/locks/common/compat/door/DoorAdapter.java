package melonslise.locks.common.compat.door;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Door-family specific knowledge: how to find a whole door from one of its blocks, what a native request on it would
 * change, how to close it safely for locking, and how a binding follows its geometry. Adapters are chosen by
 * {@link DoorAdapterRegistry} from the block's actual class, never from a name, a tag or an {@code open} property.
 *
 * <p>Every method runs on the logical server, reads loaded chunks only, and is bounded by the door limits.
 */
public interface DoorAdapter
{
	/** Stable id used in diagnostics, e.g. {@code mcwdoors_retracting}. */
	String id();

	/** The mod the door comes from; {@code minecraft} for plain vanilla-style doors. */
	String modId();

	/** Whether the installed version of the door mod, and the protection hooks applied to it, are supported. */
	DoorCompat.Support support();

	/** Whether locks on these doors carry a {@link DoorBinding} because their geometry is irregular or changes. */
	boolean usesBinding();

	/** Whether this adapter's doors may currently receive new locks (config toggles; never affects existing ones). */
	default boolean discoveryEnabled()
	{
		return DoorCompat.discoveryEnabled(this.modId());
	}

	/** The complete door containing {@code pos}, for placement, inspection and the adoption of older locks. */
	DoorTarget resolve(Level level, BlockPos pos);

	/**
	 * What {@code request} at {@code pos} would change, or null when it would change nothing that a lock cares about
	 * (so the native code may run untouched).
	 */
	@Nullable
	DoorPlan plan(Level level, BlockPos pos, BlockState state, DoorRequest request);

	/**
	 * Closes the whole door containing {@code pos} (a leaf and its pair, or a connected assembly) and verifies it. Used
	 * for plain cuboid locks. Runs inside a provisional reservation, so callbacks during the close cannot reopen it.
	 * Writes nothing when it can tell in advance that it cannot finish.
	 */
	LockStateResult closeAt(Level level, BlockPos pos, @Nullable Entity source);

	/** Closes a bound door and verifies it, under the same rules as {@link #closeAt}. */
	default LockStateResult closeBound(Level level, DoorBinding binding, @Nullable Entity source)
	{
		return LockStateResult.UNSUPPORTED;
	}

	/** Whether the door at {@code pos} is physically closed, judged by its native closing rules. */
	boolean isClosedAt(Level level, BlockPos pos);

	default boolean isClosedBound(Level level, DoorBinding binding)
	{
		return false;
	}

	/**
	 * Recomputes a binding after its blocks changed. Returns the binding to keep (the same instance when nothing
	 * changed), a new revision when panels came or went, or null when the door's durable controls are all gone. Throws
	 * {@link IncompleteException} when the door cannot be read right now; the binding is then kept as it is.
	 */
	@Nullable
	default DoorBinding reconcile(Level level, DoorBinding binding)
	{
		return binding;
	}

	/**
	 * The binding grown by columns or members that joined the door while it was open and that no other lock owns, for
	 * an explicit relock by someone allowed to lock it. The same instance when nothing joined.
	 */
	default DoorBinding expand(Level level, DoorBinding binding)
	{
		return binding;
	}

	/** Clears the redstone bookkeeping of the door at {@code pos}, so an unlock later hears the power afresh. */
	default void clearPoweredAt(Level level, BlockPos pos) {}

	default void clearPoweredBound(Level level, DoorBinding binding) {}

	/** Lets the door at {@code pos} react to the redstone it could not hear while locked. */
	default void refreshRedstoneAt(Level level, BlockPos pos) {}

	default void refreshRedstoneBound(Level level, DoorBinding binding) {}

	/** Whether the door block at {@code doorPos} would be destroyed through native survival rules without its support. */
	default boolean dependsOnSupport(Level level, BlockPos doorPos, BlockState doorState)
	{
		return false;
	}

	/** Thrown by reconciliation when part of the door is unloaded: retain, never treat "not loaded" as "gone". */
	final class IncompleteException extends RuntimeException
	{
		public IncompleteException()
		{
			super(null, null, false, false);
		}
	}
}
