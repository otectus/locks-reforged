package melonslise.locks.common.compat.door;

import java.util.Map;

import javax.annotation.Nullable;

import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The entry points the door mixins call. Each one follows the same pipeline:
 * <ol>
 * <li>cheap exits: not a recognised door, or no lock loaded in the level;</li>
 * <li>model the request with the door's adapter, including coupled doors and generated or removed panels;</li>
 * <li>collect <em>every</em> lock the request would touch and apply {@link DoorAuthorization} to all of them, with a
 * player only counting as a player after the server has validated them;</li>
 * <li>refuse before the first write, or let the native code run inside an authorized scope that carries the planned
 * writes, so nested calls and the deferred cleanup recognise them.</li>
 * </ol>
 * A request that cannot be modelled safely (an unloaded part, a limit, an unbounded native loop) is refused whenever a
 * lock is involved; without any lock nearby the native code always runs untouched.
 */
public final class DoorGuard
{
	private DoorGuard() {}

	public enum Kind
	{
		/** Not a door, or no lock involved: run the native code untouched, outside any scope. */
		PASS,
		/** Refuse before anything is written. */
		DENY,
		/** Allowed, but a lock is involved: run the native code inside an authorized scope. */
		SCOPED
	}

	public record Verdict(Kind kind, @Nullable DoorPlan plan, @Nullable Entity actor, boolean actorVerified)
	{
		static final Verdict PASS = new Verdict(Kind.PASS, null, null, false);
		static final Verdict DENY = new Verdict(Kind.DENY, null, null, false);
	}

	// ---- Re-entry for the dispatcher guards ---------------------------------------------------------------------------

	private record Reentry(Object target, long pos) {}

	private static final ThreadLocal<Reentry> REENTRY = new ThreadLocal<>();

	/**
	 * Marks the next guarded call on exactly this target and position as the authorized native call that a guard is
	 * re-invoking inside its scope. One-shot: the guard consumes it.
	 */
	public static void markReentry(Object target, BlockPos pos)
	{
		REENTRY.set(new Reentry(target, pos.asLong()));
	}

	/** Consumes the re-entry mark when it matches this call. */
	public static boolean consumeReentry(Object target, BlockPos pos)
	{
		Reentry mark = REENTRY.get();
		if(mark == null || mark.target() != target || mark.pos() != pos.asLong())
			return false;
		REENTRY.remove();
		return true;
	}

	public static void clearReentry()
	{
		REENTRY.remove();
	}

	/** Opens the authorized scope for a {@link Kind#SCOPED} verdict. */
	public static DoorOperationContext.Scope open(Level level, Verdict verdict)
	{
		return DoorOperationContext.authorized(level, verdict.actor(), verdict.actorVerified(), verdict.plan().writes);
	}

	/**
	 * After an authorized operation: every bound lock it touched reconciles once, so panels that appeared or retracted
	 * become (or stop being) members without the deferred cleanup having to guess.
	 */
	public static void afterOperation(Level level, Verdict verdict)
	{
		if(level.isClientSide || verdict.plan() == null || !(level instanceof net.minecraft.server.level.ServerLevel server))
			return;
		for(Lockable lkb : DoorLockService.locksCovering(level, verdict.plan().affected).values())
			if(lkb.binding != null)
				DoorBindingReconciler.request(server, lkb.id);
	}

	// ---- Entry points ---------------------------------------------------------------------------------------------------

