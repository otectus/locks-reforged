package melonslise.locks.common.compat.door;

import java.util.function.Function;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.plan.CellView;
import melonslise.locks.common.compat.door.plan.GarageCell;
import melonslise.locks.common.compat.door.plan.LeafCell;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Read-only planner views over a live level. Nothing here loads a chunk: a position in an unloaded chunk reads as null
 * (unknown), and a position outside the build height reads exactly as the game reports it there (void air), which is
 * what the native door code would see.
 */
public final class DoorViews
{
	private DoorViews() {}

	/** A view mapping block states through {@code mapper}. */
	public static <C> CellView<C> of(Level level, Function<BlockState, C> mapper)
	{
		return new CellView<>()
		{
			@Override
			@Nullable
			public C cell(BlockPos pos)
			{
				if(level.isOutsideBuildHeight(pos))
					return mapper.apply(level.getBlockState(pos));
				if(!level.hasChunkAt(pos))
					return null;
				return mapper.apply(level.getBlockState(pos));
			}

			@Override
			public int minY()
			{
				return level.getMinBuildHeight();
			}

			@Override
			public int maxY()
			{
				return level.getMaxBuildHeight() - 1;
			}
		};
	}

	/** Whether a position can be read without loading anything. */
	public static boolean readable(Level level, BlockPos pos)
	{
		return level.isOutsideBuildHeight(pos) || level.hasChunkAt(pos);
	}

	// ---- Garage cells -----------------------------------------------------------------------------------------------

	public static CellView<GarageCell> garage(Level level)
	{
		return of(level, DoorViews::garageCell);
	}

	public static GarageCell garageCell(BlockState state)
	{
		if(state.isAir())
			return GarageCell.AIR;
		if(!DoorFamilies.MCWDOORS_GARAGE.equals(DoorAdapterRegistry.familyOf(state.getBlock())))
			return GarageCell.OTHER;
		String part = valueName(state, "part");
		GarageCell.Part p = "top".equals(part) ? GarageCell.Part.TOP : "bottom".equals(part) ? GarageCell.Part.BOTTOM : GarageCell.Part.MIDDLE;
		Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
		return GarageCell.garage(state.getBlock(), p, facing, bool(state, BlockStateProperties.OPEN), bool(state, BlockStateProperties.POWERED));
	}

	// ---- Leaf cells -------------------------------------------------------------------------------------------------

	/** A view of hinged leaves of one family; blocks of other families read as no door. */
	public static CellView<LeafCell> leaf(Level level, String family)
	{
		return of(level, state -> leafCell(state, family));
	}

	public static LeafCell leafCell(BlockState state, String family)
	{
		if(!family.equals(DoorAdapterRegistry.familyOf(state.getBlock())))
			return LeafCell.NONE;
		int part;
		switch(family)
		{
			case DoorFamilies.DRAMATIC_TALL, DoorFamilies.DRAMATIC_TALL_SLIDING ->
			{
				String third = valueName(state, "third");
				part = "upper".equals(third) ? 2 : "middle".equals(third) ? 1 : "lower".equals(third) ? 0 : -1;
			}
			case DoorFamilies.DRAMATIC_SHORT -> part = 0;
			default ->
			{
				if(!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
					return LeafCell.NONE;
				part = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER ? 0 : 1;
			}
		}
		if(!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
			return LeafCell.NONE;
		boolean right = state.hasProperty(BlockStateProperties.DOOR_HINGE) && state.getValue(BlockStateProperties.DOOR_HINGE) == DoorHingeSide.RIGHT;
		return LeafCell.of(state.getBlock(), part, state.getValue(BlockStateProperties.HORIZONTAL_FACING), right, bool(state, BlockStateProperties.OPEN), bool(state, BlockStateProperties.POWERED));
	}

	// ---- Property helpers -------------------------------------------------------------------------------------------

	public static boolean bool(BlockState state, Property<Boolean> property)
	{
		return state.hasProperty(property) && state.getValue(property);
	}

	/** The serialized name of a property value looked up by property name, or null when the state has no such property. */
	@Nullable
	public static String valueName(BlockState state, String propertyName)
	{
		Property<?> property = state.getBlock().getStateDefinition().getProperty(propertyName);
		return property == null ? null : name(state, property);
	}

	private static <T extends Comparable<T>> String name(BlockState state, Property<T> property)
	{
		return property.getName(state.getValue(property));
	}

	/** An integer property value looked up by name, or {@code fallback} when absent. */
	public static int intValue(BlockState state, String propertyName, int fallback)
	{
		Property<?> property = state.getBlock().getStateDefinition().getProperty(propertyName);
		if(property == null || !(state.getValue(property) instanceof Integer value))
			return fallback;
		return value;
	}
}
