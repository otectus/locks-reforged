package melonslise.locks.common.compat.door.plan;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.plan.GarageCell.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Planning for the retracting garage doors and portcullises of Macaw's Doors 1.1.5, matching the released NeoForge
 * 1.21.1 jar (whose garage code is unchanged from the Forge 1.20.1 release) rather than the older public source:
 * <ul>
 * <li>a door is a set of columns; each column keeps one persistent top block ({@code part=top}) and, while closed,
 * generated {@code part=middle} panels below it. Opening replaces those panels with air;</li>
 * <li>{@code toggleDoor} climbs a same-block column (block identity, not {@code part} or facing) to its top, writes the
 * top's {@code open}, fills air below it with panels when closing or removes contiguous same-block panels when
 * opening, then recurses into the four horizontal neighbours of the <em>top</em> whose block is the same and whose
 * {@code open} differs from the request. Facing is not compared;</li>
 * <li>{@code useItemOn} toggles from the clicked block's own {@code open}; {@code neighborChanged} toggles towards the power
 * of the block and the block below it, then writes its <em>original</em> incoming state with the new power, which can
 * put a panel or a stale {@code open} back after the toggle.</li>
 * </ul>
 *
 * <p>The native downward fill has no build-height or work bound (outside the world every block reads as void air), so
 * every plan here is bounded and reports {@link Simulation.Status#UNBOUNDED} instead of letting such a fill run.
 * Identity (which columns one lock owns) uses the complete potential control graph; effects (what one request really
 * changes) replay the native algorithm, including its asymmetric stepped propagation.
 */
public final class RetractingGaragePlanner
{
	public static final String PROVIDER = "locks:mcwdoors_retracting";
	public static final int SCHEMA = 1;

	private static final Direction[] HORIZONTAL = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST };

	private RetractingGaragePlanner() {}

	// ---- Effects: native replays ------------------------------------------------------------------------------------

	/** {@code GarageDoor#useItemOn}: toggles towards the opposite of the clicked block's own open flag. */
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
		toggle(sim, clicked.block(), pos, open, clicked.facing());
		if(open && !sim.writes().isEmpty())
			sim.markOpening();
		return sim;
	}

	/**
	 * {@code GarageDoor#neighborChanged} with the power the native code would compute. When the power differs from the
	 * block's flag it toggles towards the power, then writes the original incoming state with the new power.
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
		toggle(sim, incoming.block(), pos, powered, incoming.facing());
		if(sim.ok())
			sim.write(pos, incoming.withPowered(powered));
		if(powered && !sim.writes().isEmpty())
			sim.markOpening();
		return sim;
	}

	/** A direct {@code toggleDoor(level, pos, open, facing)} call, as made by the native callers or an external one. */
	public static Simulation<GarageCell> simulateToggle(CellView<GarageCell> view, Object block, BlockPos pos, boolean open, Direction facing, DoorLimits.Budget budget)
	{
		Simulation<GarageCell> sim = new Simulation<>(view, budget);
		toggle(sim, block, pos, open, facing);
		if(open && !sim.writes().isEmpty())
			sim.markOpening();
		return sim;
	}

	private record Frame(BlockPos top, int[] next) {}

	/**
	 * The native recursion as an explicit depth-first stack, preserving its order exactly: a column's own writes happen
	 * on entry, then its four neighbours are checked one at a time, each against the world as left by the previous
	 * neighbour's complete recursion.
	 */
	private static void toggle(Simulation<GarageCell> sim, Object block, BlockPos start, boolean open, Direction facing)
	{
		Deque<Frame> stack = new ArrayDeque<>();
		Frame first = enter(sim, block, start, open, facing);
		if(first != null)
			stack.push(first);
		while(!stack.isEmpty() && sim.ok())
		{
			Frame frame = stack.peek();
			if(frame.next[0] >= HORIZONTAL.length)
			{
				stack.pop();
				continue;
			}
			BlockPos adjacent = frame.top.relative(HORIZONTAL[frame.next[0]++]);
			if(!sim.budget.step())
			{
				sim.fail(Simulation.Status.TOO_LARGE);
				return;
			}
			GarageCell adj = sim.cell(adjacent);
			if(adj == null)
			{
				sim.fail(Simulation.Status.INCOMPLETE);
				return;
			}
			if(!adj.isBlock(block) || adj.open() == open)
				continue;
			Frame child = enter(sim, block, adjacent, open, adj.facing());
			if(child != null)
				stack.push(child);
		}
	}

	@Nullable
	private static Frame enter(Simulation<GarageCell> sim, Object block, BlockPos clicked, boolean open, Direction facing)
	{
		BlockPos top = climb(sim, block, clicked);
		if(top == null)
			return null;
		GarageCell topCell = sim.cell(top);
		if(topCell == null)
		{
			sim.fail(Simulation.Status.INCOMPLETE);
			return null;
		}
		if(!topCell.isBlock(block))
			return null;
		if(!sim.write(top, topCell.withOpen(open)))
			return null;
		BlockPos current = top.below();
		int depth = 0;
		if(!open)
		{
			while(true)
			{
				if(current.getY() < sim.minY())
				{
					// Below the world every block reads as void air, so the native loop would never end.
					sim.fail(Simulation.Status.UNBOUNDED);
					return null;
				}
				GarageCell below = sim.cell(current);
				if(below == null)
				{
					sim.fail(Simulation.Status.INCOMPLETE);
					return null;
				}
				if(!below.isAir())
					break;
				if(++depth > sim.budget.limits.maxSpan() || !sim.write(current, GarageCell.garage(block, Part.MIDDLE, facing, false, false)))
					return failTooLarge(sim);
				current = current.below();
			}
		}
		else
		{
			while(true)
			{
				GarageCell below = sim.cell(current);
				if(below == null)
				{
					sim.fail(Simulation.Status.INCOMPLETE);
					return null;
				}
				if(!below.isBlock(block))
					break;
				if(++depth > sim.budget.limits.maxSpan() || !sim.write(current, GarageCell.AIR))
					return failTooLarge(sim);
				current = current.below();
			}
		}
		return new Frame(top, new int[] { 0 });
	}

	@Nullable
	private static Frame failTooLarge(Simulation<GarageCell> sim)
	{
		sim.fail(Simulation.Status.TOO_LARGE);
		return null;
	}

	/** The native climb: up through blocks of the same identity. Null (and a recorded failure) if it cannot finish. */
	@Nullable
	private static BlockPos climb(Simulation<GarageCell> sim, Object block, BlockPos from)
	{
		BlockPos top = from;
		for(int steps = 0; ; ++steps)
		{
			if(steps > sim.budget.limits.maxSpan())
			{
				sim.fail(Simulation.Status.TOO_LARGE);
				return null;
			}
			GarageCell above = sim.cell(top.above());
			if(above == null)
			{
				sim.fail(Simulation.Status.INCOMPLETE);
				return null;
			}
			if(!above.isBlock(block))
				return top;
			top = top.above();
		}
	}

	// ---- Identity ---------------------------------------------------------------------------------------------------

	/**
	 * One column: its persistent top, the panels present below it now, and how far a native close would reach.
	 *
	 * @param panels        present same-block panels directly below the top, top-down
	 * @param potentialLow  the lowest y a close from the current state would fill down to (or the current bottom)
	 * @param bottomless    whether a native close here would run out of the world
	 */
	public record Column(BlockPos top, Direction facing, List<BlockPos> panels, int potentialLow, boolean bottomless, boolean tooDeep) {}

	/**
	 * The mechanically connected door: every column linked to the start through the potential control graph. Two
	 * horizontally adjacent columns are linked when either one's top lies inside the other's potential vertical span
	 * (from its top down to where a native close would stop), which is exactly when native propagation can cross
	 * between them in at least one direction and one state.
	 */
	public record Assembly(Object block, BlockPos anchor, Map<Long, Column> columns)
	{
		public long[] controls()
		{
			return this.columns.keySet().stream().mapToLong(Long::longValue).toArray();
		}

		public long[] members()
		{
			List<Long> out = new ArrayList<>();
			for(Column column : this.columns.values())
			{
				out.add(column.top().asLong());
				for(BlockPos panel : column.panels())
					out.add(panel.asLong());
			}
			return out.stream().mapToLong(Long::longValue).toArray();
		}

		public int memberCount()
		{
			int n = 0;
			for(Column column : this.columns.values())
				n += 1 + column.panels().size();
			return n;
		}
	}

	public record Resolution(DoorOutcome outcome, @Nullable Assembly assembly)
	{
		static Resolution fail(DoorOutcome outcome)
		{
			return new Resolution(outcome, null);
		}
	}

	public static Resolution resolve(CellView<GarageCell> view, BlockPos start, DoorLimits.Budget budget)
	{
		GarageCell startCell = view.cell(start);
		if(startCell == null)
			return Resolution.fail(DoorOutcome.INCOMPLETE);
		if(startCell.kind() != GarageCell.Kind.GARAGE)
			return Resolution.fail(DoorOutcome.NOT_APPLICABLE);
		Object block = startCell.block();
		Simulation<GarageCell> reader = new Simulation<>(view, budget);
		BlockPos startTop = climb(reader, block, start);
		if(startTop == null)
			return Resolution.fail(toOutcome(reader.status()));
		GarageCell topCell = view.cell(startTop);
		if(topCell == null)
			return Resolution.fail(DoorOutcome.INCOMPLETE);
		if(topCell.part() != Part.TOP)
			// A stray panel with air above it: native code treats it as its own column, but it has no persistent
			// control, so there is nothing durable for a lock to belong to.
			return Resolution.fail(DoorOutcome.UNSUPPORTED_SHAPE);

		// Ordered by packed position so the anchor of an equal assembly never depends on where the click started.
		TreeMap<Long, Column> columns = new TreeMap<>();
		Deque<BlockPos> queue = new ArrayDeque<>();
		Column first = column(view, block, startTop, budget);
		if(first == null)
			return Resolution.fail(budget.exhausted() ? DoorOutcome.TOO_LARGE : DoorOutcome.INCOMPLETE);
		columns.put(startTop.asLong(), first);
		queue.add(startTop);
		int memberCount = 1 + first.panels().size();
		while(!queue.isEmpty())
		{
			Column col = columns.get(queue.poll().asLong());
			for(Direction dir : HORIZONTAL)
			{
				List<BlockPos> candidates = new ArrayList<>(2);
				DoorOutcome scan = neighbourCandidates(view, block, col, dir, budget, candidates);
				if(scan != null)
					return Resolution.fail(scan);
				for(BlockPos candidateTop : candidates)
				{
					if(columns.containsKey(candidateTop.asLong()))
						continue;
					Column other = column(view, block, candidateTop, budget);
					if(other == null)
						return Resolution.fail(budget.exhausted() ? DoorOutcome.TOO_LARGE : DoorOutcome.INCOMPLETE);
					if(!linked(col, other))
						continue;
					memberCount += 1 + other.panels().size();
					if(memberCount > budget.limits.maxMembers() || !withinSpan(budget.limits, first.top(), other.top()))
						return Resolution.fail(DoorOutcome.TOO_LARGE);
					columns.put(candidateTop.asLong(), other);
					queue.add(candidateTop);
				}
			}
		}
		if(memberCount > budget.limits.maxMembers())
			return Resolution.fail(DoorOutcome.TOO_LARGE);
		return new Resolution(DoorOutcome.RESOLVED, new Assembly(block, startTop, new LinkedHashMap<>(columns)));
	}

	private static boolean withinSpan(DoorLimits limits, BlockPos a, BlockPos b)
	{
		return limits.withinSpan(a.getX(), b.getX()) && limits.withinSpan(a.getY(), b.getY()) && limits.withinSpan(a.getZ(), b.getZ());
	}

	private static boolean linked(Column a, Column b)
	{
		int aTop = a.top().getY(), bTop = b.top().getY();
		return (bTop <= aTop && bTop >= a.potentialLow()) || (aTop <= bTop && aTop >= b.potentialLow());
	}

	/**
	 * Tops of same-block columns beside {@code col} in one direction that could be linked to it: any same-block cell
	 * inside this column's potential span, and the first same-block cell above this column's top through air (an open
	 * taller neighbour shows only its top). Returns a failure outcome, or null.
	 */
	@Nullable
	private static DoorOutcome neighbourCandidates(CellView<GarageCell> view, Object block, Column col, Direction dir, DoorLimits.Budget budget, List<BlockPos> out)
	{
		BlockPos side = col.top().relative(dir);
		Simulation<GarageCell> reader = new Simulation<>(view, budget);
		for(int y = col.top().getY(); y >= col.potentialLow(); --y)
		{
			if(!budget.step())
				return DoorOutcome.TOO_LARGE;
			BlockPos at = new BlockPos(side.getX(), y, side.getZ());
			GarageCell cell = view.cell(at);
			if(cell == null)
				return DoorOutcome.INCOMPLETE;
			if(cell.isBlock(block))
			{
				BlockPos top = climb(reader, block, at);
				if(top == null)
					return toOutcome(reader.status());
				GarageCell topCell = view.cell(top);
				if(topCell != null && topCell.part() == Part.TOP && !out.contains(top))
					out.add(top);
				// Skip the rest of this column: everything below it up to here belongs to the same column.
				y = Math.min(y, lowestContiguous(view, block, at, budget));
			}
		}
		for(int step = 1; step <= budget.limits.maxSpan(); ++step)
		{
			if(!budget.step())
				return DoorOutcome.TOO_LARGE;
			BlockPos at = side.above(step);
			if(!view.insideHeight(at.getY()))
				break;
			GarageCell cell = view.cell(at);
			if(cell == null)
				return DoorOutcome.INCOMPLETE;
			if(cell.isAir())
				continue;
			if(cell.isBlock(block))
			{
				BlockPos top = climb(reader, block, at);
				if(top == null)
					return toOutcome(reader.status());
				GarageCell topCell = view.cell(top);
				if(topCell != null && topCell.part() == Part.TOP && !out.contains(top))
					out.add(top);
			}
			break;
		}
		return null;
	}

	private static int lowestContiguous(CellView<GarageCell> view, Object block, BlockPos from, DoorLimits.Budget budget)
	{
		BlockPos current = from;
		for(int n = 0; n <= budget.limits.maxSpan(); ++n)
		{
			GarageCell below = view.cell(current.below());
			if(below == null || !below.isBlock(block))
				break;
			current = current.below();
		}
		return current.getY();
	}

	/** Reads one column from its top. Null when part of it is unreadable or exceeds the limits. */
	@Nullable
	public static Column column(CellView<GarageCell> view, Object block, BlockPos top, DoorLimits.Budget budget)
	{
		GarageCell topCell = view.cell(top);
		if(topCell == null || !topCell.isBlock(block))
			return null;
		List<BlockPos> panels = new ArrayList<>();
		BlockPos current = top.below();
		int depth = 0;
		while(true)
		{
			GarageCell cell = view.cell(current);
			if(cell == null)
				return null;
			if(!cell.isBlock(block))
				break;
			if(++depth > budget.limits.maxSpan() || !budget.step())
				return null;
			panels.add(current);
			current = current.below();
		}
		// Where a native close from the current state would stop: it only fills when the block right below the top is
		// air, and then down to the first non-air block.
		int potentialLow = current.getY() + 1;
		boolean bottomless = false, tooDeep = false;
		if(panels.isEmpty())
		{
			while(true)
			{
				if(current.getY() < view.minY())
				{
					bottomless = true;
					break;
				}
				if(++depth > budget.limits.maxSpan())
				{
					tooDeep = true;
					break;
				}
				GarageCell cell = view.cell(current);
				if(cell == null)
					return null;
				if(!cell.isAir())
					break;
				potentialLow = current.getY();
				current = current.below();
			}
		}
		return new Column(top, topCell.facing(), List.copyOf(panels), potentialLow, bottomless, tooDeep);
	}

	// ---- Closure ----------------------------------------------------------------------------------------------------

	/** What closing every control needs: the tops a native close must run from, and how many panels it adds. */
	public record ClosePlan(Readiness result, List<BlockPos> topsToClose, int panelsToAdd) {}

	/** Whether a Locks-owned close can run, kept Minecraft-free; the adapter turns it into a LockStateResult. */
	public enum Readiness
	{
		READY,
		ALREADY_CLOSED,
		INCOMPLETE,
		OBSTRUCTED,
		TOO_LARGE
	}

	/**
	 * Plans closing every column of a bound door. A column needs a native close when its top reads open or the block
	 * right below its top is air; the planned fill must end on a non-air block inside the world and inside the span
	 * limit, otherwise the whole close is refused before anything is written.
	 */
	public static ClosePlan planClose(CellView<GarageCell> view, Object block, long[] controls, DoorLimits.Budget budget)
	{
		List<BlockPos> tops = new ArrayList<>();
		int panels = 0;
		for(long packed : controls)
		{
			BlockPos top = BlockPos.of(packed);
			GarageCell topCell = view.cell(top);
			if(topCell == null)
				return new ClosePlan(Readiness.INCOMPLETE, List.of(), 0);
			if(!topCell.isBlock(block) || topCell.part() != Part.TOP)
				// A durable control is missing or replaced: the door is damaged, not something a close can repair.
				return new ClosePlan(Readiness.INCOMPLETE, List.of(), 0);
			GarageCell below = view.cell(top.below());
			if(below == null)
				return new ClosePlan(Readiness.INCOMPLETE, List.of(), 0);
			int fill = 0;
			if(below.isAir())
			{
				BlockPos current = top.below();
				while(true)
				{
					if(current.getY() < view.minY())
						return new ClosePlan(Readiness.OBSTRUCTED, List.of(), 0);
					GarageCell cell = view.cell(current);
					if(cell == null)
						return new ClosePlan(Readiness.INCOMPLETE, List.of(), 0);
					if(!cell.isAir())
						break;
					if(++fill > budget.limits.maxSpan())
						return new ClosePlan(Readiness.OBSTRUCTED, List.of(), 0);
					if(!budget.write())
						return new ClosePlan(Readiness.TOO_LARGE, List.of(), 0);
					current = current.below();
				}
			}
			if(topCell.open() || fill > 0)
			{
				tops.add(top);
				panels += fill;
			}
		}
		return new ClosePlan(tops.isEmpty() ? Readiness.ALREADY_CLOSED : Readiness.READY, List.copyOf(tops), panels);
	}

	/**
	 * Whether every control is present and natively closed: its open flag is false and the block right below it is
	 * not air. A top that merely reads closed is not enough; a redstone toggle can leave one reading closed over an
	 * empty opening.
	 */
	public static boolean verifyClosed(CellView<GarageCell> view, Object block, long[] controls)
	{
		for(long packed : controls)
		{
			BlockPos top = BlockPos.of(packed);
			GarageCell topCell = view.cell(top);
			GarageCell below = view.cell(top.below());
			if(topCell == null || below == null || !topCell.isBlock(block) || topCell.part() != Part.TOP || topCell.open() || below.isAir())
				return false;
		}
		return true;
	}

	/**
	 * The members present now for the given controls: each surviving top and the same-block panels directly below it.
	 * Returns null when a control column cannot be read.
	 */
	@Nullable
	public static long[] currentMembers(CellView<GarageCell> view, Object block, long[] controls, DoorLimits limits)
	{
		List<Long> out = new ArrayList<>();
		for(long packed : controls)
		{
			BlockPos top = BlockPos.of(packed);
			GarageCell topCell = view.cell(top);
			if(topCell == null)
				return null;
			if(!topCell.isBlock(block) || topCell.part() != Part.TOP)
				continue;
			out.add(packed);
			BlockPos current = top.below();
			for(int depth = 0; depth < limits.maxSpan(); ++depth)
			{
				GarageCell cell = view.cell(current);
				if(cell == null)
					return null;
				if(!cell.isBlock(block))
					break;
				out.add(current.asLong());
				current = current.below();
			}
		}
		return out.stream().mapToLong(Long::longValue).toArray();
	}

	/** Which controls still stand: present, the same block, still a top. Null when one cannot be read. */
	@Nullable
	public static long[] survivingControls(CellView<GarageCell> view, Object block, long[] controls)
	{
		List<Long> out = new ArrayList<>();
		for(long packed : controls)
		{
			GarageCell cell = view.cell(BlockPos.of(packed));
			if(cell == null)
				return null;
			if(cell.isBlock(block) && cell.part() == Part.TOP)
				out.add(packed);
		}
		return out.stream().mapToLong(Long::longValue).toArray();
	}

	public static DoorOutcome toOutcome(Simulation.Status status)
	{
		return switch(status)
		{
			case OK -> DoorOutcome.RESOLVED;
			case INCOMPLETE -> DoorOutcome.INCOMPLETE;
			case TOO_LARGE, UNBOUNDED -> DoorOutcome.TOO_LARGE;
		};
	}
}
