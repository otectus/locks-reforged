package melonslise.locks.common.compat.door.adapter;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorFamilies;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.DoorPlan;
import melonslise.locks.common.compat.door.DoorRequest;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.compat.door.DoorViews;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.util.Transform;
import melonslise.locks.mixin.compat.door.manyideas.MultiBlockInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;

/**
 * ManyIdeas Doors' big multi-block doors ({@code BigDoor} in ManyIdeas Core). A door is described natively by an
 * origin ({@code getZeroPos}), its dimensions and an occupancy mask, and its blocks are written all at once by
 * {@code useItemOn} and {@code neighborChanged}, together with a paired neighbouring big door when double-door opening is
 * active. One lock binds the door (and its active pair) by those native coordinates, so shapes that are not filled
 * boxes are covered exactly. Redstone-key mode changes are refused while the door is locked.
 */
public final class ManyIdeasBigDoorAdapter implements DoorAdapter, DoorAdapterRegistry.BindingProvider
{
	public static final ManyIdeasBigDoorAdapter INSTANCE = new ManyIdeasBigDoorAdapter();
	public static final String PROVIDER = "locks:manyideas_bigdoor";
	public static final int SCHEMA = 1;
	private static final String BIG_DOOR = "de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.BigDoor";
	private static final Set<String> HOOKS = Set.of("melonslise.locks.mixin.compat.door.manyideas.MultiBlockInvoker", "melonslise.locks.mixin.compat.door.manyideas.BigDoorMixin");
	private static final ResourceLocation REDSTONE_KEY = ResourceLocation.fromNamespaceAndPath("manyideas_core", "redstone_key");

	private ManyIdeasBigDoorAdapter() {}

	@Override
	public String id()
	{
		return "manyideas_big";
	}

	@Override
	public String modId()
	{
		return "manyideas_core";
	}

	@Override
	public boolean usesBinding()
	{
		return true;
	}

	@Override
	public boolean ownsProvider(String provider)
	{
		return PROVIDER.equals(provider);
	}

	@Override
	public DoorCompat.Support support()
	{
		for(String hook : HOOKS)
		{
			DoorCompat.Hook state = DoorCompat.hook(hook);
			if(state == null || state.state() != DoorCompat.HookState.APPLIED)
				return DoorCompat.Support.unsupported(state == null ? "protection hook " + hook + " was never offered" : state.reason());
		}
		return DoorCompat.Support.OK;
	}

	// ---- Native geometry ----------------------------------------------------------------------------------------------

	/** One big door as its own code sees it. */
	private record Shape(BlockPos zero, Direction facing, boolean leftHinge, int zSize, long[] members) {}

	private static final class Unreadable extends Exception
	{
		final DoorOutcome outcome;

		Unreadable(DoorOutcome outcome)
		{
			super(null, null, false, false);
			this.outcome = outcome;
		}
	}

	/**
	 * Walks the door containing {@code pos} the way {@code runForBlocks} does: x along the facing, y up, z along the
	 * facing turned clockwise, keeping masked positions that hold this door's block. Every member must also carry its
	 * own offsets in its size properties, or the structure is not one intact door.
	 */
	private static Shape shape(Level level, BlockPos pos, BlockState state) throws Unreadable
	{
		if(!(state.getBlock() instanceof MultiBlockInvoker inv))
			throw new Unreadable(DoorOutcome.UNSUPPORTED_VERSION);
		Block block = state.getBlock();
		Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
		boolean left = !state.hasProperty(BlockStateProperties.DOOR_HINGE) || state.getValue(BlockStateProperties.DOOR_HINGE) == DoorHingeSide.LEFT;
		BlockPos zero = inv.locks$getZeroPos(state, pos);
		int xs = inv.locks$getXSize(), ys = inv.locks$getYSize(), zs = inv.locks$getZSize();
		DoorCompat.limits();
		if(xs < 1 || ys < 1 || zs < 1 || (long) xs * ys * zs > DoorCompat.limits().maxMembers())
			throw new Unreadable(DoorOutcome.TOO_LARGE);
		boolean[][][] mask = inv.locks$hasBlockStatesAtPos();
		Direction zDir = facing.getClockWise();
		List<Long> members = new ArrayList<>();
		for(int x = 0; x < xs; ++x)
			for(int y = 0; y < ys; ++y)
				for(int z = 0; z < zs; ++z)
				{
					if(mask == null || x >= mask.length || y >= mask[x].length || z >= mask[x][y].length || !mask[x][y][z])
						continue;
					BlockPos at = zero.relative(facing, x).above(y).relative(zDir, z);
					if(!DoorViews.readable(level, at))
						throw new Unreadable(DoorOutcome.INCOMPLETE);
					BlockState s = level.getBlockState(at);
					if(!s.is(block) || DoorViews.intValue(s, "x", 0) != x || DoorViews.intValue(s, "y", 0) != y || DoorViews.intValue(s, "z", 0) != z)
						throw new Unreadable(DoorOutcome.INCOMPLETE);
					members.add(at.asLong());
				}
		if(members.isEmpty())
			throw new Unreadable(DoorOutcome.INCOMPLETE);
		return new Shape(zero, facing, left, zs, members.stream().mapToLong(Long::longValue).toArray());
	}

