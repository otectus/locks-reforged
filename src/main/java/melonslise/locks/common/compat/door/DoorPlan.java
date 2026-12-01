package melonslise.locks.common.compat.door;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.common.compat.door.plan.Simulation;
import net.minecraft.core.BlockPos;

/**
 * What one native request would do: whether it opens anything, every position whose locks must agree, and every
 * position it is expected to write. The expected writes travel with an authorized operation so the deferred cleanup
 * can tell an ordinary panel retraction from a destroyed door.
 *
 * <p>A plan whose {@link #status} is not {@link DoorOutcome#RESOLVED} could not be modelled safely (unloaded part,
 * limit, unbounded native loop); the guard refuses it whenever a lock might be involved.
 */
public final class DoorPlan
{
	public final DoorAdapter adapter;
	public final DoorOutcome status;
	public final boolean opens;
	// Positions whose covering locks decide the request. Includes the written positions and, for indivisible doors,
	// every member of each assembly the request moves.
	public final LongSet affected;
	public final LongSet writes;

	public DoorPlan(DoorAdapter adapter, DoorOutcome status, boolean opens, LongSet affected, LongSet writes)
	{
		this.adapter = adapter;
		this.status = status;
		this.opens = opens;
		this.affected = affected;
		this.writes = writes;
	}

	public static DoorPlan failed(DoorAdapter adapter, DoorOutcome status, BlockPos at)
	{
		LongSet affected = new LongOpenHashSet();
		affected.add(at.asLong());
		return new DoorPlan(adapter, status, true, affected, new LongOpenHashSet());
	}

	/** A plan from a simulated native replay. Writes are also affected positions. */
	public static DoorPlan fromSimulation(DoorAdapter adapter, Simulation<?> sim, BlockPos at)
	{
		if(!sim.ok())
			return failed(adapter, sim.status() == Simulation.Status.INCOMPLETE ? DoorOutcome.INCOMPLETE : DoorOutcome.TOO_LARGE, at);
		LongSet writes = new LongOpenHashSet(sim.writtenPositions());
		LongSet affected = new LongOpenHashSet(writes);
		affected.add(at.asLong());
		return new DoorPlan(adapter, DoorOutcome.RESOLVED, sim.opens(), affected, writes);
	}

	public boolean ok()
	{
		return this.status == DoorOutcome.RESOLVED;
	}

	public boolean isEmpty()
	{
		return this.writes.isEmpty() && !this.opens;
	}
}
