package melonslise.locks.common.compat.door.plan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import melonslise.locks.common.compat.door.plan.GarageCell.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * A hand-built world for the garage planners: air everywhere by default, a floor of solid blocks at y = 0, and
 * whatever garage cells a test places. Positions can be marked unloaded, and the floor can be removed to model the
 * void. Block identities are plain strings, compared the way the native code compares blocks.
 */
final class GarageWorld implements CellView<GarageCell>
{
	static final String WHITE = "garage_white_door", GRAY = "garage_gray_door";

	private final Map<Long, GarageCell> cells = new HashMap<>();
	private final Set<Long> unloaded = new HashSet<>();
	private boolean floor = true;
	private int minY = -64, maxY = 319;

	@Override
	public GarageCell cell(BlockPos pos)
	{
		if(this.unloaded.contains(pos.asLong()))
			return null;
		GarageCell cell = this.cells.get(pos.asLong());
		if(cell != null)
			return cell;
		// Outside the world every block reads as void air, as in game.
		if(pos.getY() < this.minY || pos.getY() > this.maxY)
			return GarageCell.AIR;
		return this.floor && pos.getY() <= 0 ? GarageCell.OTHER : GarageCell.AIR;
	}

	@Override
	public int minY()
	{
		return this.minY;
	}

	@Override
	public int maxY()
	{
		return this.maxY;
	}

	GarageWorld noFloor()
	{
		this.floor = false;
		return this;
	}

	GarageWorld heights(int minY, int maxY)
	{
		this.minY = minY;
		this.maxY = maxY;
		return this;
	}

	GarageWorld set(BlockPos pos, GarageCell cell)
	{
		this.cells.put(pos.asLong(), cell);
		return this;
	}

	GarageWorld solid(BlockPos pos)
	{
		return this.set(pos, GarageCell.OTHER);
	}

	GarageWorld unload(BlockPos pos)
	{
		this.unloaded.add(pos.asLong());
		return this;
	}

	/** A retracting (1.1.5) column: a top at {@code topY}, closed with panels down to y = 1 or open with none. */
	GarageWorld column(String block, int x, int topY, int z, Direction facing, boolean closed)
	{
		this.set(new BlockPos(x, topY, z), GarageCell.garage(block, Part.TOP, facing, !closed, false));
		if(closed)
			for(int y = topY - 1; y >= 1; --y)
				this.set(new BlockPos(x, y, z), GarageCell.garage(block, Part.MIDDLE, facing, false, false));
		return this;
	}

	/** A row of retracting columns along x, from x0 for {@code width} blocks, all at one height. */
	GarageWorld door(String block, int x0, int width, int topY, int z, Direction facing, boolean closed)
	{
		for(int x = x0; x < x0 + width; ++x)
			this.column(block, x, topY, z, facing, closed);
		return this;
	}

	/** Applies a simulation's planned writes, as the game would have. */
	GarageWorld apply(Simulation<GarageCell> sim)
	{
		for(Map.Entry<Long, GarageCell> e : sim.writes().entrySet())
			this.cells.put(e.getKey(), e.getValue());
		return this;
	}

	GarageCell at(int x, int y, int z)
	{
		return this.cell(new BlockPos(x, y, z));
	}
}