	/** The paired neighbouring big door the native code operates together with this one, or null. */
	@Nullable
	private static Shape neighbour(Level level, Shape shape, BlockState state)
	{
		if(!doubleDoorActive(state.getBlock()))
			return null;
		BlockPos neighborPos = shape.zero().relative(shape.leftHinge() ? shape.facing().getClockWise() : shape.facing().getCounterClockWise(), shape.zSize());
		if(!DoorViews.readable(level, neighborPos))
			return null;
		BlockState other = level.getBlockState(neighborPos);
		if(!DoorFamilies.MANYIDEAS_BIG.equals(DoorAdapterRegistry.familyOf(other.getBlock())) || !(other.getBlock() instanceof MultiBlockInvoker inv))
			return null;
		if(!inv.locks$getZeroPos(other, neighborPos).equals(neighborPos) || other.getValue(BlockStateProperties.HORIZONTAL_FACING) != shape.facing()
			|| other.getValue(BlockStateProperties.DOOR_HINGE) == state.getValue(BlockStateProperties.DOOR_HINGE))
			return null;
		try
		{
			return shape(level, neighborPos, other);
		}
		catch(Unreadable e)
		{
			return null;
		}
	}

	private static boolean doubleDoorActive(Block block)
	{
		for(Class<?> c = block.getClass(); c != null; c = c.getSuperclass())
			if(BIG_DOOR.equals(c.getName()))
				try
				{
					Field field = c.getDeclaredField("doubleDoorActive");
					field.setAccessible(true);
					return field.getBoolean(block);
				}
				catch(ReflectiveOperationException | RuntimeException e)
				{
					// Unknown layout: assume the pair operates together, which only ever widens what is checked.
					return true;
				}
		return false;
	}

	// ---- Resolution ---------------------------------------------------------------------------------------------------

	@Override
	public DoorTarget resolve(Level level, BlockPos pos)
	{
		BlockState state = level.getBlockState(pos);
		Shape shape;
		try
		{
			shape = shape(level, pos, state);
		}
		catch(Unreadable e)
		{
			return DoorTarget.fail(this, e.outcome);
		}
		Shape pair = neighbour(level, shape, state);
		long[] members = pair == null ? shape.members() : concat(shape.members(), pair.members());
		if(members.length > DoorCompat.limits().maxMembers())
			return DoorTarget.fail(this, DoorOutcome.TOO_LARGE);
		DoorBinding binding = DoorBinding.of(PROVIDER, SCHEMA, shape.zero(), members, members, 1, null);
		return DoorTarget.bound(this, binding, Transform.fromDirection(shape.facing(), Direction.NORTH));
	}

