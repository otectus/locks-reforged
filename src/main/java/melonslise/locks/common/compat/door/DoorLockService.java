package melonslise.locks.common.compat.door;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The one service the item, event, command and mixin code goes through for doors: finding every lock a request
 * touches, applying the existing authorization rules to all of them, and closing a door before a lock is committed or
 * relocked, with a result the caller must respect.
 */
public final class DoorLockService
{
	private DoorLockService() {}

	// ---- Lock queries -----------------------------------------------------------------------------------------------

	@Nullable
	private static ILockableHandler handler(Level level)
	{
		return level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
	}

	/** Whether this level has any lock loaded at all. The cheapest possible early exit for the door guards. */
	public static boolean anyLockables(Level level)
	{
		ILockableHandler handler = handler(level);
		return handler != null && !handler.getLoaded().isEmpty();
	}

	/** Every lock protecting this exact block: its cuboid for a plain lock, its member set for a bound door. */
	public static List<Lockable> locksAt(Level level, BlockPos pos)
	{
		ILockableHandler handler = handler(level);
		if(handler == null)
			return List.of();
		Int2ObjectMap<Lockable> chunk = handler.getInChunk(pos);
		if(chunk == null || chunk.isEmpty())
			return List.of();
		List<Lockable> out = new ArrayList<>(2);
		for(Lockable lkb : chunk.values())
			if(lkb.covers(pos))
				out.add(lkb);
		return out;
	}

	/** Every lock protecting any of the positions, deduplicated by record, in first-seen order. Loaded chunks only. */
	public static Map<Integer, Lockable> locksCovering(Level level, LongSet positions)
	{
		Map<Integer, Lockable> out = new LinkedHashMap<>();
		ILockableHandler handler = handler(level);
		if(handler == null || positions.isEmpty())
			return out;
		Long2ObjectOpenHashMap<Int2ObjectMap<Lockable>> chunks = new Long2ObjectOpenHashMap<>();
		LongOpenHashSet missing = new LongOpenHashSet();
		for(long packed : positions)
		{
			BlockPos pos = BlockPos.of(packed);
			long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
			if(missing.contains(key))
				continue;
			Int2ObjectMap<Lockable> chunk = chunks.get(key);
			if(chunk == null)
			{
				chunk = handler.getInChunk(pos);
				if(chunk == null || chunk.isEmpty())
				{
					missing.add(key);
					continue;
				}
				chunks.put(key, chunk);
			}
			for(Lockable lkb : chunk.values())
				if(lkb.covers(pos))
					out.putIfAbsent(lkb.id, lkb);
		}
		return out;
	}

