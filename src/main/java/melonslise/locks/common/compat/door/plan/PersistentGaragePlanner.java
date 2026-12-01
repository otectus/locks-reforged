package melonslise.locks.common.compat.door.plan;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.TreeSet;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorOutcome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Planning for the persistent-panel garage doors of Macaw's Doors 1.1.2 (the NeoForge 1.21.1 release; its garage code
 * is unchanged from the Forge 1.20.1 release). Every panel is a real block
 * that only changes its {@code open} flag. The private {@code garageDoor(level, pos, open, facing)} recursion visits the
 * whole 3x3x3 neighbourhood (diagonals included) and continues through blocks of the same identity and the same facing
 * whose {@code open} differs from the request; {@code useItemOn} and {@code neighborChanged} add their own writes around it,
 * and the public {@code openDoor} changes one panel.
 *
 * <p>Identity is the 26-connected component of same-block, same-facing panels, independent of their open flags; effects
 * replay the native recursion from the actual current states, so a malformed mixed-state door is planned exactly as the
 * game would act on it.
 */
public final class PersistentGaragePlanner
{
	public static final String PROVIDER = "locks:mcwdoors_persistent";
	public static final int SCHEMA = 1;

	private PersistentGaragePlanner() {}

	// ---- Effects ----------------------------------------------------------------------------------------------------

	/** {@code useItemOn}: recurse towards the opposite of the clicked panel's flag, then write the clicked state cycled. */
	public static Simulation<GarageCell> simulateUse(CellView<GarageCell> view, BlockPos pos, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		GarageCell clicked = view.cell(pos);
		if(clicked == null)
		{
			sim.fail(Simulation.Status.INCOMPLETE);
			return sim;
		}
		if(clicked.kind() != GarageCell.Kind.GARAGE)
			return sim;
		boolean open = !clicked.open();
		garageDoor(sim, clicked.block(), pos, open, clicked.facing());
		if(sim.ok())
			sim.write(pos, clicked.withOpen(open));
		if(open && !sim.writes().isEmpty())
			sim.markOpening();
		return sim;
	}

	/**
	 * {@code neighborChanged} with the power the native code would compute (the block and the one above): a changed
	 * power is written first, then a panel whose open flag disagrees with the power recurses towards it.
	 */
	public static Simulation<GarageCell> simulateNeighborChanged(CellView<GarageCell> view, BlockPos pos, boolean powered, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		GarageCell incoming = view.cell(pos);
		if(incoming == null)
		{
			sim.fail(Simulation.Status.INCOMPLETE);
			return sim;
		}
		if(incoming.kind() != GarageCell.Kind.GARAGE || incoming.powered() == powered)
			return sim;
		sim.write(pos, incoming.withPowered(powered));
		if(incoming.open() != powered)
		{
			garageDoor(sim, incoming.block(), pos, !incoming.open(), incoming.facing());
			if(powered && !sim.writes().isEmpty())
				sim.markOpening();
		}
		return sim;
	}

	/** The public single-panel {@code openDoor(level, state, pos, open)}. */
	public static Simulation<GarageCell> simulateOpenDoor(CellView<GarageCell> view, Object block, BlockPos pos, boolean open, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		GarageCell cell = view.cell(pos);
		if(cell == null)
		{
			sim.fail(Simulation.Status.INCOMPLETE);
			return sim;
		}
		if(cell.isBlock(block) && cell.open() != open)
		{
			sim.write(pos, cell.withOpen(open));
			if(open)
				sim.markOpening();
		}
		return sim;
	}

	/** A direct {@code garageDoor(level, pos, open, facing)} call. */
	public static Simulation<GarageCell> simulateGarageDoor(CellView<GarageCell> view, Object block, BlockPos pos, boolean open, Direction facing, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		garageDoor(sim, block, pos, open, facing);
		if(open && !sim.writes().isEmpty())
			sim.markOpening();
		return sim;
	}

	private record Frame(BlockPos pos, int[] next) {}

	/**
	 * The native recursion as an explicit stack, visiting offsets in the native order (x outer, then y, then z, each
	 * from -1 to 1) so writes and reads interleave exactly as in game.
	 */
	private static void garageDoor(Simulation<GarageCell> sim, Object block, BlockPos start, boolean open, Direction facing)
	{
		Deque<Frame> stack = new ArrayDeque<>();
		if(!visit(sim, block, start, open, facing, stack))
			return;
		while(!stack.isEmpty() && sim.ok())
		{
			Frame frame = stack.peek();
			int index = frame.next[0];
			if(index >= 27)
			{
				stack.pop();
				continue;
			}
			frame.next[0] = index + 1;
			BlockPos next = frame.pos.offset(index / 9 - 1, index / 3 % 3 - 1, index % 3 - 1);
			if(!sim.budget.step())
			{
				sim.fail(Simulation.Status.TOO_LARGE);
				return;
			}
			if(!visit(sim, block, next, open, facing, stack))
				return;
		}
	}