	private static long[] concat(long[] a, long[] b)
	{
		long[] out = new long[a.length + b.length];
		System.arraycopy(a, 0, out, 0, a.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return out;
	}

	// ---- Effects ------------------------------------------------------------------------------------------------------

	@Override
	@Nullable
	public DoorPlan plan(Level level, BlockPos pos, BlockState state, DoorRequest request)
	{
		boolean open = DoorViews.bool(state, BlockStateProperties.OPEN);
		boolean opens;
		switch(request.kind())
		{
			case USE ->
			{
				if(!request.held().isEmpty() && REDSTONE_KEY.equals(BuiltInRegistries.ITEM.getKey(request.held().getItem())) || !openable(state, true))
					return null;
				opens = !open;
			}
			case NEIGHBOR_CHANGED ->
			{
				if(level.isClientSide || request.neighbor() == state.getBlock() || !openable(state, false))
					return null;
				opens = !open && !DoorViews.bool(state, BlockStateProperties.POWERED);
			}
			default ->
			{
				return null;
			}
		}
		if(!opens)
			return null;
		Shape shape;
		try
		{
			shape = shape(level, pos, state);
		}
		catch(Unreadable e)
		{
			return DoorPlan.failed(this, e.outcome, pos);
		}
		LongSet affected = new LongOpenHashSet(shape.members());
		Shape pair = neighbour(level, shape, state);
		if(pair != null)
			affected.addAll(new LongOpenHashSet(pair.members()));
		if(request.kind() == DoorRequest.Kind.NEIGHBOR_CHANGED && !powered(level, affected))
			return null;
		return new DoorPlan(this, DoorOutcome.RESOLVED, true, affected, new LongOpenHashSet(affected));
	}

	/** Whether any block of the door (and its pair) hears redstone, as the native power check asks. */
	private static boolean powered(Level level, LongSet positions)
	{
		for(long p : positions)
			if(level.hasNeighborSignal(BlockPos.of(p)))
				return true;
		return false;
	}

	/** The redstone-key mode ({@code opened_by}): hand, redstone, both or nothing. */
	private static boolean openable(BlockState state, boolean byHand)
	{
		String mode = DoorViews.valueName(state, "opened_by");
		if(mode == null)
			return true;
		return switch(mode)
		{
			case "nothing" -> false;
			case "hand" -> byHand;
			case "redstone" -> !byHand;
			default -> true;
		};
	}

	// ---- Closing ------------------------------------------------------------------------------------------------------

	@Override
	public LockStateResult closeAt(Level level, BlockPos pos, @Nullable Entity source)
	{
		DoorTarget target = this.resolve(level, pos);
		if(!target.resolved())
			return LockStateResult.fromOutcome(target.outcome());
		return this.closeBound(level, target.binding(), source);
	}

	@Override
	public LockStateResult closeBound(Level level, DoorBinding binding, @Nullable Entity source)
	{
		boolean changed = false;
		Block block = null;
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!level.hasChunkAt(p))
				return LockStateResult.INCOMPLETE;
			BlockState s = level.getBlockState(p);
			if(!DoorFamilies.MANYIDEAS_BIG.equals(DoorAdapterRegistry.familyOf(s.getBlock())))
				return LockStateResult.INCOMPLETE;
			block = s.getBlock();
			if(DoorViews.bool(s, BlockStateProperties.OPEN))
			{
				// The same write the native code makes for every block of the door, with the same flags.
				level.setBlock(p, s.setValue(BlockStateProperties.OPEN, false), Block.UPDATE_ALL);
				changed = true;
			}
		}
		if(!this.isClosedBound(level, binding))
			return LockStateResult.OBSTRUCTED;
		if(changed && block != null)
		{
			BlockSetType type = setType(block);
			level.playSound(null, binding.anchorPos(), type.doorClose(), SoundSource.BLOCKS, 1.0f, 1.0f);
		}
		return changed ? LockStateResult.SUCCESS : LockStateResult.ALREADY_CLOSED;
	}

	private static BlockSetType setType(Block block)
	{
		for(Class<?> c = block.getClass(); c != null; c = c.getSuperclass())
			if(BIG_DOOR.equals(c.getName()))
				try
				{
					Field field = c.getDeclaredField("type");
					field.setAccessible(true);
					if(field.get(block) instanceof BlockSetType type)
						return type;
				}
				catch(ReflectiveOperationException | RuntimeException ignored) {}
		return BlockSetType.OAK;
	}

	@Override
	public boolean isClosedAt(Level level, BlockPos pos)
	{
		DoorTarget target = this.resolve(level, pos);
		return target.resolved() && this.isClosedBound(level, target.binding());
	}

	@Override
	public boolean isClosedBound(Level level, DoorBinding binding)
	{
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!level.hasChunkAt(p) || DoorViews.bool(level.getBlockState(p), BlockStateProperties.OPEN))
				return false;
		}
		return true;
	}

	// ---- Geometry and redstone ----------------------------------------------------------------------------------------

	@Override
	@Nullable
	public DoorBinding reconcile(Level level, DoorBinding binding)
	{
		List<Long> survivors = new ArrayList<>();
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!level.hasChunkAt(p))
				throw new IncompleteException();
			if(DoorFamilies.MANYIDEAS_BIG.equals(DoorAdapterRegistry.familyOf(level.getBlockState(p).getBlock())))
				survivors.add(packed);
		}
		if(survivors.isEmpty())
			return null;
		long[] kept = survivors.stream().mapToLong(Long::longValue).toArray();
		DoorBinding next = binding.withSurvivingControls(kept, kept);
		return next == null ? null : next.sameGeometry(binding) ? binding : next;
	}

	@Override
	public void clearPoweredBound(Level level, DoorBinding binding)
	{
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!level.hasChunkAt(p))
				continue;
			BlockState s = level.getBlockState(p);
			if(DoorViews.bool(s, BlockStateProperties.POWERED) && DoorFamilies.MANYIDEAS_BIG.equals(DoorAdapterRegistry.familyOf(s.getBlock())))
				level.setBlock(p, s.setValue(BlockStateProperties.POWERED, false), Block.UPDATE_CLIENTS | Block.UPDATE_IMMEDIATE);
		}
	}

	@Override
	public void refreshRedstoneBound(Level level, DoorBinding binding)
	{
		BlockPos anchor = binding.anchorPos();
		if(level.hasChunkAt(anchor) && DoorFamilies.MANYIDEAS_BIG.equals(DoorAdapterRegistry.familyOf(level.getBlockState(anchor).getBlock())))
			level.neighborChanged(anchor, Blocks.AIR, anchor);
	}
}