	/**
	 * The locks a click at {@code pos} is about: the ones protecting the block, plus, for assemblies (garage doors, big
	 * doors), every lock the click's native operation would touch. Clicking any panel of a locked garage therefore
	 * finds its lock, even a panel generated since the lock last reconciled.
	 */
	public static List<Lockable> locksForInteraction(Level level, BlockPos pos, @Nullable Player player, ItemStack held)
	{
		List<Lockable> out = new ArrayList<>(locksAt(level, pos));
		if(!anyLockables(level) || !DoorViews.readable(level, pos))
			return out;
		BlockState state = level.getBlockState(pos);
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !adapter.usesBinding())
			return out;
		DoorPlan plan = player == null ? null : adapter.plan(level, pos, state, DoorRequest.use(player, held));
		if(plan == null)
			return out;
		for(Lockable lkb : locksCovering(level, plan.affected).values())
			if(!out.contains(lkb))
				out.add(lkb);
		return out;
	}

	// ---- Authorization ----------------------------------------------------------------------------------------------

	public static DoorAuthorization.LockFact fact(Lockable lkb)
	{
		UUID owner = EnchantmentPolicy.level(LocksEnchantments.AWARENESS, lkb.stack) > 0 ? LockItem.getOwner(lkb.stack) : null;
		return new DoorAuthorization.LockFact(lkb.id, lkb.lock.isLocked(), owner);
	}

	/**
	 * The actor for a request: a player becomes an Awareness-capable actor only after the server has checked the live
	 * dimension, that the target is loaded, and that it is within interaction reach (with a small allowance for the
	 * second leaf of a pair). A remembered, remote or client-supplied player is treated as automation.
	 */
	public static DoorAuthorization.Actor actor(Level level, BlockPos pos, @Nullable Entity entity)
	{
		if(!(entity instanceof Player player) || player.isSpectator() || player.level() != level || !DoorViews.readable(level, pos))
			return DoorAuthorization.Actor.AUTOMATION;
		if(!player.canReach(pos, 2.0d))
			return DoorAuthorization.Actor.AUTOMATION;
		return DoorAuthorization.Actor.verifiedPlayer(player.getUUID());
	}

	public static DoorAuthorization.Decision authorize(Level level, DoorPlan plan, DoorAuthorization.Actor actor, DoorAuthorization.Request request)
	{
		List<DoorAuthorization.LockFact> facts = new ArrayList<>();
		for(Lockable lkb : locksCovering(level, plan.affected).values())
			facts.add(fact(lkb));
		return DoorAuthorization.decide(request, facts, actor);
	}

	// ---- Placement --------------------------------------------------------------------------------------------------

	/** The door at {@code pos} for new placement or inspection, or {@link DoorTarget#notApplicable()}. */
	public static DoorTarget resolveTarget(Level level, BlockPos pos)
	{
		if(!DoorViews.readable(level, pos))
			return DoorTarget.notApplicable();
		BlockState state = level.getBlockState(pos);
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null)
			return DoorTarget.notApplicable();
		if(!adapter.support().supported())
			return DoorTarget.fail(adapter, DoorOutcome.UNSUPPORTED_VERSION);
		return adapter.resolve(level, pos);
	}

	/** Why a placement on a resolved door was refused, or null when it may proceed. */
	@Nullable
	public static Component placementProblem(Level level, DoorTarget target)
	{
		if(!target.resolved())
			return Component.translatable(target.outcome().messageKey());
		if(target.adapter() != null && !target.adapter().discoveryEnabled())
			return Component.translatable("locks.status.door.disabled");
		if(target.binding() == null && target.bounds().volume() > LocksServerConfig.MAX_LOCKABLE_VOLUME.get())
			return Component.translatable("locks.status.door.too_large");
		if(target.binding() != null && target.binding().memberCount() > DoorCompat.limits().maxMembers())
			return Component.translatable("locks.status.door.too_large");
		for(long packed : target.members())
		{
			BlockPos p = BlockPos.of(packed);
			if(!DoorViews.readable(level, p))
				return Component.translatable("locks.status.door.unloaded");
			if(!LocksServerConfig.canLock(level, p))
				return Component.translatable("locks.status.door.not_lockable");
		}
		boolean[] unloaded = { false };
		target.bounds().getContainedChunks((x, z) ->
		{
			if(level.getChunkSource().getChunkNow(x, z) == null)
				unloaded[0] = true;
			return false;
		});
		if(unloaded[0])
			return Component.translatable("locks.status.door.unloaded");
		if(firstOverlap(level, target.bounds(), target.binding()) != null)
			return Component.translatable("locks.status.door.conflict");
		return null;
	}

	/** The first existing lock that shares a block with the given footprint, or null. Loaded chunks only. */
	@Nullable
	public static Lockable firstOverlap(Level level, Cuboid6i bounds, @Nullable DoorBinding binding)
	{
		ILockableHandler handler = handler(level);
		if(handler == null)
			return null;
		Lockable[] found = { null };
		bounds.getContainedChunks((x, z) ->
		{
			BlockPos probe = new BlockPos(x << 4, 0, z << 4);
			Int2ObjectMap<Lockable> chunk = handler.getInChunk(probe);
			if(chunk == null)
				return false;
			for(Lockable lkb : chunk.values())
				if(lkb.overlaps(bounds, binding))
				{
					found[0] = lkb;
					return true;
				}
			return false;
		});
		return found[0];
	}

	public enum PlaceResult
	{
		PLACED,
		REFUSED
	}

	/**
	 * Places a lock on a resolved door as one transaction: validate everything, close the door under a reservation and
	 * verify it, and only then create the record. A failed close creates nothing, so the caller consumes no item and
	 * reports no success. The message explains a refusal and is null on success.
	 */
	public record Placement(PlaceResult result, @Nullable Lockable lockable, @Nullable Component message) {}

	public static Placement placeOnDoor(Level level, DoorTarget target, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin)
	{
		return placeOnDoor(level, target, lockStack, transform, placer, origin, true);
	}

	/** As above, with an explicit removal policy for the new record (an administrator's fixed lock). */
	public static Placement placeOnDoor(Level level, DoorTarget target, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin, boolean removable)
	{
		return withoutSnapshotCapture(level, () -> placeOnDoorNow(level, target, lockStack, transform, placer, origin, removable));
	}

	/**
	 * Runs a placement with Forge's block-snapshot capture switched off. A lock is placed from {@code Item#useOn}, where
	 * Forge records every block change as a placement by the player and fires place events for them afterwards; a
	 * protection mod (or Locks' own expansion guard) cancelling those would revert the door's closing after the lock
	 * already exists. Closing a door for a lock is not the player placing blocks, so it is applied directly, with its
	 * normal neighbour updates.
	 */
	private static <T> T withoutSnapshotCapture(Level level, java.util.function.Supplier<T> action)
	{
		boolean capturing = level.captureBlockSnapshots;
		level.captureBlockSnapshots = false;
		try
		{
			return action.get();
		}
		finally
		{
			level.captureBlockSnapshots = capturing;
		}
	}

	private static Placement placeOnDoorNow(Level level, DoorTarget target, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin, boolean removable)
	{
		Component problem = placementProblem(level, target);
		if(problem != null)
			return new Placement(PlaceResult.REFUSED, null, problem);
		Lock lock = lockFor(lockStack);
		if(lock == null)
			return new Placement(PlaceResult.REFUSED, null, Component.translatable("locks.status.malformed_lock"));
		if(lock.isLocked())
		{
			LockStateResult closed = closeTarget(level, target, placer);
			if(!closed.succeeded())
				return new Placement(PlaceResult.REFUSED, null, Component.translatable(closed.messageKey()));
		}
		ILockableHandler handler = handler(level);
		if(handler == null)
			return new Placement(PlaceResult.REFUSED, null, Component.translatable("locks.status.door.conflict"));
		Lockable lockable = new Lockable(target.bounds(), target.binding(), lock, transform, lockStack, level, origin);
		lockable.removable = removable;
		if(!handler.add(lockable))
			return new Placement(PlaceResult.REFUSED, null, Component.translatable("locks.status.door.conflict"));
		if(lock.isLocked())
		{
			clearPowered(level, lockable);
			LocksUtil.revokeCachedHandlers(level, lockable.bb);
		}
		return new Placement(PlaceResult.PLACED, lockable, target.binding() != null ? Component.translatable("locks.status.door.whole_door") : null);
	}

	/**
	 * Places a plain cuboid lock (a manual selection, a chest, a barrel, any block no door adapter claims) under the same
	 * transaction as a door: any door inside is closed and verified before the record exists, and nothing is created or
	 * consumed when that fails or the cuboid overlaps another lock.
	 */
	public static Placement placeCuboid(Level level, Cuboid6i bounds, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin)
	{
		return placeCuboid(level, bounds, lockStack, transform, placer, origin, LocksServerConfig.MAX_LOCKABLE_VOLUME.get(), true);
	}

	/**
	 * As above, for a target whose own validation allows a different volume (a whole, verified Create vault) and with an
	 * explicit removal policy for the new record.
	 */
	public static Placement placeCuboid(Level level, Cuboid6i bounds, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin, int maxVolume, boolean removable)
	{
		return withoutSnapshotCapture(level, () -> placeCuboidNow(level, bounds, lockStack, transform, placer, origin, maxVolume, removable));
	}

	// The record's lock, built from the normalized stack, or null when the stack's credential is malformed.
	@Nullable
	private static Lock lockFor(ItemStack lockStack)
	{
		try
		{
			return Lock.from(lockStack);
		}
		catch(IllegalStateException e)
		{
			return null;
		}
	}

	private static Placement placeCuboidNow(Level level, Cuboid6i bounds, ItemStack lockStack, Transform transform, @Nullable Entity placer, LockOrigin origin, int maxVolume, boolean removable)
	{
		if(firstOverlap(level, bounds, null) != null)
			return new Placement(PlaceResult.REFUSED, null, null);
		ILockableHandler handler = handler(level);
		if(handler == null || bounds.volume() > maxVolume)
			return new Placement(PlaceResult.REFUSED, null, null);
		Lock lock = lockFor(lockStack);
		if(lock == null)
			return new Placement(PlaceResult.REFUSED, null, Component.translatable("locks.status.malformed_lock"));
		if(lock.isLocked())
		{
			LockStateResult closed = closeCuboid(level, bounds, placer);
			if(!closed.succeeded())
				return new Placement(PlaceResult.REFUSED, null, Component.translatable(closed.messageKey()));
		}
		Lockable lockable = new Lockable(bounds, null, lock, transform, lockStack, level, origin);
		lockable.removable = removable;
		if(!handler.add(lockable, maxVolume))
			return new Placement(PlaceResult.REFUSED, null, null);
		if(lock.isLocked())
		{
			clearPowered(level, lockable);
			LocksUtil.revokeCachedHandlers(level, lockable.bb);
		}
		return new Placement(PlaceResult.PLACED, lockable, null);
	}

	private static LockStateResult closeTarget(Level level, DoorTarget target, @Nullable Entity source)
	{
		if(target.binding() != null)
			return closeBinding(level, target.binding(), source);
		return closeCuboid(level, target.bounds(), source);
	}

	// ---- Locking and unlocking --------------------------------------------------------------------------------------

	/**
	 * Puts a lock into the requested state. Unlocking always succeeds. Locking first closes the door the lock protects
	 * and verifies it; only then does the lock flip, so a failed close leaves the lock open, nothing is synchronised and
	 * no caller may report success. Repeated requests are idempotent.
	 */
	public static LockStateResult trySetLocked(Level level, Lockable lockable, boolean locked, @Nullable Entity source)
	{
		boolean wasLocked = lockable.lock.isLocked();
		if(!locked)
		{
			lockable.lock.setLocked(false);
			if(wasLocked)
				refreshRedstone(level, lockable);
			return LockStateResult.SUCCESS;
		}
		LockStateResult closed = closeForLock(level, lockable, source);
		if(!closed.succeeded())
			return closed;
		clearPowered(level, lockable);
		lockable.lock.setLocked(true);
		if(!wasLocked)
			LocksUtil.revokeCachedHandlers(level, lockable.bb);
		return closed;
	}

	/** Closes and verifies every door the lock protects. Server side only; the client always reports success. */
	public static LockStateResult closeForLock(Level level, Lockable lockable, @Nullable Entity source)
	{
		if(level.isClientSide)
			return LockStateResult.SUCCESS;
		DoorBinding binding = lockable.binding;
		if(binding == null && tryAdopt(level, lockable))
			binding = lockable.binding;
		if(binding == null)
			return closeCuboid(level, lockable.bb, source);
		DoorAdapter adapter = DoorAdapterRegistry.forProvider(binding.provider);
		if(adapter == null || !adapter.support().supported())
			return LockStateResult.UNSUPPORTED;
		// An explicit lock by someone allowed to lock it is the validated edit that may adopt columns added while the
		// door was open. Columns another lock owns never join.
		DoorBinding grown = adapter.expand(level, binding);
		if(grown != binding && !grown.sameGeometry(binding))
		{
			ILockableHandler handler = handler(level);
			Lockable overlap = firstOverlapExcept(level, grown.bounds(), grown, lockable.id);
			if(handler != null && overlap == null && handler.updateGeometry(lockable, grown))
				binding = grown;
		}
		return closeBinding(level, binding, source);
	}

	/**
	 * Adopts a plain lock placed on a garage or big door before 1.8.1 into a binding for that door, keeping its record,
	 * key, combination, item and owner. Only when the association is unambiguous: every block of its cuboid that is not
	 * air belongs to that one door, no other lock touches the door, and the door resolves completely. A deliberately
	 * mixed manual selection, or several old locks on one door, stay plain (and still protect what they cover) until an
	 * operator or the owner sorts them out.
	 */
	public static boolean tryAdopt(Level level, Lockable lockable)
	{
		if(level.isClientSide || lockable.binding != null || lockable.bb.volume() > DoorLimits.HARD_MAX_MEMBERS)
			return false;
		DoorTarget target = null;
		for(BlockPos pos : lockable.bb.getContainedPos())
		{
			if(!level.hasChunkAt(pos))
				return false;
			DoorAdapter adapter = DoorAdapterRegistry.adapterFor(level.getBlockState(pos));
			if(adapter != null && adapter.usesBinding())
			{
				target = resolveTarget(level, pos.immutable());
				break;
			}
		}
		if(target == null || !target.resolved() || target.binding() == null)
			return false;
		DoorBinding binding = target.binding();
		for(BlockPos pos : lockable.bb.getContainedPos())
			if(!level.getBlockState(pos).isAir() && !binding.isMember(pos))
				return false;
		for(Lockable other : locksCovering(level, new LongOpenHashSet(binding.members())).values())
			if(other.id != lockable.id)
				return false;
		if(firstOverlapExcept(level, binding.bounds(), binding, lockable.id) != null)
			return false;
		ILockableHandler handler = handler(level);
		if(handler == null || !handler.updateGeometry(lockable, binding))
			return false;
		DoorCompat.diagnostic("adopted:" + lockable.id, "Adopted plain lock {} into a binding for the {} at {}", lockable.id, binding.provider, binding.anchorPos().toShortString());
		return true;
	}

	private static LockStateResult closeBinding(Level level, DoorBinding binding, @Nullable Entity source)
	{
		DoorAdapter adapter = DoorAdapterRegistry.forProvider(binding.provider);
		if(adapter == null || !adapter.support().supported())
			return LockStateResult.UNSUPPORTED;
		LongSet reserved = new LongOpenHashSet(binding.members());
		try(DoorOperationContext.Scope scope = DoorOperationContext.reserve(level, source, reserved, footprint(binding)))
		{
			return adapter.closeBound(level, binding, source);
		}
	}

	/** Closes every recognised door inside a plain cuboid. Positions in unloaded chunks are skipped, as before. */
	public static LockStateResult closeCuboid(Level level, Cuboid6i bb, @Nullable Entity source)
	{
		if(level.isClientSide)
			return LockStateResult.SUCCESS;
		LockStateResult result = LockStateResult.ALREADY_CLOSED;
		LongOpenHashSet reserved = new LongOpenHashSet();
		for(BlockPos pos : bb.getContainedPos())
			reserved.add(pos.asLong());
		try(DoorOperationContext.Scope scope = DoorOperationContext.reserve(level, source, reserved, null))
		{
			for(BlockPos pos : bb.getContainedPos())
			{
				if(!level.hasChunkAt(pos))
					continue;
				BlockPos at = pos.immutable();
				DoorAdapter adapter = DoorAdapterRegistry.adapterFor(level.getBlockState(at));
				if(adapter == null)
					continue;
				if(adapter.isClosedAt(level, at))
					continue;
				if(!adapter.support().supported())
					return LockStateResult.UNSUPPORTED;
				LockStateResult closed = adapter.closeAt(level, at, source);
				if(!closed.succeeded())
					return closed;
				result = LockStateResult.SUCCESS;
			}
		}
		return result;
	}

	public static void clearPowered(Level level, Lockable lockable)
	{
		if(level.isClientSide)
			return;
		DoorBinding binding = lockable.binding;
		if(binding != null)
		{
			DoorAdapter adapter = DoorAdapterRegistry.forProvider(binding.provider);
			if(adapter != null)
				adapter.clearPoweredBound(level, binding);
			return;
		}
		for(BlockPos pos : lockable.bb.getContainedPos())
		{
			if(!level.hasChunkAt(pos))
				continue;
			DoorAdapter adapter = DoorAdapterRegistry.adapterFor(level.getBlockState(pos));
			if(adapter != null)
				adapter.clearPoweredAt(level, pos.immutable());
		}
	}

	/** After an unlock: doors, trapdoors and fence gates react to their current redstone. Never forces anything open. */
	public static void refreshRedstone(Level level, Lockable lockable)
	{
		if(level.isClientSide)
			return;
		DoorBinding binding = lockable.binding;
		if(binding != null)
		{
			DoorAdapter adapter = DoorAdapterRegistry.forProvider(binding.provider);
			if(adapter != null)
				adapter.refreshRedstoneBound(level, binding);
			return;
		}
		LocksUtil.refreshRedstone(level, lockable.bb);
	}

	@Nullable
	private static Lockable firstOverlapExcept(Level level, Cuboid6i bounds, DoorBinding binding, int except)
	{
		ILockableHandler handler = handler(level);
		if(handler == null)
			return null;
		Lockable[] found = { null };
		bounds.getContainedChunks((x, z) ->
		{
			Int2ObjectMap<Lockable> chunk = handler.getInChunk(new BlockPos(x << 4, 0, z << 4));
			if(chunk == null)
				return false;
			for(Lockable lkb : chunk.values())
				if(lkb.id != except && lkb.overlaps(bounds, binding))
				{
					found[0] = lkb;
					return true;
				}
			return false;
		});
		return found[0];
	}

	/** The vertical window below each control in which a close may generate panels. */
	public static DoorOperationContext.ColumnFootprint footprint(DoorBinding binding)
	{
		LongOpenHashSet columns = new LongOpenHashSet();
		int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		for(long packed : binding.controls())
		{
			BlockPos p = BlockPos.of(packed);
			columns.add(DoorOperationContext.ColumnFootprint.columnKey(p.getX(), p.getZ()));
			minY = Math.min(minY, p.getY());
			maxY = Math.max(maxY, p.getY());
		}
		return new DoorOperationContext.ColumnFootprint(columns, minY - DoorCompat.limits().maxSpan(), maxY);
	}

	// ---- Destruction --------------------------------------------------------------------------------------------------

	/**
	 * Whether breaking {@code support} would destroy a door standing on it that is locked against this player (or
	 * locked at all, for a null player). Only the block a door actually needs, through its native survival rule, counts;
	 * an arbitrary wall beside a door does not.
	 */
	public static boolean isProtectedSupport(Level level, BlockPos support, @Nullable Player player)
	{
		BlockPos above = support.above();
		if(!DoorViews.readable(level, above))
			return false;
		BlockState state = level.getBlockState(above);
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		if(adapter == null || !adapter.dependsOnSupport(level, above, state))
			return false;
		for(Lockable lkb : locksAt(level, above))
			if(lkb.lock.isLocked() && (player == null || !LocksUtil.ownsAwareness(lkb, player)))
				return true;
		return false;
	}
}
