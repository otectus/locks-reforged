package melonslise.locks.common.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.service.LockMutationPolicy.Operation;
import melonslise.locks.common.service.LockMutationPolicy.Outcome;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.compat.door.adapter.LeafDoorAdapter;
import melonslise.locks.common.item.LockingItem;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/**
 * The one server-side path for administrative lock changes: {@code /locks} commands and structure-respawn resets.
 * Callers parse, authorize and format; everything that touches lock state happens here, on the server thread.
 *
 * <p>Every operation runs in two phases. <b>Preflight</b> resolves the canonical records, proves that every chunk
 * they occupy is loaded through a non-loading lookup, validates their geometry and checks the configured budgets — and
 * throws before anything changes. <b>Commit</b> then mutates each record in place through the shared transition
 * ({@link LocksUtil#setLocked}), which closes doors, notifies observers (persistence and client sync), and keeps the
 * record's identity, key credential, tier, enchantments, owner and inventory untouched. Records are never removed and
 * re-added just to change their state.
 *
 * <p>This is not a transaction across chunk files — normal saving gives no such guarantee — but a refused command
 * changes nothing, and an unexpected failure during commit is reported with the number of records already changed.
 */
public final class LockMutationService
{
	// Server entropy for rerolled combinations: never the record id, a coordinate or the world seed.
	private static final SecureRandom REROLL_RNG = new SecureRandom();

	private LockMutationService() {}

	/** A refused operation, with an operator-facing reason. Nothing was changed. */
	public static final class MutationException extends Exception
	{
		private static final long serialVersionUID = 1L;
		public final transient Component message;

		public MutationException(Component message)
		{
			super(message.getString());
			this.message = message;
		}
	}

	private static MutationException error(String key, Object... args)
	{
		return new MutationException(Component.translatable(Locks.ID + ".command.error." + key, args));
	}

	/**
	 * Preflight result: distinct canonical records, in discovery order.
	 *
	 * @param records  the records an operation acts on
	 * @param boundary records that only partly overlap a region; never acted on, reported by previews
	 */
	public record Selection(List<Lockable> records, List<Lockable> boundary) {}

	/** Commit result. {@code count} follows {@link LockMutationPolicy#counts}; the rest is diagnostic. */
	public record Result(int count, int processed, int sessionsClosed, int viewsClosed) {}

	// ---- Preflight ----------------------------------------------------------------------------------------------

	private static ILockableHandler handler(ServerLevel level) throws MutationException
	{
		ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
		if(handler == null)
			throw error("no_handler", level.dimension().location().toString());
		return handler;
	}

	private static String dim(ServerLevel level)
	{
		return level.dimension().location().toString();
	}

	/** The loaded chunk at a column, through the main-thread non-loading lookup, or an explicit error naming it. */
	private static LevelChunk loadedChunk(ServerLevel level, int cx, int cz) throws MutationException
	{
		LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
		if(chunk == null)
			throw error("unloaded_chunk", cx, cz, dim(level));
		return chunk;
	}

	/**
	 * Re-registers a loaded chunk's storage with the world index (idempotent, sends nothing, loads nothing) and
	 * returns its records. Afterwards every storage holding a record points at the same canonical instance.
	 */
	private static Collection<Lockable> reconciledRecords(ILockableHandler handler, LevelChunk chunk)
	{
		ILockableStorage storage = chunk.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
		if(storage == null)
			return List.of();
		handler.registerChunkStorage(chunk, storage, false);
		return storage.snapshot();
	}

	private static Lockable canonical(ILockableHandler handler, Lockable lkb)
	{
		Int2ObjectMap<Lockable> loaded = handler.getLoaded();
		Lockable current = loaded.get(lkb.id);
		return current == loaded.defaultReturnValue() ? lkb : current;
	}