	/** One native call: write and push a frame when the panel matches, otherwise nothing. False on failure. */
	private static boolean visit(Simulation<GarageCell> sim, Object block, BlockPos pos, boolean open, Direction facing, Deque<Frame> stack)
	{
		GarageCell cell = sim.cell(pos);
		if(cell == null)
			return sim.fail(Simulation.Status.INCOMPLETE);
		if(!cell.isBlock(block) || cell.open() == open || cell.facing() != facing)
			return true;
		if(!sim.write(pos, cell.withOpen(open)))
			return false;
		stack.push(new Frame(pos, new int[] { 0 }));
		return true;
	}

	// ---- Identity ---------------------------------------------------------------------------------------------------

	/** @param anchor the top of the start panel's own column: a persistent member, stable whatever the open state */
	public record Assembly(Object block, Direction facing, BlockPos anchor, long[] members) {}

	public record Resolution(DoorOutcome outcome, @Nullable Assembly assembly) {}

	public static Resolution resolve(CellView<GarageCell> view, BlockPos start, DoorLimits.Budget budget)
	{
		GarageCell startCell = view.cell(start);
		if(startCell == null)
			return new Resolution(DoorOutcome.INCOMPLETE, null);
		if(startCell.kind() != GarageCell.Kind.GARAGE)
			return new Resolution(DoorOutcome.NOT_APPLICABLE, null);
		Object block = startCell.block();
		Direction facing = startCell.facing();
		TreeSet<Long> members = new TreeSet<>();
		Deque<BlockPos> queue = new ArrayDeque<>();
		members.add(start.asLong());
		queue.add(start);
		budget.member();
		while(!queue.isEmpty())
		{
			BlockPos pos = queue.poll();
			for(int dx = -1; dx <= 1; ++dx)
				for(int dy = -1; dy <= 1; ++dy)
					for(int dz = -1; dz <= 1; ++dz)
					{
						if(dx == 0 && dy == 0 && dz == 0)
							continue;
						BlockPos next = pos.offset(dx, dy, dz);
						if(members.contains(next.asLong()))
							continue;
						if(!budget.step())
							return new Resolution(DoorOutcome.TOO_LARGE, null);
						GarageCell cell = view.cell(next);
						if(cell == null)
							return new Resolution(DoorOutcome.INCOMPLETE, null);
						if(!cell.isBlock(block) || cell.facing() != facing)
							continue;
						if(!budget.member() || !withinSpan(budget.limits, start, next))
							return new Resolution(DoorOutcome.TOO_LARGE, null);
						members.add(next.asLong());
						queue.add(next);
					}
		}
		BlockPos anchor = start;
		for(int n = 0; n < budget.limits.maxSpan() && members.contains(anchor.above().asLong()); ++n)
			anchor = anchor.above();
		return new Resolution(DoorOutcome.RESOLVED, new Assembly(block, facing, anchor, members.stream().mapToLong(Long::longValue).toArray()));
	}

	private static boolean withinSpan(DoorLimits limits, BlockPos a, BlockPos b)
	{
		return limits.withinSpan(a.getX(), b.getX()) && limits.withinSpan(a.getY(), b.getY()) && limits.withinSpan(a.getZ(), b.getZ());
	}

	// ---- Closure ----------------------------------------------------------------------------------------------------

	/**
	 * The open panels a Locks-owned close has to start the native recursion from, in a deterministic order, chosen so
	 * that each start is still open after the starts before it have propagated. Empty when everything is closed.
	 * Null when a member cannot be read or no longer matches (a damaged door is not closed by this).
	 */
	@Nullable
	public static List<BlockPos> planClose(CellView<GarageCell> view, Object block, Direction facing, long[] members, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		List<BlockPos> seeds = new ArrayList<>();
		for(long packed : members)
		{
			BlockPos pos = BlockPos.of(packed);
			GarageCell cell = sim.cell(pos);
			if(cell == null || !cell.isBlock(block) || cell.facing() != facing)
				return null;
			if(!cell.open())
				continue;
			seeds.add(pos);
			garageDoor(sim, block, pos, false, facing);
			if(!sim.ok())
				return null;
		}
		return seeds;
	}

	public static boolean verifyClosed(CellView<GarageCell> view, Object block, Direction facing, long[] members)
	{
		for(long packed : members)
		{
			GarageCell cell = view.cell(BlockPos.of(packed));
			if(cell == null || !cell.isBlock(block) || cell.facing() != facing || cell.open())
				return false;
		}
		return true;
	}

	/** The members that still stand: same block, same facing. Null when one cannot be read. */
	@Nullable
	public static long[] surviving(CellView<GarageCell> view, Object block, Direction facing, long[] members)
	{
		List<Long> out = new ArrayList<>();
		for(long packed : members)
		{
			GarageCell cell = view.cell(BlockPos.of(packed));
			if(cell == null)
				return null;
			if(cell.isBlock(block) && cell.facing() == facing)
				out.add(packed);
		}
		return out.stream().mapToLong(Long::longValue).toArray();
	}
}
