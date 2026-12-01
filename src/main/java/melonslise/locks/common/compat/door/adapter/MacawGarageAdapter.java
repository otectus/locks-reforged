package melonslise.locks.common.compat.door.adapter;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorFamilies;
import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.DoorPlan;
import melonslise.locks.common.compat.door.DoorRequest;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.compat.door.DoorViews;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.compat.door.plan.CellView;
import melonslise.locks.common.compat.door.plan.GarageCell;
import melonslise.locks.common.compat.door.plan.PersistentGaragePlanner;
import melonslise.locks.common.compat.door.plan.RetractingGaragePlanner;
import melonslise.locks.common.compat.door.plan.Simulation;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Macaw's Doors garage doors and portcullises ({@code com.mcwdoors.kikoz.objects.GarageDoor}): all four garage colours
 * and both portcullises. Two separately verified families of the NeoForge 1.21.1 releases share the class name but not
 * the behaviour:
 * <ul>
 * <li><b>1.1.5, retracting</b> ({@link RetractingGaragePlanner}): persistent top controls, generated lower panels;</li>
 * <li><b>1.1.2, persistent</b> ({@link PersistentGaragePlanner}): every panel persists, diagonal propagation.</li>
 * </ul>
 * Any other installed version is reported unsupported: new locks are refused on its garages with a clear message,
 * while existing locks keep their binding data. A lock on a garage covers the whole connected door through a
 * {@link DoorBinding}, never a single panel.
 */
public final class MacawGarageAdapter implements DoorAdapter, DoorAdapterRegistry.BindingProvider
{
	public static final MacawGarageAdapter INSTANCE = new MacawGarageAdapter();

	public static final String MOD_ID = "mcwdoors";
	public static final String RETRACTING_HOOK = "melonslise.locks.mixin.compat.door.mcwdoors.RetractingGarageDoorMixin";
	public static final String PERSISTENT_HOOK = "melonslise.locks.mixin.compat.door.mcwdoors.PersistentGarageDoorMixin";
	private static final String KEY_BLOCK = "Block", KEY_FACING = "Facing";
	private static final ResourceLocation GARAGE_SOUND = ResourceLocation.fromNamespaceAndPath(MOD_ID, "block.garage");

	private volatile String family;

	private MacawGarageAdapter() {}

	@Override
	public String id()
	{
		return "mcwdoors_garage";
	}

	@Override
	public String modId()
	{
		return MOD_ID;
	}

	@Override
	public boolean usesBinding()
	{
		return true;
	}

	@Override
	public boolean ownsProvider(String provider)
	{
		return RetractingGaragePlanner.PROVIDER.equals(provider) || PersistentGaragePlanner.PROVIDER.equals(provider);
	}

	/** {@code retracting}, {@code persistent}, or null for an unsupported or absent version. */
	@Nullable
	public String family()
	{
		String f = this.family;
		if(f == null)
		{
			f = DoorCompat.macawGarageFamily(DoorCompat.modVersion(MOD_ID));
			this.family = f == null ? "" : f;
		}
		return f.isEmpty() ? null : f;
	}

	private boolean retracting()
	{
		return "retracting".equals(this.family());
	}

	private String currentProvider()
	{
		return this.retracting() ? RetractingGaragePlanner.PROVIDER : PersistentGaragePlanner.PROVIDER;
	}

	@Override
	public DoorCompat.Support support()
	{
		String version = DoorCompat.modVersion(MOD_ID);
		String f = this.family();
		if(f == null)
			return DoorCompat.Support.unsupported("garage doors are verified only for Macaw's Doors 1.1.2 and 1.1.5 (installed: " + version + ")");
		String hook = this.retracting() ? RETRACTING_HOOK : PERSISTENT_HOOK;
		if(!DoorCompat.hooksApplied(Set.of(hook)))
		{
			DoorCompat.Hook state = DoorCompat.hook(hook);
			return DoorCompat.Support.unsupported("protection hook not applied: " + (state == null ? "never offered" : state.reason()));
		}
		return DoorCompat.Support.OK;
	}

	// ---- Resolution ---------------------------------------------------------------------------------------------------

