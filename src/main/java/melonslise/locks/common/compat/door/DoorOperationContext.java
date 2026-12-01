package melonslise.locks.common.compat.door;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Short-lived, server-thread-only scopes around door operations. Two kinds:
 * <ul>
 * <li>an <b>authorized operation</b>: a native request that passed the lock check. It names its level, its actor and
 * the writes it was planned to make, so nested calls belonging to it (the native recursion reaching a guarded helper)
 * can reuse the authorization, and the deferred cleanup can recognise its block changes as an expected transition;</li>
 * <li>a <b>reservation</b>: a Locks-owned close for placing or relocking a lock. While it is open, nothing may open the
 * reserved door, whoever asks; so redstone firing during the close cannot reopen it, and cannot inherit the player's
 * permission to.</li>
 * </ul>
 * Scopes nest as a stack. Closing a scope also discards anything left above it (an inner scope abandoned by an
 * exception), and the server tick clears the stack as a last resort, so no scope can outlive its operation.
 * Nothing here is a global "ignore locks" switch.
 */
public final class DoorOperationContext
{
	private DoorOperationContext() {}

	public static final class Scope implements AutoCloseable
	{
		final Level level;
		@Nullable
		final Entity actor;
		final boolean actorVerified;
		final LongSet expected;
		final boolean reservation;
		// For reservations: the door's footprint as columns (packed x/z) plus a vertical window, so the panels a
		// close generates are recognised too. Null for ordinary operations.
		@Nullable
		final ColumnFootprint footprint;
		private boolean closed;

		Scope(Level level, @Nullable Entity actor, boolean actorVerified, LongSet expected, boolean reservation, @Nullable ColumnFootprint footprint)
		{
			this.level = level;
			this.actor = actor;
			this.actorVerified = actorVerified;
			this.expected = expected;
			this.reservation = reservation;
			this.footprint = footprint;
		}

		boolean covers(BlockPos pos)
		{
			return this.expected.contains(pos.asLong()) || this.footprint != null && this.footprint.contains(pos);
		}

		@Override
		public void close()
		{
			if(this.closed)
				return;
			this.closed = true;
			Deque<Scope> stack = STACK.get();
			// Pop everything above this scope too: anything still there was abandoned by an exception.
			while(!stack.isEmpty())
			{
				Scope top = stack.pop();
				top.closed = true;
				if(top == this)
					break;
			}
		}
	}

	/** Columns (x/z) and a vertical window: a door footprint that tolerates panels appearing below the controls. */
	public record ColumnFootprint(LongSet columns, int minY, int maxY)
	{
		public static long columnKey(int x, int z)
		{
			return BlockPos.asLong(x, 0, z);
		}

		boolean contains(BlockPos pos)
		{
			return pos.getY() >= this.minY && pos.getY() <= this.maxY && this.columns.contains(columnKey(pos.getX(), pos.getZ()));
		}
	}

	private static final ThreadLocal<Deque<Scope>> STACK = ThreadLocal.withInitial(ArrayDeque::new);

	public static Scope authorized(Level level, @Nullable Entity actor, boolean actorVerified, LongSet expected)
	{
		Scope scope = new Scope(level, actor, actorVerified, expected, false, null);
		STACK.get().push(scope);
		return scope;
	}

	public static Scope reserve(Level level, @Nullable Entity actor, LongSet positions, @Nullable ColumnFootprint footprint)
	{
		Scope scope = new Scope(level, actor, actor != null, positions, true, footprint);
		STACK.get().push(scope);
		return scope;
	}

	/** Whether an open scope on this thread expects a change at this position of this level. */
	public static boolean expectsChange(Level level, BlockPos pos)
	{
		Deque<Scope> stack = STACK.get();
		if(stack.isEmpty())
			return false;
		for(Scope scope : stack)
			if(scope.level == level && scope.covers(pos))
				return true;
		return false;
	}

	/** Whether a reservation forbids opening any of these positions right now. */
	public static boolean reservedAgainstOpening(Level level, LongSet positions)
	{
		Deque<Scope> stack = STACK.get();
		if(stack.isEmpty())
			return false;
		for(Scope scope : stack)
		{
			if(!scope.reservation || scope.level != level)
				continue;
			for(long p : positions)
				if(scope.covers(BlockPos.of(p)))
					return true;
		}
		return false;
	}

	/**
	 * Whether {@code pos} belongs to an authorized operation already running on this thread: a nested call (the native
	 * recursion re-entering a guarded helper) may reuse that authorization, but only for positions the operation was
	 * planned to write. Anything else is checked on its own.
	 */
	public static boolean authorizedNested(Level level, BlockPos pos)
	{
		Deque<Scope> stack = STACK.get();
		if(stack.isEmpty())
			return false;
		for(Scope scope : stack)
			if(!scope.reservation && scope.level == level && scope.expected.contains(pos.asLong()))
				return true;
		return false;
	}

	/** The actor of the innermost authorized operation in this level, for helpers that receive no actor of their own. */
	@Nullable
	public static Scope current(Level level)
	{
		Deque<Scope> stack = STACK.get();
		for(Iterator<Scope> it = stack.iterator(); it.hasNext(); )
		{
			Scope scope = it.next();
			if(scope.level == level && !scope.reservation)
				return scope;
		}
		return null;
	}

	@Nullable
	public static Entity actorOf(@Nullable Scope scope)
	{
		return scope == null ? null : scope.actor;
	}

	public static boolean actorVerified(@Nullable Scope scope)
	{
		return scope != null && scope.actorVerified;
	}

	/** Last-resort cleanup at the end of every server tick. Normal operation never leaves anything here. */
	public static void clearThread()
	{
		Deque<Scope> stack = STACK.get();
		for(Scope scope : stack)
			scope.closed = true;
		stack.clear();
	}
}