	/**
	 * Checks one record's chunks and geometry before any mutation: every chunk it occupies (including neighbours of a
	 * cross-chunk lock) must be loaded, its box must be non-empty, and at least one block it protects must still exist.
	 */
	private static void validate(ServerLevel level, ILockableHandler handler, Lockable lkb) throws MutationException
	{
		if(lkb.bb.volume() <= 0)
			throw error("invalid_record", lkb.id, describeBounds(lkb.bb));
		List<int[]> missing = new ArrayList<>();
		lkb.bb.getContainedChunks((x, z) ->
		{
			if(level.getChunkSource().getChunkNow(x, z) == null)
				missing.add(new int[] { x, z });
			return false;
		});
		if(!missing.isEmpty())
			throw error("record_chunk_unloaded", lkb.id, missing.get(0)[0], missing.get(0)[1], dim(level));
		lkb.bb.getContainedChunks((x, z) ->
		{
			reconciledRecords(handler, level.getChunkSource().getChunkNow(x, z));
			return false;
		});
		boolean live = false;
		if(lkb.binding != null)
		{
			// A bound door is live while any of its members is still there; its broad bounds include gaps.
			for(long member : lkb.binding.members())
				if(!level.getBlockState(BlockPos.of(member)).isAir())
				{
					live = true;
					break;
				}
		}
		else
			for(BlockPos pos : lkb.bb.getContainedPos())
				if(!level.getBlockState(pos).isAir())
				{
					live = true;
					break;
				}
		if(!live)
			throw error("no_live_target", lkb.id, describeBounds(lkb.bb));
	}

	/**
	 * The distinct records whose protected volume contains {@code pos}. Either half of a double chest or a door finds
	 * the same record. A lock spanning other blocks is returned whole.
	 *
	 * @param forMutation also require every chunk of every record loaded, valid geometry and the record budget
	 */
	public static Selection selectAt(ServerLevel level, BlockPos pos, boolean forMutation) throws MutationException
	{
		if(!level.isInWorldBounds(pos))
			throw error("out_of_world", pos.getX(), pos.getY(), pos.getZ());
		ILockableHandler handler = handler(level);
		LevelChunk chunk = loadedChunk(level, pos.getX() >> 4, pos.getZ() >> 4);
		Map<Integer, Lockable> found = new LinkedHashMap<>();
		for(Lockable lkb : reconciledRecords(handler, chunk))
			if(lkb.covers(pos))
				found.putIfAbsent(lkb.id, canonical(handler, lkb));
		List<Lockable> records = new ArrayList<>(found.values());
		if(forMutation)
		{
			checkRecordBudget(records.size());
			for(Lockable lkb : records)
				validate(level, handler, lkb);
		}
		return new Selection(records, List.of());
	}

	/**
	 * The distinct records whose whole protected volume lies inside {@code region}, collected from the region's chunk
	 * stores (never by visiting blocks). Records that cross the region's boundary are returned separately and are
	 * never acted on. Every chunk of the region must be loaded, and the region must fit the configured budgets.
	 */
	public static Selection selectContained(ServerLevel level, LockRegion region, boolean forMutation) throws MutationException
	{
		BlockPos min = new BlockPos(region.minX, region.minY, region.minZ), max = new BlockPos(region.maxX, region.maxY, region.maxZ);
		if(!level.isInWorldBounds(min))
			throw error("out_of_world", min.getX(), min.getY(), min.getZ());
		if(!level.isInWorldBounds(max))
			throw error("out_of_world", max.getX(), max.getY(), max.getZ());
		switch(region.checkBudget(LocksServerConfig.MAX_REGION_VOLUME.get(), LocksServerConfig.MAX_REGION_CHUNKS.get()))
		{
			case VOLUME_EXCEEDED -> throw error("region_too_large", region.volume(), LocksServerConfig.MAX_REGION_VOLUME.get());
			case CHUNKS_EXCEEDED -> throw error("region_too_many_chunks", region.chunkCount(), LocksServerConfig.MAX_REGION_CHUNKS.get());
			default -> {}
		}
		ILockableHandler handler = handler(level);
		// Every chunk is proven loaded before any is read, so a missing chunk refuses the whole command up front.
		List<LevelChunk> chunks = new ArrayList<>();
		for(int cx = region.minChunkX(); cx <= region.maxChunkX(); ++cx)
			for(int cz = region.minChunkZ(); cz <= region.maxChunkZ(); ++cz)
				chunks.add(loadedChunk(level, cx, cz));
		Map<Integer, Lockable> contained = new LinkedHashMap<>();
		Map<Integer, Lockable> boundary = new LinkedHashMap<>();
		for(LevelChunk chunk : chunks)
			for(Lockable lkb : reconciledRecords(handler, chunk))
			{
				if(!region.intersects(lkb.bb))
					continue;
				(region.contains(lkb.bb) ? contained : boundary).putIfAbsent(lkb.id, canonical(handler, lkb));
			}
		List<Lockable> records = new ArrayList<>(contained.values());
		if(forMutation)
		{
			checkRecordBudget(records.size());
			for(Lockable lkb : records)
				validate(level, handler, lkb);
		}
		return new Selection(records, new ArrayList<>(boundary.values()));
	}