	@Override
	public DoorTarget resolve(Level level, BlockPos pos)
	{
		String f = this.family();
		if(f == null)
			return DoorTarget.fail(this, DoorOutcome.UNSUPPORTED_VERSION);
		BlockState state = level.getBlockState(pos);
		DoorLimits limits = DoorCompat.limits();
		CellView<GarageCell> view = DoorViews.garage(level);
		CompoundTag extra = new CompoundTag();
		extra.putString(KEY_BLOCK, BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
		DoorBinding binding;
		if(this.retracting())
		{
			RetractingGaragePlanner.Resolution res = RetractingGaragePlanner.resolve(view, pos, limits.budget());
			if(!res.outcome().resolved())
				return DoorTarget.fail(this, res.outcome());
			RetractingGaragePlanner.Assembly assembly = res.assembly();
			// The member limit counts the door as it would stand closed, not only the tops of an open door: every column
			// from its top down to where a native close would stop.
			long closedFootprint = 0;
			for(RetractingGaragePlanner.Column column : assembly.columns().values())
				closedFootprint += (long) column.top().getY() - column.potentialLow() + 1L;
			if(closedFootprint > limits.maxMembers())
				return DoorTarget.fail(this, DoorOutcome.TOO_LARGE);
			binding = DoorBinding.of(RetractingGaragePlanner.PROVIDER, RetractingGaragePlanner.SCHEMA, assembly.anchor(), assembly.controls(), assembly.members(), 1, extra);
		}
		else
		{
			PersistentGaragePlanner.Resolution res = PersistentGaragePlanner.resolve(view, pos, limits.budget());
			if(!res.outcome().resolved())
				return DoorTarget.fail(this, res.outcome());
			PersistentGaragePlanner.Assembly assembly = res.assembly();
			extra.putString(KEY_FACING, assembly.facing().getSerializedName());
			binding = DoorBinding.of(PersistentGaragePlanner.PROVIDER, PersistentGaragePlanner.SCHEMA, assembly.anchor(), assembly.members(), assembly.members(), 1, extra);
		}
		Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
		return DoorTarget.bound(this, binding, Transform.fromDirection(facing, Direction.NORTH));
	}

	// ---- Effects ------------------------------------------------------------------------------------------------------

	@Override
	@Nullable
	public DoorPlan plan(Level level, BlockPos pos, BlockState state, DoorRequest request)
	{
		if(this.family() == null)
			return null;
		Block block = state.getBlock();
		CellView<GarageCell> view = DoorViews.garage(level);
		DoorLimits.Budget budget = DoorCompat.limits().budget();
		boolean retracting = this.retracting();
		Simulation<GarageCell> sim = switch(request.kind())
		{
			case USE ->
			{
				// The native useItemOn passes when the player holds this garage block's own item (to build the door).
				if(!request.held().isEmpty() && request.held().getItem() == block.asItem())
					yield null;
				yield retracting ? RetractingGaragePlanner.simulateUse(view, pos, budget) : PersistentGaragePlanner.simulateUse(view, pos, budget);
			}
			case NEIGHBOR_CHANGED ->
			{
				if(level.isClientSide)
					yield null;
				// The power the native code computes: the block and the one below (1.1.5) or above (1.1.2).
				boolean powered = level.hasNeighborSignal(pos) || level.hasNeighborSignal(retracting ? pos.below() : pos.above());
				if(powered == DoorViews.bool(state, BlockStateProperties.POWERED))
					yield null;
				yield retracting ? RetractingGaragePlanner.simulateNeighborChanged(view, pos, powered, budget)
					: PersistentGaragePlanner.simulateNeighborChanged(view, pos, powered, budget);
			}
			case HELPER ->
			{
				if(retracting)
					yield RetractingGaragePlanner.simulateToggle(view, block, pos, request.open(), request.facing() == null ? Direction.NORTH : request.facing(), budget);
				if(request.facing() == null)
					yield PersistentGaragePlanner.simulateOpenDoor(view, block, pos, request.open(), budget);
				yield PersistentGaragePlanner.simulateGarageDoor(view, block, pos, request.open(), request.facing(), budget);
			}
			default -> null;
		};
		return sim == null ? null : DoorPlan.fromSimulation(this, sim, pos);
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
		if(this.family() == null)
			return LockStateResult.UNSUPPORTED;
		if(!binding.provider.equals(this.currentProvider()))
			return LockStateResult.UNSUPPORTED;
		Block block = blockOf(level, binding);
		if(block == null)
			return LockStateResult.INCOMPLETE;
		CellView<GarageCell> view = DoorViews.garage(level);
		DoorLimits limits = DoorCompat.limits();
		boolean changed = false;
		if(this.retracting())
		{
			if(!(block instanceof MacawGarageAccess.Retracting access))
				return LockStateResult.UNSUPPORTED;
			RetractingGaragePlanner.ClosePlan plan = RetractingGaragePlanner.planClose(view, block, binding.controls(), limits.budget());
			switch(plan.result())
			{
				case INCOMPLETE:
					return LockStateResult.INCOMPLETE;
				case OBSTRUCTED:
					return LockStateResult.OBSTRUCTED;
				case TOO_LARGE:
					return LockStateResult.TOO_LARGE;
				default:
					break;
			}
			for(BlockPos top : plan.topsToClose())
			{
				// Revalidate before each native call: an earlier column's close (or a callback during it) may already
				// have closed this one, and the native loop must only ever run on a column the preflight bounded.
				GarageCell cell = view.cell(top);
				GarageCell below = view.cell(top.below());
				if(cell == null || below == null)
					return LockStateResult.INCOMPLETE;
				if(!cell.isBlock(block) || cell.part() != GarageCell.Part.TOP)
					return LockStateResult.CONFLICT;
				if(!cell.open() && !below.isAir())
					continue;
				if(below.isAir() && RetractingGaragePlanner.planClose(view, block, new long[] { top.asLong() }, limits.budget()).result() != RetractingGaragePlanner.Readiness.READY)
					return LockStateResult.OBSTRUCTED;
				access.locks$toggleDoor(level, top, false, cell.facing());
				changed = true;
			}
			if(!RetractingGaragePlanner.verifyClosed(view, block, binding.controls()))
				return LockStateResult.OBSTRUCTED;
		}
		else
		{
			if(!(block instanceof MacawGarageAccess.Persistent access))
				return LockStateResult.UNSUPPORTED;
			Direction facing = facingOf(binding);
			List<BlockPos> seeds = PersistentGaragePlanner.planClose(view, block, facing, binding.members(), limits.budget());
			if(seeds == null)
				return LockStateResult.INCOMPLETE;
			for(BlockPos seed : seeds)
			{
				GarageCell cell = view.cell(seed);
				if(cell == null)
					return LockStateResult.INCOMPLETE;
				if(!cell.isBlock(block) || !cell.open())
					continue;
				access.locks$garageDoor(level, seed, false, facing);
				changed = true;
			}
			if(!PersistentGaragePlanner.verifyClosed(view, block, facing, binding.members()))
				return LockStateResult.OBSTRUCTED;
		}
		if(changed)
		{
			SoundEvent sound = BuiltInRegistries.SOUND_EVENT.get(GARAGE_SOUND);
			if(sound != null)
				level.playSound(null, binding.anchorPos(), sound, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.8f);
			return LockStateResult.SUCCESS;
		}
		return LockStateResult.ALREADY_CLOSED;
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
		Block block = blockOf(level, binding);
		if(block == null || this.family() == null || !binding.provider.equals(this.currentProvider()))
			return false;
		CellView<GarageCell> view = DoorViews.garage(level);
		return this.retracting() ? RetractingGaragePlanner.verifyClosed(view, block, binding.controls())
			: PersistentGaragePlanner.verifyClosed(view, block, facingOf(binding), binding.members());
	}

	// ---- Geometry -----------------------------------------------------------------------------------------------------

	@Override
	@Nullable
	public DoorBinding reconcile(Level level, DoorBinding binding)
	{
		if(this.family() == null)
			return binding;
		if(!binding.provider.equals(this.currentProvider()))
			return this.migrate(level, binding);
		Block block = blockOf(level, binding);
		if(block == null)
			return binding;
		CellView<GarageCell> view = DoorViews.garage(level);
		long[] survivors, members;
		if(this.retracting())
		{
			survivors = RetractingGaragePlanner.survivingControls(view, block, binding.controls());
			if(survivors == null)
				throw new IncompleteException();
			if(survivors.length == 0)
				return null;
			members = RetractingGaragePlanner.currentMembers(view, block, survivors, DoorCompat.limits());
			if(members == null)
				throw new IncompleteException();
		}
		else
		{
			survivors = PersistentGaragePlanner.surviving(view, block, facingOf(binding), binding.members());
			if(survivors == null)
				throw new IncompleteException();
			if(survivors.length == 0)
				return null;
			members = survivors;
		}
		DoorBinding next = binding.withSurvivingControls(survivors, members);
		return next == null ? null : next.sameGeometry(binding) ? binding : next;
	}

	/**
	 * A binding written under the other garage family. Only the persistent-to-retracting upgrade (1.1.2 to 1.1.5) is
	 * migrated, and only when the anchor still stands, the door resolves cleanly under the new rules, and every surviving
	 * old member belongs to that one door: then the record keeps its identity, key, combination and owner and just
	 * changes provider. Anything ambiguous, and any downgrade, keeps the old binding untouched and still enforced.
	 */
	private DoorBinding migrate(Level level, DoorBinding binding)
	{
		if(!this.retracting() || !PersistentGaragePlanner.PROVIDER.equals(binding.provider))
			return binding;
		BlockPos anchor = binding.anchorPos();
		if(!DoorViews.readable(level, anchor))
			throw new IncompleteException();
		BlockState state = level.getBlockState(anchor);
		if(!DoorFamilies.MCWDOORS_GARAGE.equals(DoorAdapterRegistry.familyOf(state.getBlock())))
			return binding;
		DoorTarget target = this.resolve(level, anchor);
		if(!target.resolved())
			return binding;
		DoorBinding fresh = target.binding();
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!DoorViews.readable(level, p))
				throw new IncompleteException();
			if(level.getBlockState(p).is(state.getBlock()) && !fresh.isMember(packed))
				return binding;
		}
		return DoorBinding.of(fresh.provider, fresh.schema, fresh.anchorPos(), fresh.controls(), fresh.members(), binding.nextRevision(), fresh.extra());
	}

	@Override
	public DoorBinding expand(Level level, DoorBinding binding)
	{
		if(this.family() == null || !binding.provider.equals(this.currentProvider()) || !DoorViews.readable(level, binding.anchorPos()))
			return binding;
		DoorTarget target = this.resolve(level, binding.anchorPos());
		if(!target.resolved())
			return binding;
		DoorBinding fresh = target.binding();
		long[] oldControls = binding.controls();
		for(long c : oldControls)
			if(!fresh.isControl(c))
				return binding;
		if(fresh.controlCount() == binding.controlCount() && Arrays.equals(fresh.members(), binding.members()))
			return binding;
		return DoorBinding.of(binding.provider, binding.schema, binding.anchorPos(), fresh.controls(), fresh.members(), binding.nextRevision(), binding.extra());
	}

	// ---- Redstone -----------------------------------------------------------------------------------------------------

	@Override
	public void clearPoweredBound(Level level, DoorBinding binding)
	{
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!level.hasChunkAt(p))
				continue;
			BlockState state = level.getBlockState(p);
			if(state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED)
				&& DoorFamilies.MCWDOORS_GARAGE.equals(DoorAdapterRegistry.familyOf(state.getBlock())))
				level.setBlock(p, state.setValue(BlockStateProperties.POWERED, false), Block.UPDATE_CLIENTS | Block.UPDATE_IMMEDIATE);
		}
	}

	@Override
	public void clearPoweredAt(Level level, BlockPos pos)
	{
		DoorTarget target = this.resolve(level, pos);
		if(target.resolved())
			this.clearPoweredBound(level, target.binding());
	}

	@Override
	public void refreshRedstoneBound(Level level, DoorBinding binding)
	{
		// Every member re-evaluates, since any panel may be the one next to the power source. The first one that hears
		// power opens the whole door natively; the rest then find air or an unchanged power state and do nothing.
		for(long packed : binding.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(level.hasChunkAt(p) && DoorFamilies.MCWDOORS_GARAGE.equals(DoorAdapterRegistry.familyOf(level.getBlockState(p).getBlock())))
				level.neighborChanged(p, Blocks.AIR, p);
		}
	}

	@Override
	public void refreshRedstoneAt(Level level, BlockPos pos)
	{
		DoorTarget target = this.resolve(level, pos);
		if(target.resolved())
			this.refreshRedstoneBound(level, target.binding());
	}

	// ---- Helpers ------------------------------------------------------------------------------------------------------

	/** The garage block a binding belongs to: from its stored registry id, or the block at its anchor. */
	@Nullable
	private static Block blockOf(Level level, DoorBinding binding)
	{
		CompoundTag extra = binding.extra();
		if(extra != null && extra.contains(KEY_BLOCK))
		{
			ResourceLocation key = ResourceLocation.tryParse(extra.getString(KEY_BLOCK));
			Block block = key == null ? null : BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
			if(block != null && block != Blocks.AIR)
				return block;
		}
		BlockPos anchor = binding.anchorPos();
		if(!level.hasChunkAt(anchor))
			return null;
		Block block = level.getBlockState(anchor).getBlock();
		return DoorFamilies.MCWDOORS_GARAGE.equals(DoorAdapterRegistry.familyOf(block)) ? block : null;
	}

	private static Direction facingOf(DoorBinding binding)
	{
		CompoundTag extra = binding.extra();
		Direction facing = extra == null ? null : Direction.byName(extra.getString(KEY_FACING));
		return facing == null ? Direction.NORTH : facing;
	}
}
