package melonslise.locks.common.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.compat.create.CreateVaultLocks;
import melonslise.locks.common.compat.create.VaultResolution;
import melonslise.locks.common.compat.create.VaultTopology;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.compat.door.adapter.LeafDoorAdapter;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.service.LockMutationPolicy.Operation;
import melonslise.locks.common.service.LockMutationPolicy.Outcome;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.util.Transform;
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
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The one server-side path for administrative lock changes: {@code /locks} commands and structure-respawn resets.
 * Callers parse, authorize and format; everything that touches lock state happens here, on the server thread.
 *
 * <p>Every operation runs in two phases. <b>Preflight</b> resolves the whole logical target (both halves of a double
 * chest, every block of a Create vault, a door's members) or region, collects the canonical records that touch it,
 * proves that every chunk of every one of them is loaded through a non-loading lookup, validates their geometry and
 * checks the configured budgets — and throws before anything changes. <b>Commit</b> then mutates each record in place
 * through the shared transition ({@link LocksUtil#setLocked}), which closes doors, notifies observers (persistence and
 * client sync), and keeps the record's identity, key credential, tier, enchantments, owner and inventory untouched.
 * Records are never removed and re-added just to change their state, and nothing here loads a chunk.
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
	 * Preflight result: distinct canonical records, ordered by record id.
	 *
	 * @param records  the records an operation acts on
	 * @param boundary of those, the ones reaching outside a region (their whole footprint was checked too); empty for a
	 *                 point target
	 * @param target   what the selection resolved a point to, for diagnostics; null for a region
	 */
	public record Selection(List<Lockable> records, List<Lockable> boundary, @Nullable Target target) {}

	/**
	 * Commit result.
	 *
	 * @param matched   distinct records now in the requested state, including ones that already were (the command result)
	 * @param changed   of those, records whose state, combination or door actually changed
	 * @param processed records the operation visited
	 */
	public record Result(int matched, int changed, int processed, int sessionsClosed, int viewsClosed) {}

	/**
	 * The whole logical target behind one position.
	 *
	 * @param kind      what it is ({@code single_chest}, {@code double_chest}, {@code barrel}, {@code door}, {@code create_vault},
	 *                  or {@code block} for anything else)
	 * @param bounds    the volume the target occupies
	 * @param binding   a modded door's exact members, when it is one
	 * @param available false when part of it is in a chunk that is not loaded (or a vault's controller cannot be read)
	 * @param vault     the verified vault, when it is one and complete
	 */
	public record Target(String kind, Cuboid6i bounds, @Nullable DoorBinding binding, boolean available, @Nullable VaultTopology vault, @Nullable String problem) {}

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
		return current == null ? lkb : current;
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
	 * The whole logical target at a loaded position. Reads loaded blocks only; a part in an unloaded chunk makes the
	 * target unavailable instead of being loaded.
	 */
	public static Target resolveTarget(ServerLevel level, BlockPos pos)
	{
		Cuboid6i self = new Cuboid6i(pos, pos);
		if(CreateVaultLocks.isVault(level.getBlockState(pos)))
		{
			VaultResolution res = CreateVaultLocks.resolve(level, pos);
			if(res.valid())
				return new Target("create_vault", res.topology().bounds(), null, true, res.topology(), null);
			Cuboid6i shared = CreateVaultLocks.sharedVolume(level, pos);
			return new Target("create_vault", shared == null ? self : shared, null, res.status() != VaultResolution.Status.UNAVAILABLE, null, "vault_" + res.status().id);
		}
		DoorTarget door = DoorLockService.resolveTarget(level, pos);
		if(door.applicable() && door.adapter() != LeafDoorAdapter.VANILLA)
		{
			if(door.resolved())
				return new Target("door", door.bounds(), door.binding(), true, null, null);
			return new Target("door", self, null, true, null, door.outcome().id);
		}
		LockTargetResolver.Resolution res = LockTargetResolver.resolve(level, pos, LockTargetResolver.Mode.STRICT);
		if(res.ok())
			return new Target(res.target().kind().id, res.target().bounds(), null, true, null, null);
		if(res.rejection() == Rejection.UNAVAILABLE_CHUNK)
			return new Target("block", self, null, false, null, "unavailable_chunk");
		return new Target("block", self, null, true, null, null);
	}

	/** Every distinct record that touches the target (or covers the position), in record-id order. Loaded chunks only. */
	private static List<Lockable> recordsAt(ServerLevel level, ILockableHandler handler, BlockPos pos, Target target)
	{
		TreeMap<Integer, Lockable> found = new TreeMap<>();
		target.bounds().getContainedChunks((x, z) ->
		{
			LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
			if(chunk == null)
				return false;
			for(Lockable lkb : reconciledRecords(handler, chunk))
				if(lkb.covers(pos) || lkb.overlaps(target.bounds(), target.binding()))
					found.putIfAbsent(lkb.id, canonical(handler, lkb));
			return false;
		});
		return new ArrayList<>(found.values());
	}

	/**
	 * Diagnostics only: the records covering exactly {@code pos} (or attached to the vault it belongs to), from loaded
	 * chunks, without resolving or requiring the whole target. Never used to decide a mutation or a query.
	 */
	public static List<Lockable> recordsCovering(ServerLevel level, BlockPos pos) throws MutationException
	{
		ILockableHandler handler = handler(level);
		Cuboid6i self = new Cuboid6i(pos, pos);
		return recordsAt(level, handler, pos, new Target("block", self, null, true, null, null));
	}

	/**
	 * The distinct records protecting the logical target at {@code pos}: either half of a double chest, any member of a
	 * Create vault or any block of a door finds the same records, including an older lock that covers only part of the
	 * target. A lock spanning other blocks is returned whole.
	 *
	 * @param forMutation also require every chunk of every record loaded, valid geometry and the record budget
	 */
	public static Selection selectAt(ServerLevel level, BlockPos pos, boolean forMutation) throws MutationException
	{
		if(!level.isInWorldBounds(pos))
			throw error("out_of_world", pos.getX(), pos.getY(), pos.getZ());
		ILockableHandler handler = handler(level);
		loadedChunk(level, pos.getX() >> 4, pos.getZ() >> 4);
		Target target = resolveTarget(level, pos);
		// A target that cannot be seen whole is an availability error, not "no lock": 0 would be a wrong answer.
		if(!target.available())
			throw error("target_unavailable", pos.getX(), pos.getY(), pos.getZ(), dim(level));
		List<Lockable> records = recordsAt(level, handler, pos, target);
		if(forMutation)
		{
			checkRecordBudget(records.size());
			for(Lockable lkb : records)
				validate(level, handler, lkb);
		}
		return new Selection(records, List.of(), target);
	}

	/**
	 * The distinct records whose protected footprint intersects {@code region} (inclusive), collected from the region's
	 * chunk indexes (never by visiting blocks). A record reaching outside the region is included and its whole footprint
	 * is checked; it is also reported in {@link Selection#boundary}. Every chunk of the region must be loaded, and the
	 * region must fit the configured budgets.
	 */
	public static Selection selectIntersecting(ServerLevel level, LockRegion region, boolean forMutation) throws MutationException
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
		Cuboid6i box = region.toCuboid();
		TreeMap<Integer, Lockable> found = new TreeMap<>();
		for(LevelChunk chunk : chunks)
			for(Lockable lkb : reconciledRecords(handler, chunk))
				if(lkb.overlaps(box, null))
					found.putIfAbsent(lkb.id, canonical(handler, lkb));
		List<Lockable> records = new ArrayList<>(found.values());
		List<Lockable> boundary = new ArrayList<>();
		for(Lockable lkb : records)
			if(!region.contains(lkb.bb))
				boundary.add(lkb);
		if(forMutation)
		{
			checkRecordBudget(records.size());
			for(Lockable lkb : records)
				validate(level, handler, lkb);
		}
		return new Selection(records, boundary, null);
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
					handler.markChanged(lkb);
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
			throw error("door_close_failed", failures, firstFailed.id, firstFailure.id, LockMutationPolicy.matched(op, outcomes));
		return new Result(LockMutationPolicy.matched(op, outcomes), LockMutationPolicy.changed(op, outcomes), outcomes.size(), sessions, views);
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
		return new Result(LockMutationPolicy.matched(Operation.UNLOCK, outcomes), LockMutationPolicy.changed(Operation.UNLOCK, outcomes), outcomes.size(), sessions, 0);
	}

	/** Applies an explicit removal policy to records. Returns how many changed. Persisted and synchronized. */
	public static int setRemovable(ServerLevel level, List<Lockable> records, boolean removable) throws MutationException
	{
		ILockableHandler handler = handler(level);
		int changed = 0;
		for(Lockable lkb : records)
			if(lkb.removable != removable)
			{
				lkb.removable = removable;
				handler.markChanged(lkb);
				++changed;
			}
		return changed;
	}

	private static MutationException commitFailure(Operation op, List<Outcome> done, Lockable failed, RuntimeException e)
	{
		Locks.LOGGER.error("Lock {} failed on record {} after {} record(s) were already processed", op, failed.id, done.size(), e);
		return error("commit_failed", failed.id, LockMutationPolicy.changed(op, done), String.valueOf(e.getMessage()));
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

	/**
	 * What {@code ensure} did: locked existing records again, or created one new lock.
	 *
	 * @param removableChanged records whose removal policy an explicit {@code removable} argument changed
	 */
	public record EnsureResult(@Nullable Result relocked, @Nullable Lockable created, @Nullable String kind, int removableChanged)
	{
		/** Distinct records now locked on the target: the command's result. */
		public int count()
		{
			return this.created != null ? 1 : this.relocked == null ? 0 : this.relocked.matched();
		}
	}

	/**
	 * Makes sure the target at {@code pos} is protected by a locked lock of {@code lockItem}.
	 *
	 * <p>Records already on the target always win: when every one of them is of the requested type they are kept (their
	 * identity, tier, enchantments, credential, combination and keys) and locked again. A record of another type is a
	 * conflict: it is reported and nothing changes, since replacing or "upgrading" it would silently break its keys.
	 * Only a target with no record at all gets a new lock, created through the same validated placement as a player's:
	 * a single chest, a verified double chest, a barrel, a door (a recognised modded door as a whole) or a complete
	 * Create vault. A created lock has a fresh credential: no command can recover the identity of a lock that was
	 * deleted. No random generation roll, loot table, held item or dropped item is involved.
	 *
	 * @param removable an explicit removal policy for the target's records, or null to keep existing records' policy and
	 *                  give a new lock the normal default (removable)
	 */
	public static EnsureResult ensure(ServerLevel level, BlockPos pos, Item lockItem, @Nullable Boolean removable, @Nullable Entity source) throws MutationException
	{
		Selection existing = selectAt(level, pos, true);
		String requested = String.valueOf(ForgeRegistries.ITEMS.getKey(lockItem));
		List<String> items = new ArrayList<>(existing.records().size());
		for(Lockable lkb : existing.records())
			items.add(String.valueOf(ForgeRegistries.ITEMS.getKey(lkb.stack.getItem())));
		switch(LockMutationPolicy.ensure(items, requested))
		{
			case CONFLICT ->
			{
				Lockable other = existing.records().stream().filter(l -> !requested.equals(String.valueOf(ForgeRegistries.ITEMS.getKey(l.stack.getItem())))).findFirst().orElseThrow();
				throw error("ensure_conflict", pos.getX(), pos.getY(), pos.getZ(), other.id, String.valueOf(ForgeRegistries.ITEMS.getKey(other.stack.getItem())), requested);
			}
			case REUSE ->
			{
				Result relocked = relock(level, existing.records(), false, source);
				int policy = removable == null ? 0 : setRemovable(level, existing.records(), removable);
				return new EnsureResult(relocked, null, existing.target() == null ? null : existing.target().kind(), policy);
			}
			default -> {}
		}
		boolean removableNew = removable == null || removable;
		Target target = existing.target();
		if(target == null)
			throw error("unsupported_target", pos.getX(), pos.getY(), pos.getZ());

		// A Create vault locks whole, as the complete vault its controller describes and every member confirms.
		if(target.vault() != null || "create_vault".equals(target.kind()))
		{
			VaultResolution res = CreateVaultLocks.resolve(level, pos);
			if(!res.valid())
				throw error("vault_unresolved", pos.getX(), pos.getY(), pos.getZ(), res.message().getString());
			VaultTopology vault = res.topology();
			Component problem = CreateVaultLocks.placementProblem(level, vault);
			if(problem != null)
				throw error("vault_refused", pos.getX(), pos.getY(), pos.getZ(), problem.getString());
			ItemStack stack = new ItemStack(lockItem);
			DoorLockService.Placement placed = DoorLockService.placeCuboid(level, vault.bounds(), stack, Transform.fromDirection(net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.NORTH),
				source, LockOrigin.COMMAND, CreateVaultLocks.maxLockVolume(), removableNew);
			if(placed.result() != DoorLockService.PlaceResult.PLACED)
				throw error("add_refused", describeBounds(vault.bounds()));
			ContainerViewGuard.closeViews(level, placed.lockable().bb);
			playAt(level, placed.lockable(), LocksSoundEvents.LOCK_CLOSE.get());
			return new EnsureResult(null, placed.lockable(), target.kind(), 0);
		}

		// A recognised modded door (a garage, a big door, a tall door, Japanese or Create doors) locks whole through its
		// adapter, under the same close-then-commit transaction as a player's lock. Plain vanilla leaves keep the path
		// below, which world generation and respawns share.
		DoorTarget door = DoorLockService.resolveTarget(level, pos);
		if(door.applicable() && door.adapter() != LeafDoorAdapter.VANILLA)
		{
			if(!door.resolved())
				throw error("door_unresolved", pos.getX(), pos.getY(), pos.getZ(), door.outcome().id);
			ItemStack stack = new ItemStack(lockItem);
			DoorLockService.Placement placed = DoorLockService.placeOnDoor(level, door, stack, door.transform(), source, LockOrigin.COMMAND, removableNew);
			if(placed.result() != DoorLockService.PlaceResult.PLACED)
				throw error("door_refused", pos.getX(), pos.getY(), pos.getZ(), placed.message() == null ? "" : placed.message().getString());
			playAt(level, placed.lockable(), LocksSoundEvents.LOCK_CLOSE.get());
			return new EnsureResult(null, placed.lockable(), "door", 0);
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
		LockTargetResolver.Target vanilla = res.target();
		List<int[]> missing = new ArrayList<>();
		vanilla.bounds().getContainedChunks((x, z) ->
		{
			if(level.getChunkSource().getChunkNow(x, z) == null)
				missing.add(new int[] { x, z });
			return false;
		});
		if(!missing.isEmpty())
			throw error("unloaded_chunk", missing.get(0)[0], missing.get(0)[1], dim(level));
		Lockable overlap = DoorLockService.firstOverlap(level, vanilla.bounds(), null);
		if(overlap != null)
			throw error("partial_overlap", describeBounds(vanilla.bounds()), overlap.id, describeBounds(overlap.bb));
		for(BlockPos p : vanilla.bounds().getContainedPos())
			if(!LocksServerConfig.canLock(level, p))
				throw error("not_lockable", p.getX(), p.getY(), p.getZ());
		if(vanilla.bounds().volume() > LocksServerConfig.MAX_LOCKABLE_VOLUME.get())
			throw error("too_large", vanilla.bounds().volume(), LocksServerConfig.MAX_LOCKABLE_VOLUME.get());

		// The shared placement transaction: a door inside is closed and verified first, the record exists only then, and
		// item handlers other mods cached while it was unlocked are revoked.
		DoorLockService.Placement placed = DoorLockService.placeCuboid(level, vanilla.bounds(), new ItemStack(lockItem), vanilla.transform(), source, LockOrigin.COMMAND,
			LocksServerConfig.MAX_LOCKABLE_VOLUME.get(), removableNew);
		if(placed.result() != DoorLockService.PlaceResult.PLACED)
			throw error("add_refused", describeBounds(vanilla.bounds()));
		// A freshly placed lock is locked: stop any open view of the inventory.
		ContainerViewGuard.closeViews(level, placed.lockable().bb);
		playAt(level, placed.lockable(), LocksSoundEvents.LOCK_CLOSE.get());
		return new EnsureResult(null, placed.lockable(), vanilla.kind().id, 0);
	}

	public static String describeBounds(Cuboid6i bb)
	{
		return bb.x1 + " " + bb.y1 + " " + bb.z1 + " .. " + (bb.x2 - 1) + " " + (bb.y2 - 1) + " " + (bb.z2 - 1);
	}
}