	private static void checkRecordBudget(int records) throws MutationException
	{
		int max = LocksServerConfig.MAX_AFFECTED_RECORDS.get();
		if(records > max)
			throw error("too_many_records", records, max);
	}

	// ---- Commit -------------------------------------------------------------------------------------------------

	/**
	 * Locks every selected record again. Picking sessions on each record are invalidated first — even when it is
	 * already locked, so a reset always takes effect against players mid-attempt — then container views are closed
	 * if the record is newly locking, then the shared transition closes doors and locks it. {@code reroll} also replaces
	 * the server-side combination in place, keeping the key credential and pin count; that change is persisted even
	 * though the locked flag may not change.
	 *
	 * @param source the acting entity for door game events, or null for the console, command blocks and functions
	 */
	public static Result relock(ServerLevel level, List<Lockable> records, boolean reroll, @Nullable Entity source) throws MutationException
	{
		ILockableHandler handler = handler(level);
		Operation op = reroll ? Operation.RELOCK_REROLL : Operation.RELOCK_KEEP;
		List<Outcome> outcomes = new ArrayList<>(records.size());
		int sessions = 0, views = 0;
		Lockable firstFailed = null;
		LockStateResult firstFailure = null;
		int failures = 0;
		for(Lockable lkb : records)
		{
			try
			{
				boolean wasLocked = lkb.lock.isLocked();
				lkb.revision.bump();
				sessions += closePickingSessions(level, lkb);
				if(!wasLocked)
					views += ContainerViewGuard.closeViews(level, lkb.bb);
				if(reroll)
					lkb.lock.reroll(REROLL_RNG);
				// A door that cannot be closed (obstructed, partly unloaded, unsupported) leaves its lock open: the record
				// is reported, never claimed as relocked.
				LockStateResult result = LocksUtil.setLocked(level, lkb, true, source);
				if(reroll)
					handler.markDirty(lkb);
				if(!result.succeeded())
				{
					if(firstFailed == null)
					{
						firstFailed = lkb;
						firstFailure = result;
					}
					++failures;
				}
				else if(!wasLocked)
					playAt(level, lkb, LocksSoundEvents.LOCK_CLOSE.get());
				outcomes.add(new Outcome(wasLocked, lkb.lock.isLocked(), result == LockStateResult.SUCCESS ? 1 : 0));
			}
			catch(RuntimeException e)
			{
				throw commitFailure(op, outcomes, lkb, e);
			}
		}
		if(firstFailed != null)
			throw error("door_close_failed", failures, firstFailed.id, firstFailure.id, LockMutationPolicy.total(op, outcomes));
		return new Result(LockMutationPolicy.total(op, outcomes), outcomes.size(), sessions, views);
	}