	/**
	 * {@code BlockState#useItemOn} and {@code #useWithoutItem}, on both sides; the client uses its own copy of the locks only to
	 * avoid a visible flicker.
	 */
	public static Verdict onUse(BlockState state, Level level, Player player, BlockPos pos, net.minecraft.world.item.ItemStack held)
	{
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !DoorLockService.anyLockables(level))
			return Verdict.PASS;
		DoorPlan plan = adapter.plan(level, pos, state, DoorRequest.use(player, held));
		if(plan == null || plan.isEmpty())
			return Verdict.PASS;
		Verdict verdict = decide(level, pos, plan, player, "use");
		if(verdict.kind() == Kind.DENY)
			feedback(level, pos, plan, player);
		return verdict;
	}

	/** {@code BlockState#handleNeighborChanged}: redstone and neighbour updates. Server only; never has an actor. */
	public static Verdict onNeighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor)
	{
		if(level.isClientSide)
			return Verdict.PASS;
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !DoorLockService.anyLockables(level))
			return Verdict.PASS;
		DoorPlan plan = adapter.plan(level, pos, state, DoorRequest.neighborChanged(neighbor));
		if(plan == null || plan.isEmpty())
			return Verdict.PASS;
		return decide(level, pos, plan, null, "redstone");
	}

	/** A scheduled tick that changes the door's own state (Dramatic Doors' tooth door). Server only, no actor. */
	public static Verdict onTick(BlockState state, Level level, BlockPos pos)
	{
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !DoorLockService.anyLockables(level))
			return Verdict.PASS;
		DoorPlan plan = adapter.plan(level, pos, state, DoorRequest.tick());
		if(plan == null || plan.isEmpty())
			return Verdict.PASS;
		return decide(level, pos, plan, null, "tick");
	}

	/**
	 * A setter such as {@code DoorBlock#setOpen} or a mod's own one, called by AI, contraptions or other mods. Only
	 * opening is ever refused; closing stays free, as before. Server only. Returns true to cancel.
	 */
	public static boolean denySetOpen(Level level, BlockState state, BlockPos pos, boolean open, @Nullable Entity entity)
	{
		if(!open || level.isClientSide || DoorOperationContext.authorizedNested(level, pos))
			return false;
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !DoorLockService.anyLockables(level))
			return false;
		DoorPlan plan = adapter.plan(level, pos, state, DoorRequest.setOpen(entity, true));
		if(plan == null || plan.isEmpty())
			return false;
		return decide(level, pos, plan, entity, "setter").kind() == Kind.DENY;
	}

	/**
	 * A mod's own toggle helper called directly (Macaw's {@code toggleDoor}/{@code garageDoor}/{@code openDoor},
	 * Dramatic Doors' {@code toggleDoor}). The native recursion of an operation already authorized here passes through;
	 * anything else is checked on its own, as automation unless an authorized operation on this thread names a player.
	 */
	public static Verdict onHelper(Level level, BlockState state, BlockPos pos, DoorRequest request)
	{
		if(level.isClientSide || DoorOperationContext.authorizedNested(level, pos))
			return Verdict.PASS;
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !DoorLockService.anyLockables(level))
			return Verdict.PASS;
		DoorPlan plan = adapter.plan(level, pos, state, request);
		if(plan == null || plan.isEmpty())
			return Verdict.PASS;
		DoorOperationContext.Scope outer = DoorOperationContext.current(level);
		return decide(level, pos, plan, DoorOperationContext.actorOf(outer), "helper");
	}

	/**
	 * A write another mod makes to a coupled door on its own (Double Doors, Dramatic Doors' double-door helper): only
	 * that target is checked, so an unlocked leaf may still open while a locked one stays shut. Returns true to skip the
	 * write. {@code actor} is the player the other mod names, validated here like any other.
	 */
	public static boolean denyCoupledWrite(Level level, BlockPos target, BlockState current, BlockState next, @Nullable Entity actor)
	{
		if(level.isClientSide || !DoorLockService.anyLockables(level))
			return false;
		boolean opens = DoorViews.bool(next, net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)
			&& !DoorViews.bool(current, net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN);
		if(!opens)
			return false;
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(current);
		DoorPlan plan = adapter == null ? null : adapter.plan(level, target, current, DoorRequest.setOpen(actor, true));
		if(plan == null)
		{
			// A trapdoor, fence gate or other openable block the coupling mod writes directly.
			it.unimi.dsi.fastutil.longs.LongOpenHashSet affected = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
			affected.add(target.asLong());
			plan = new DoorPlan(LeafAdapterFallback.INSTANCE, DoorOutcome.RESOLVED, true, affected, affected);
		}
		return decide(level, target, plan, actor, "coupled").kind() == Kind.DENY;
	}

	/**
	 * A change to a door's configuration or structure (a redstone-key mode switch, a new panel beside a locked door).
	 * Every lock on the door must be open, Awareness owners included. Returns true to refuse, after telling the player.
	 */
	public static boolean denyModify(Level level, BlockPos pos, @Nullable Player player)
	{
		if(level.isClientSide)
			return false;
		DoorTarget target = DoorLockService.resolveTarget(level, pos);
		it.unimi.dsi.fastutil.longs.LongOpenHashSet positions = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(target.members());
		positions.add(pos.asLong());
		for(Lockable lkb : DoorLockService.locksCovering(level, positions).values())
			if(lkb.lock.isLocked())
			{
				if(player != null)
					player.displayClientMessage(Component.translatable("locks.status.door.unlock_first"), true);
				return true;
			}
		return false;
	}

	/**
	 * Dramatic Doors' {@code tryOpenDoubleDoor(level, state, pos)}: replays its target selection from the state it was
	 * handed, including its one-block offset for every non-lower third, and checks only the leaf it would write. The
	 * clicked leaf itself is not affected by a refusal here. Returns true to skip the coupling.
	 */
	public static boolean denyDramaticCoupling(Level level, BlockState state, BlockPos pos, boolean tall)
	{
		if(level.isClientSide || !DoorLockService.anyLockables(level))
			return false;
		if(!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) || !state.hasProperty(BlockStateProperties.OPEN) || !state.hasProperty(BlockStateProperties.DOOR_HINGE))
			return false;
		Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
		DoorHingeSide hinge = state.getValue(BlockStateProperties.DOOR_HINGE);
		BlockPos mirror = pos.relative(hinge == DoorHingeSide.RIGHT ? facing.getCounterClockWise() : facing.getClockWise());
		BlockPos target = !tall || "lower".equals(DoorViews.valueName(state, "third")) ? mirror : mirror.below();
		// The native helper would load an unloaded neighbour to read it; a lock there cannot be checked, so refuse.
		if(!DoorViews.readable(level, target))
			return true;
		BlockState other = level.getBlockState(target);
		if(other.getBlock() != state.getBlock() || !other.hasProperty(BlockStateProperties.OPEN) || other.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing
			|| DoorViews.bool(other, BlockStateProperties.POWERED) || other.getValue(BlockStateProperties.OPEN) != state.getValue(BlockStateProperties.OPEN)
			|| other.getValue(BlockStateProperties.DOOR_HINGE) == hinge)
			return false;
		DoorOperationContext.Scope outer = DoorOperationContext.current(level);
		return denyCoupledWrite(level, target, other, other.cycle(BlockStateProperties.OPEN), DoorOperationContext.actorOf(outer));
	}

	/**
	 * The checks a client-driven double-door request needs before another mod reads anything for it: the sender is in
	 * that level, the clicked block is loaded (never loaded on its behalf) and within interaction reach. Applied only
	 * while the level has locks loaded. Returns true to refuse the request.
	 */
	public static boolean rejectRemoteRequest(@Nullable Level level, @Nullable Player player, @Nullable BlockPos pos)
	{
		if(level == null || player == null || pos == null || level.isClientSide || !DoorLockService.anyLockables(level))
			return false;
		if(player.level() != level || !level.hasChunkAt(pos))
			return true;
		return !player.canInteractWithBlock(pos, 1.0d);
	}

	// ---- Decision -------------------------------------------------------------------------------------------------------

	private static Verdict decide(Level level, BlockPos pos, DoorPlan plan, @Nullable Entity actorEntity, String what)
	{
		if(plan.opens && DoorOperationContext.reservedAgainstOpening(level, plan.affected))
		{
			DoorCompat.diagnostic("reserved:" + what, "Refused a {} at {} while Locks is closing that door", what, pos.toShortString());
			return Verdict.DENY;
		}
		Map<Integer, Lockable> locks = DoorLockService.locksCovering(level, plan.affected);
		if(locks.isEmpty())
			return Verdict.PASS;
		DoorAuthorization.Actor actor = DoorLockService.actor(level, pos, actorEntity);
		if(!plan.ok())
		{
			DoorCompat.diagnostic("unsafe:" + plan.adapter.id(), "Refused a {} on {} at {}: {} (a lock is involved)", what, plan.adapter.id(), pos.toShortString(), plan.status.id);
			return Verdict.DENY;
		}
		java.util.List<DoorAuthorization.LockFact> facts = new java.util.ArrayList<>(locks.size());
		for(Lockable lkb : locks.values())
			facts.add(DoorLockService.fact(lkb));
		DoorAuthorization.Decision decision = DoorAuthorization.decide(plan.opens ? DoorAuthorization.Request.OPEN : DoorAuthorization.Request.CLOSE, facts, actor);
		if(!decision.allowed())
		{
			DoorCompat.diagnostic("denied:" + plan.adapter.id() + ":" + what, "Refused a {} on {} at {}: lock record {} is locked", what, plan.adapter.id(), pos.toShortString(), decision.deniedBy());
			return Verdict.DENY;
		}
		return new Verdict(Kind.SCOPED, plan, actorEntity, actor.verified());
	}

	/** The rattle a refused player interaction makes, unless every denying lock is Silent. No chat, no shock. */
	private static void feedback(Level level, BlockPos pos, DoorPlan plan, Player player)
	{
		if(level.isClientSide)
			return;
		for(Lockable lkb : DoorLockService.locksCovering(level, plan.affected).values())
			if(lkb.lock.isLocked() && EnchantmentPolicy.level(LocksEnchantments.SILENT, lkb.stack) == 0)
			{
				lkb.swing(20);
				level.playSound(null, pos, LocksSoundEvents.LOCK_RATTLE.get(), SoundSource.BLOCKS, 1f, 1f);
				return;
			}
	}

	/** The interaction result a refused click reports: the arm swings, nothing else happens. */
	public static InteractionResult denied(Level level)
	{
		return InteractionResult.sidedSuccess(level.isClientSide);
	}

	/** The same for the item half of a click; consuming it also keeps the block's default interaction from running. */
	public static ItemInteractionResult deniedItem(Level level)
	{
		return ItemInteractionResult.sidedSuccess(level.isClientSide);
	}

	/** Stand-in owner for plans about blocks no door adapter claims (coupled trapdoors and fence gates). */
	private enum LeafAdapterFallback implements DoorAdapter
	{
		INSTANCE;

		@Override
		public String id()
		{
			return "coupled_openable";
		}

		@Override
		public String modId()
		{
			return "minecraft";
		}

		@Override
		public DoorCompat.Support support()
		{
			return DoorCompat.Support.OK;
		}

		@Override
		public boolean usesBinding()
		{
			return false;
		}

		@Override
		public DoorTarget resolve(Level level, BlockPos pos)
		{
			return DoorTarget.notApplicable();
		}

		@Override
		@Nullable
		public DoorPlan plan(Level level, BlockPos pos, BlockState state, DoorRequest request)
		{
			return null;
		}

		@Override
		public LockStateResult closeAt(Level level, BlockPos pos, @Nullable Entity source)
		{
			return LockStateResult.ALREADY_CLOSED;
		}

		@Override
		public boolean isClosedAt(Level level, BlockPos pos)
		{
			return true;
		}
	}
}
