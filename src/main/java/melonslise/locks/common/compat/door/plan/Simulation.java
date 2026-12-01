package melonslise.locks.common.compat.door.plan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorLimits;
import net.minecraft.core.BlockPos;

/**
 * The modelled effect of one native door operation: every position it would write, with the state it would leave
 * there, computed by replaying the native algorithm against an overlay of the world so that writes made early in the
 * operation influence its later reads exactly as they do in game.
 *
 * <p>A simulation that hits an unreadable position, a limit, or a loop the native code would never leave stops and
 * reports why. Nothing it records is applied to the world.
 */
public final class Simulation<C> implements CellView<C>
{
	public enum Status
	{
		OK,
		/** A position the operation must read is not loaded. */
		INCOMPLETE,
		/** The operation exceeds the door or operation limits. */
		TOO_LARGE,
		/** The native code would not terminate (a downward fill into the void). */
		UNBOUNDED
	}

	private final CellView<C> base;
	public final DoorLimits.Budget budget;
	// Final planned state per written position, in first-write order.
	private final LinkedHashMap<Long, C> writes = new LinkedHashMap<>();
	private Status status = Status.OK;
	private boolean opens;

	public Simulation(CellView<C> base, DoorLimits.Budget budget)
	{
		this.base = base;
		this.budget = budget;
	}

	@Override
	@Nullable
	public C cell(BlockPos pos)
	{
		C written = this.writes.get(pos.asLong());
		return written != null ? written : this.base.cell(pos);
	}

	@Override
	public int minY()
	{
		return this.base.minY();
	}

	@Override
	public int maxY()
	{
		return this.base.maxY();
	}

	/**
	 * Records a write. A write that leaves the cell unchanged is not an effect (the game ignores it too) and costs no
	 * budget. Returns false once the operation budget is exhausted.
	 */
	public boolean write(BlockPos pos, C cell)
	{
		C before = this.cell(pos);
		if(cell.equals(before))
			return true;
		this.writes.put(pos.asLong(), cell);
		if(!this.budget.write())
			return this.fail(Status.TOO_LARGE);
		return true;
	}

	public void markOpening()
	{
		this.opens = true;
	}

	/** Records the first failure; later ones never overwrite it. Always returns false for chaining. */
	public boolean fail(Status status)
	{
		if(this.status == Status.OK)
			this.status = status;
		return false;
	}

	public boolean ok()
	{
		return this.status == Status.OK;
	}

	public Status status()
	{
		return this.status;
	}

	/** Whether the operation opens anything: the property the lock policy cares about. */
	public boolean opens()
	{
		return this.opens;
	}

	public Map<Long, C> writes()
	{
		return Collections.unmodifiableMap(this.writes);
	}

	public boolean writes(BlockPos pos)
	{
		return this.writes.containsKey(pos.asLong());
	}

	public long[] writtenPositions()
	{
		return this.writes.keySet().stream().mapToLong(Long::longValue).toArray();
	}
}