	/**
	 * Unlocks every selected record. Only the lock is released: no inventory is opened, no loot table is resolved, no
	 * door is forced open, and nothing is handed to anyone. Picking sessions on the records are ended.
	 */
	public static Result unlock(ServerLevel level, List<Lockable> records, @Nullable Entity source) throws MutationException
	{
		List<Outcome> outcomes = new ArrayList<>(records.size());
		int sessions = 0;
		for(Lockable lkb : records)
		{
			try
			{
				boolean wasLocked = lkb.lock.isLocked();
				lkb.revision.bump();
				sessions += closePickingSessions(level, lkb);
				LocksUtil.setLocked(level, lkb, false, source);
				if(wasLocked)
					playAt(level, lkb, LocksSoundEvents.LOCK_OPEN.get());
				outcomes.add(new Outcome(wasLocked, lkb.lock.isLocked(), 0));
			}
			catch(RuntimeException e)
			{
				throw commitFailure(Operation.UNLOCK, outcomes, lkb, e);
			}
		}
		return new Result(LockMutationPolicy.total(Operation.UNLOCK, outcomes), outcomes.size(), sessions, 0);
	}

	private static MutationException commitFailure(Operation op, List<Outcome> done, Lockable failed, RuntimeException e)
	{
		Locks.LOGGER.error("Lock {} failed on record {} after {} record(s) were already processed", op, failed.id, done.size(), e);
		return error("commit_failed", failed.id, LockMutationPolicy.total(op, done), String.valueOf(e.getMessage()));
	}

	/** Ends every player's picking session on this exact record, wherever they are. Returns how many ended. */
	public static int closePickingSessions(ServerLevel level, Lockable lkb)
	{
		int closed = 0;
		for(ServerPlayer player : List.copyOf(level.getServer().getPlayerList().getPlayers()))
			if(player.containerMenu instanceof LockPickingContainer lpc && lpc.lockable == lkb)
			{
				lpc.invalidate();
				++closed;
			}
		return closed;
	}

	private static void playAt(ServerLevel level, Lockable lkb, SoundEvent sound)
	{
		Vec3 center = lkb.bb.center();
		level.playSound(null, center.x, center.y, center.z, sound, SoundSource.BLOCKS, 1f, 1f);
	}

	// ---- Ensure -------------------------------------------------------------------------------------------------

	/** What {@code ensure} did: re-locked existing records, or created one new lock. */
	public record EnsureResult(@Nullable Result relocked, @Nullable Lockable created, @Nullable LockTargetResolver.Kind kind)
	{
		public int count()
		{
			return this.created != null ? 1 : this.relocked == null ? 0 : this.relocked.count();
		}
	}

