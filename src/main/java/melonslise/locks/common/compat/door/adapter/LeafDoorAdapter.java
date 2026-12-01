package melonslise.locks.common.compat.door.adapter;

import java.lang.reflect.Method;
import java.util.Set;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorFamilies;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.DoorPlan;
import melonslise.locks.common.compat.door.DoorRequest;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.compat.door.DoorViews;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.compat.door.plan.CellView;
import melonslise.locks.common.compat.door.plan.LeafCell;
import melonslise.locks.common.compat.door.plan.LeafPlanner;
import melonslise.locks.common.compat.door.plan.LeafPlanner.Leaf;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Hinged door leaves made of stacked parts: vanilla {@link DoorBlock} and every subclass without its own adapter
 * (including Macaw's 193 plain door registrations), Macaw's Japanese, shoji, sliding-glass and stable doors, Create's
 * sliding and folding doors, ManyIdeas' small double doors, and Dramatic Doors' tall and short doors (which are not
 * {@code DoorBlock}s at all).
 *
 * <p>A lock covers a complete, validated leaf, and its double-door partner when the pair checks out (same block and
 * facing, opposite hinges, same height). Locks never change what a door is: a redstone-only metal door stays redstone
 * only, sounds stay native, and a stable-head door stays a stable-head door.
 *
 * <p>Families whose own code writes the partner leaf in the same call (Create, ManyIdeas, Dramatic's Create-style tall
 * doors) plan both leaves as one indivisible request. Couplings added by other mods (Quark, Double Doors, Dramatic's
 * {@code tryOpenDoubleDoor}) are guarded where they write, one target at a time.
 */
public final class LeafDoorAdapter implements DoorAdapter
{
	private enum Coupling
	{
		/** One leaf per request; any pairing is another mod's separately guarded coupling. */
		NONE,
		/** The family's own code writes the partner leaf in the same call. */
		OWN_PAIR
	}

	public static final LeafDoorAdapter VANILLA = new LeafDoorAdapter("vanilla_leaf", "minecraft", DoorFamilies.VANILLA_LEAF, 2, Coupling.NONE, Set.of());
	public static final LeafDoorAdapter MACAW_JAPANESE = new LeafDoorAdapter("mcwdoors_japanese", "mcwdoors", DoorFamilies.MCWDOORS_JAPANESE, 2, Coupling.NONE,
		Set.of("melonslise.locks.mixin.compat.door.mcwdoors.JapaneseDoorsMixin"));
	public static final LeafDoorAdapter CREATE_SLIDING = new LeafDoorAdapter("create_sliding", "create", DoorFamilies.CREATE_SLIDING, 2, Coupling.OWN_PAIR,
		Set.of("melonslise.locks.mixin.compat.door.create.SlidingDoorBlockMixin"));
	public static final LeafDoorAdapter MANYIDEAS_DOUBLE = new LeafDoorAdapter("manyideas_double", "manyideas_core", DoorFamilies.MANYIDEAS_DOUBLE, 2, Coupling.OWN_PAIR,
		Set.of("melonslise.locks.mixin.compat.door.manyideas.DoubleDoorBlockMixin"));
	public static final LeafDoorAdapter DRAMATIC_TALL = new LeafDoorAdapter("dramatic_tall", "dramaticdoors", DoorFamilies.DRAMATIC_TALL, 3, Coupling.NONE,
		Set.of("melonslise.locks.mixin.compat.door.dramaticdoors.TallDoorBlockMixin"));
	public static final LeafDoorAdapter DRAMATIC_TALL_SLIDING = new LeafDoorAdapter("dramatic_tall_sliding", "dramaticdoors", DoorFamilies.DRAMATIC_TALL_SLIDING, 3, Coupling.OWN_PAIR,
		Set.of("melonslise.locks.mixin.compat.door.dramaticdoors.TallDoorBlockMixin", "melonslise.locks.mixin.compat.door.dramaticdoors.TallCreateSlidingDoorBlockMixin"));
	public static final LeafDoorAdapter DRAMATIC_SHORT = new LeafDoorAdapter("dramatic_short", "dramaticdoors", DoorFamilies.DRAMATIC_SHORT, 1, Coupling.NONE,
		Set.of("melonslise.locks.mixin.compat.door.dramaticdoors.ShortDoorBlockMixin"));

	// Dramatic Doors 1.21.1 replaced its hand_openable_*_metal_doors tags with these; a block in one opens by hand whatever
	// its block set type says.
	private static final TagKey<Block> DRAMATIC_HAND_TALL = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("dramaticdoors", "mob_interactable_tall_doors"));
	private static final TagKey<Block> DRAMATIC_HAND_SHORT = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("dramaticdoors", "mob_interactable_short_doors"));
	private static final TagKey<Block> DRAMATIC_SHORT_WOODEN = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("dramaticdoors", "short_wooden_doors"));
	private static final ResourceLocation TALL_TOOTH = ResourceLocation.fromNamespaceAndPath("dramaticdoors", "tall_tooth_door");
	private static final ResourceLocation SHORT_TOOTH = ResourceLocation.fromNamespaceAndPath("dramaticdoors", "short_tooth_door");
	private static final ResourceLocation REDSTONE_KEY = ResourceLocation.fromNamespaceAndPath("manyideas_core", "redstone_key");

	private final String id, modId, family;
	private final int parts;
	private final Coupling coupling;
	private final Set<String> hooks;

	private LeafDoorAdapter(String id, String modId, String family, int parts, Coupling coupling, Set<String> hooks)
	{
		this.id = id;
		this.modId = modId;
		this.family = family;
		this.parts = parts;
		this.coupling = coupling;
		this.hooks = hooks;
	}

	@Override
	public String id()
	{
		return this.id;
	}

	@Override
	public String modId()
	{
		return this.modId;
	}

	@Override
	public boolean usesBinding()
	{
		return false;
	}

	private boolean dramatic()
	{
		return "dramaticdoors".equals(this.modId);
	}

	@Override
	public DoorCompat.Support support()
	{
		for(String hook : this.hooks)
		{
			DoorCompat.Hook state = DoorCompat.hook(hook);
			if(state != null && state.state() == DoorCompat.HookState.APPLIED)
				continue;
			// Macaw's 1.1.2 Japanese doors do not override setOpen at all, so the base DoorBlock guard covers them.
			if(state != null && state.state() == DoorCompat.HookState.REFUSED && state.reason().startsWith("no-override"))
				continue;
			return DoorCompat.Support.unsupported(state == null ? "protection hook " + hook + " was never offered" : state.reason());
		}
		return DoorCompat.Support.OK;
	}

	private CellView<LeafCell> view(Level level)
	{
		return DoorViews.leaf(level, this.family);
	}

	// ---- Resolution ---------------------------------------------------------------------------------------------------

	@Override
	public DoorTarget resolve(Level level, BlockPos pos)
	{
		CellView<LeafCell> view = this.view(level);
		LeafPlanner.Resolution res = LeafPlanner.resolveLeaf(view, pos, this.parts);
		if(!res.outcome().resolved())
			return DoorTarget.fail(this, res.outcome());
		Leaf leaf = res.leaf();
		Leaf partner = LeafPlanner.partner(view, leaf);
		Cuboid6i bounds = partner == null ? leaf.bounds() : new Cuboid6i(leaf.lower(), partner.lower().above(this.parts - 1));
		long[] members = partner == null ? leaf.positions() : concat(leaf.positions(), partner.positions());
		// The model sits on the face that looks back towards where the door was placed from, normally the approach side.
		Transform tr = Transform.fromDirection(leaf.facing().getOpposite(), Direction.NORTH);
		return DoorTarget.cuboid(this, bounds, tr, leaf.lower(), members);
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
		CellView<LeafCell> view = this.view(level);
		LeafCell cell = view.cell(pos);
		if(cell == null || !cell.isDoor())
			return null;
		boolean open = cell.open();
		boolean opens;
		boolean includePartner = this.coupling == Coupling.OWN_PAIR;
		switch(request.kind())
		{
			case USE ->
			{
				if(!this.openableByHand(state, request))
					return null;
				opens = !open;
			}
			case NEIGHBOR_CHANGED ->
			{
				if(level.isClientSide || request.neighbor() == state.getBlock() || this.ignoresNeighbor(state, request.neighbor()))
					return null;
				if(!this.manyIdeasOpenable(state, false))
					return null;
				boolean powered = this.powered(level, view, pos, cell);
				if(powered == cell.powered())
					return null;
				opens = powered && !open;
			}
			case SET_OPEN, HELPER ->
			{
				if(open == request.open())
					return null;
				opens = request.open();
			}
			case TICK ->
			{
				if(!this.dramatic() || !isToothDoor(state) || !DoorCompat.isLoaded("blueprint"))
					return null;
				opens = !open;
			}
			default ->
			{
				return null;
			}
		}
		// Closing is never refused, and a leaf keeps its block while it moves, so a closing request needs no plan.
		if(!opens)
			return null;
		LongSet affected = new LongOpenHashSet();
		this.addLeaf(view, pos, cell, affected);
		if(includePartner)
			this.addOwnPartner(view, pos, cell, affected);
		if(this.family.equals(DoorFamilies.DRAMATIC_SHORT) && request.kind() == DoorRequest.Kind.SET_OPEN)
		{
			// Dramatic's short-door setter also flips a stacked short wooden door above it.
			BlockPos above = pos.above();
			if(DoorViews.readable(level, above) && level.getBlockState(above).is(DRAMATIC_SHORT_WOODEN))
				affected.add(above.asLong());
		}
		return new DoorPlan(this, DoorOutcome.RESOLVED, opens, affected, new LongOpenHashSet(affected));
	}

	/** Every part of the leaf the position belongs to; just the position itself for a malformed leaf. */
	private void addLeaf(CellView<LeafCell> view, BlockPos pos, LeafCell cell, LongSet out)
	{
		out.add(pos.asLong());
		LeafPlanner.Resolution res = LeafPlanner.resolveLeaf(view, pos, this.parts);
		if(res.outcome().resolved())
			for(long p : res.leaf().positions())
				out.add(p);
		else
			for(int a = 0; a < this.parts; ++a)
				out.add(pos.below(cell.part()).above(a).asLong());
	}

	/**
	 * The partner the family's own code writes in the same call: the leaf on the partner side at the same part, with
	 * the opposite hinge and the same facing. Any such leaf counts, whatever its open flag, so a mismatched pair is
	 * planned conservatively.
	 */
	private void addOwnPartner(CellView<LeafCell> view, BlockPos pos, LeafCell cell, LongSet out)
	{
		BlockPos side = pos.relative(cell.partnerSide());
		LeafCell other = view.cell(side);
		if(other == null)
		{
			out.add(side.asLong());
			return;
		}
		boolean sameKind = this.family.equals(DoorFamilies.MANYIDEAS_DOUBLE) ? other.isDoor() : other.isBlock(cell.block());
		if(sameKind && other.facing() == cell.facing() && other.rightHinge() != cell.rightHinge() && other.part() == cell.part())
			this.addLeaf(view, side, other, out);
	}

	private boolean openableByHand(BlockState state, DoorRequest request)
	{
		Block block = state.getBlock();
		switch(this.family)
		{
			case DoorFamilies.VANILLA_LEAF:
				return !(block instanceof DoorBlock door) || door.type().canOpenByHand();
			case DoorFamilies.MCWDOORS_JAPANESE:
				return !(block instanceof DoorBlock door) || door.type() != BlockSetType.IRON;
			case DoorFamilies.MANYIDEAS_DOUBLE:
				return !isItem(request, REDSTONE_KEY) && this.manyIdeasOpenable(state, true);
			case DoorFamilies.DRAMATIC_TALL:
			case DoorFamilies.DRAMATIC_TALL_SLIDING:
				return dramaticType(block).canOpenByHand() || state.is(DRAMATIC_HAND_TALL);
			case DoorFamilies.DRAMATIC_SHORT:
				return dramaticType(block).canOpenByHand() || state.is(DRAMATIC_HAND_SHORT);
			default:
				return true;
		}
	}

	private static boolean isItem(DoorRequest request, ResourceLocation id)
	{
		return !request.held().isEmpty() && id.equals(BuiltInRegistries.ITEM.getKey(request.held().getItem()));
	}

	/** ManyIdeas' redstone-key modes ({@code opened_by}): hand, redstone, both or nothing. True for other families. */
	private boolean manyIdeasOpenable(BlockState state, boolean byHand)
	{
		if(!this.family.equals(DoorFamilies.MANYIDEAS_DOUBLE))
			return true;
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

	/** Updates from the door's own kind are ignored natively; ManyIdeas and Dramatic compare the block itself. */
	private boolean ignoresNeighbor(BlockState state, @Nullable Block neighbor)
	{
		return neighbor != null && neighbor.defaultBlockState().is(state.getBlock());
	}

	/** The power the native neighbour code computes for this family. */
	private boolean powered(Level level, CellView<LeafCell> view, BlockPos pos, LeafCell cell)
	{
		if(level.hasNeighborSignal(pos))
			return true;
		switch(this.family)
		{
			case DoorFamilies.DRAMATIC_SHORT:
				return false;
			case DoorFamilies.DRAMATIC_TALL:
			case DoorFamilies.DRAMATIC_TALL_SLIDING:
			{
				boolean own = switch(cell.part())
				{
					case 0 -> level.hasNeighborSignal(pos.above()) || level.hasNeighborSignal(pos.above(2));
					case 1 -> level.hasNeighborSignal(pos.below()) || level.hasNeighborSignal(pos.above());
					default -> level.hasNeighborSignal(pos.below()) || level.hasNeighborSignal(pos.below(2));
				};
				return own || this.coupling == Coupling.OWN_PAIR && partnerPowered(level, view, pos, cell);
			}
			default:
			{
				boolean own = level.hasNeighborSignal(cell.part() == 0 ? pos.above() : pos.below());
				return own || this.coupling == Coupling.OWN_PAIR && partnerPowered(level, view, pos, cell);
			}
		}
	}

	private static boolean partnerPowered(Level level, CellView<LeafCell> view, BlockPos pos, LeafCell cell)
	{
		BlockPos side = pos.relative(cell.partnerSide());
		LeafCell other = view.cell(side);
		if(other == null || !other.isDoor() || other.facing() != cell.facing() || other.rightHinge() == cell.rightHinge())
			return false;
		return level.hasNeighborSignal(side) || level.hasNeighborSignal(cell.part() == 0 ? side.above() : side.below());
	}

	private static boolean isToothDoor(BlockState state)
	{
		ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
		return TALL_TOOTH.equals(key) || SHORT_TOOTH.equals(key);
	}

	private static BlockSetType dramaticType(Block block)
	{
		try
		{
			Object type = block.getClass().getMethod("type").invoke(block);
			if(type instanceof BlockSetType bst)
				return bst;
		}
		catch(ReflectiveOperationException | RuntimeException ignored) {}
		return BlockSetType.OAK;
	}

	// ---- Closing ------------------------------------------------------------------------------------------------------

	@Override
	public LockStateResult closeAt(Level level, BlockPos pos, @Nullable Entity source)
	{
		BlockState state = level.getBlockState(pos);
		if(!state.hasProperty(BlockStateProperties.OPEN) || !state.getValue(BlockStateProperties.OPEN))
			return LockStateResult.ALREADY_CLOSED;
		// Close from the canonical lowest part through the door's own setter, so its sounds, game events, pairing and
		// part synchronisation behave natively. Never write OPEN=false generically across arbitrary states.
		BlockPos at = pos;
		BlockState atState = state;
		LeafPlanner.Resolution res = LeafPlanner.resolveLeaf(this.view(level), pos, this.parts);
		if(res.outcome().resolved())
		{
			at = res.leaf().lower();
			atState = level.getBlockState(at);
		}
		if(this.dramatic())
		{
			if(!invokeDramaticSetOpen(atState.getBlock(), source, level, atState, at))
				return LockStateResult.UNSUPPORTED;
		}
		else if(atState.getBlock() instanceof DoorBlock door)
			door.setOpen(source, level, atState, at, false);
		else
			return LockStateResult.UNSUPPORTED;
		return this.isClosedAt(level, pos) ? LockStateResult.SUCCESS : LockStateResult.OBSTRUCTED;
	}

	private static boolean invokeDramaticSetOpen(Block block, @Nullable Entity source, Level level, BlockState state, BlockPos pos)
	{
		try
		{
			Method setOpen = block.getClass().getMethod("setOpen", Entity.class, Level.class, BlockState.class, BlockPos.class, boolean.class);
			setOpen.invoke(block, source, level, state, pos, false);
			return true;
		}
		catch(ReflectiveOperationException | RuntimeException e)
		{
			Locks.LOGGER.warn("Could not close Dramatic Doors door at {}: {}", pos.toShortString(), e.toString());
			return false;
		}
	}

	@Override
	public boolean isClosedAt(Level level, BlockPos pos)
	{
		BlockState state = level.getBlockState(pos);
		if(!state.hasProperty(BlockStateProperties.OPEN) || state.getValue(BlockStateProperties.OPEN))
			return !state.hasProperty(BlockStateProperties.OPEN);
		LeafPlanner.Resolution res = LeafPlanner.resolveLeaf(this.view(level), pos, this.parts);
		if(!res.outcome().resolved())
			return true;
		for(long p : res.leaf().positions())
		{
			BlockState part = level.getBlockState(BlockPos.of(p));
			if(DoorViews.bool(part, BlockStateProperties.OPEN))
				return false;
		}
		return true;
	}

	// ---- Redstone -----------------------------------------------------------------------------------------------------

	@Override
	public void clearPoweredAt(Level level, BlockPos pos)
	{
		BlockState state = level.getBlockState(pos);
		if(state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED)
			&& this.family.equals(DoorAdapterRegistry.familyOf(state.getBlock())))
			level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, false), Block.UPDATE_CLIENTS | Block.UPDATE_IMMEDIATE);
	}

	@Override
	public void refreshRedstoneAt(Level level, BlockPos pos)
	{
		level.neighborChanged(pos, Blocks.AIR, pos);
	}

	@Override
	public boolean dependsOnSupport(Level level, BlockPos doorPos, BlockState doorState)
	{
		LeafCell cell = DoorViews.leafCell(doorState, this.family);
		return cell.isDoor() && cell.part() == 0;
	}
}