	/**
	 * Re-locks the records covering {@code pos}, or — only when none exists — creates one plain lock of
	 * {@code lockItem} on a supported target there (single chest, verified double chest, barrel, or door leaf).
	 *
	 * <p>An existing record always wins: its tier, enchantments, credential and combination are kept. A created lock
	 * has a fresh credential: no command can recover the identity or secret of a record that was deleted, so keys
	 * made for the old lock will not open it. The target's complete footprint must be loaded and must not partly
	 * overlap another lock, and manual-placement restrictions (lockable blocks, maximum volume) still apply. No
	 * random generation roll and no loot table are involved.
	 */
	public static EnsureResult ensure(ServerLevel level, BlockPos pos, Item lockItem, @Nullable Entity source) throws MutationException
	{
		Selection existing = selectAt(level, pos, true);
		if(!LockMutationPolicy.ensureCreates(existing.records().size()))
			return new EnsureResult(relock(level, existing.records(), false, source), null, null);

		// A recognised modded door (a garage, a big door, a tall door, Japanese or Create doors) locks whole through its
		// adapter, under the same close-then-commit transaction as a player's lock. Plain vanilla leaves keep the path
		// below, which world generation and respawns share.
		DoorTarget door = DoorLockService.resolveTarget(level, pos);
		if(door.applicable() && door.adapter() != LeafDoorAdapter.VANILLA)
		{
			if(!door.resolved())
				throw error("door_unresolved", pos.getX(), pos.getY(), pos.getZ(), door.outcome().id);
			ItemStack stack = new ItemStack(lockItem);
			LockingItem.getOrSetId(stack);
			DoorLockService.Placement placed = DoorLockService.placeOnDoor(level, door, stack, door.transform(), source, LockOrigin.COMMAND);
			if(placed.result() != DoorLockService.PlaceResult.PLACED)
				throw error("door_refused", pos.getX(), pos.getY(), pos.getZ(), placed.message() == null ? "" : placed.message().getString());
			playAt(level, placed.lockable(), LocksSoundEvents.LOCK_CLOSE.get());
			return new EnsureResult(null, placed.lockable(), LockTargetResolver.Kind.DOOR);
		}
		LockTargetResolver.Resolution res = LockTargetResolver.resolve(level, pos, LockTargetResolver.Mode.STRICT);
		if(!res.ok())
		{
			if(res.rejection() == Rejection.UNAVAILABLE_CHUNK)
				throw error("target_chunk_unloaded", pos.getX(), pos.getY(), pos.getZ(), dim(level));
			if(res.rejection() == Rejection.UNSUPPORTED_GEOMETRY)
				throw error("unsupported_geometry", pos.getX(), pos.getY(), pos.getZ());
			throw error("unsupported_target", pos.getX(), pos.getY(), pos.getZ());
		}
		LockTargetResolver.Target target = res.target();
		ILockableHandler handler = handler(level);
		List<int[]> missing = new ArrayList<>();
		target.bounds().getContainedChunks((x, z) ->
		{
			if(level.getChunkSource().getChunkNow(x, z) == null)
				missing.add(new int[] { x, z });
			return false;
		});
		if(!missing.isEmpty())
			throw error("unloaded_chunk", missing.get(0)[0], missing.get(0)[1], dim(level));
		Lockable overlap = firstOverlap(level, handler, target.bounds());
		if(overlap != null)
			throw error("partial_overlap", describeBounds(target.bounds()), overlap.id, describeBounds(overlap.bb));
		for(BlockPos p : target.bounds().getContainedPos())
			if(!LocksServerConfig.canLock(level, p))
				throw error("not_lockable", p.getX(), p.getY(), p.getZ());
		if(target.bounds().volume() > LocksServerConfig.MAX_LOCKABLE_VOLUME.get())
			throw error("too_large", target.bounds().volume(), LocksServerConfig.MAX_LOCKABLE_VOLUME.get());

		ItemStack stack = new ItemStack(lockItem);
		Lockable lkb = new Lockable(target.bounds(), Lock.from(stack), target.transform(), stack, level, LockOrigin.COMMAND);
		if(!handler.add(lkb))
			throw error("add_refused", describeBounds(target.bounds()));
		// A freshly placed lock is locked: enforce "locked implies closed", stop any open view of the inventory, and
		// revoke item handlers other mods cached while it was unlocked.
		LocksUtil.closeDoors(level, lkb.bb, source);
		ContainerViewGuard.closeViews(level, lkb.bb);
		LocksUtil.revokeCachedHandlers(level, lkb.bb);
		playAt(level, lkb, LocksSoundEvents.LOCK_CLOSE.get());
		return new EnsureResult(null, lkb, target.kind());
	}

	@Nullable
	private static Lockable firstOverlap(ServerLevel level, ILockableHandler handler, Cuboid6i bounds)
	{
		Lockable[] hit = new Lockable[1];
		bounds.getContainedChunks((x, z) ->
		{
			LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
			if(chunk == null)
				return false;
			for(Lockable lkb : reconciledRecords(handler, chunk))
				if(lkb.overlaps(bounds, null))
				{
					hit[0] = lkb;
					return true;
				}
			return false;
		});
		return hit[0];
	}

	public static String describeBounds(Cuboid6i bb)
	{
		return bb.x1 + " " + bb.y1 + " " + bb.z1 + " .. " + (bb.x2 - 1) + " " + (bb.y2 - 1) + " " + (bb.z2 - 1);
	}
}
