package melonslise.locks.common.capability;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Observable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.init.LocksNetwork;
import melonslise.locks.common.init.LocksPacketDistributors;
import melonslise.locks.common.network.toclient.AddLockablePacket;
import melonslise.locks.common.network.toclient.AddLockableToChunkPacket;
import melonslise.locks.common.network.toclient.RemoveLockablePacket;
import melonslise.locks.common.network.toclient.UpdateLockablePacket;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.network.toclient.UpdateLockableGeometryPacket;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.LockEpoch;
import melonslise.locks.common.util.Lockable;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nullable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.IntTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.network.PacketDistributor;

/*
 * Manages and handles logic for all LOADED lockables by accessing internal ILockableStorage objects.
 * This means that there is no way of getting a list of ALL lockables in a world like before.
 *
 * Since 1.8.2, records whose footprint spans more than one chunk are also held by the dimension's LockRecordStore,
 * which is their authority: a chunk loading an older copy, or a copy of a deleted or moved record, can no longer bring
 * stale state back. See RecordAuthority.
 */
public class LockableHandler implements ILockableHandler
{
	public static final ResourceLocation ID = new ResourceLocation(Locks.ID, "lockable_handler");

	public final Level world;

	public AtomicInteger lastId = new AtomicInteger();

	public Int2ObjectMap<Lockable> lockables = new Int2ObjectLinkedOpenHashMap<Lockable>();

	// Guards all STRUCTURAL access to the lockables map. Mutations are otherwise main-thread-only, but async
	// chunk mods (C2ME) can read the map from a worker thread (StructureTemplate#fillFromWorld). Building a
	// snapshot of a fastutil open-addressing map while the main thread rehashes it reads a torn backing array
	// -> ArrayIndexOutOfBoundsException (the same "Index -1" crash, on the read side). Every put/remove and the
	// snapshotLoaded() read therefore happen under this monitor.
	private final Object mutex = new Object();

	// Server-side persistent backing for lastId (resolved lazily). Null on the client.
	private LocksSavedData savedData;
	// Server-side authority for records spanning several chunks (resolved with savedData). Null on the client.
	private LockRecordStore store;

	// One-time diagnostic: an off-thread id allocation before initIds() bootstrapped the persisted counter.
	private static final AtomicBoolean OFF_THREAD_NEXTID_LOGGED = new AtomicBoolean(false);
	// Record ids already reported as conflicting copies, so a conflict is logged once per id and server run.
	private final IntSet reportedConflicts = new IntOpenHashSet();

	public LockableHandler(Level world)
	{
		this.world = world;
	}

	// Resolves (and on first access bootstraps from) the persisted id counter. Returns null on the client,
	// and null when called off the main server thread before it has been resolved — DimensionDataStorage is
	// not thread-safe, and under async chunk mods (C2ME) structure placement can construct lockables (calling
	// nextId) on a worker thread. initIds() resolves it early on the main thread (LevelEvent.Load) so the
	// in-memory counter is always correct before any off-thread allocation.
	private LocksSavedData savedData()
	{
		if(this.savedData != null)
			return this.savedData;
		if(!(this.world instanceof ServerLevel sl))
			return null;
		net.minecraft.server.MinecraftServer server = sl.getServer();
		if(server == null || !server.isSameThread())
			return null;
		this.savedData = sl.getDataStorage().computeIfAbsent(LocksSavedData::load, LocksSavedData::new, LocksSavedData.NAME);
		this.store = sl.getDataStorage().computeIfAbsent(LockRecordStore::load, LockRecordStore::new, LockRecordStore.NAME);
		// Bootstrap the in-memory counter from the persisted value so ids stay unique across restarts.
		if(this.savedData.getLastId() > this.lastId.get())
			this.lastId.set(this.savedData.getLastId());
		return this.savedData;
	}

	// Resolves the persisted counter on the main thread (call from LevelEvent.Load). No-op on the client.
	public void initIds()
	{
		this.savedData();
	}

	/** The dimension's record store, or null on the client (or off the main thread before it was resolved). */
	@Nullable
	@Override
	public LockRecordStore store()
	{
		this.savedData();
		return this.store;
	}

	// Persists the id high-water-mark, but only on the main server thread (DimensionDataStorage mutation).
	// Off-thread allocations skip persistence; the next main-thread nextId/advanceLastId/add catches up.
	private void persistLastId(int id)
	{
		LocksSavedData data = this.savedData();
		if(data != null && id > data.getLastId())
		{
			data.setLastId(id);
			data.setDirty();
		}
	}

	public int nextId()
	{
		this.savedData(); // bootstrap lastId from disk on the main thread (no-op once resolved / off-thread)
		// If a worker allocates an id before initIds() (LevelEvent.Load) bootstrapped the persisted counter, the
		// in-memory lastId may start from 0 and collide with persisted ids. The advanceLastId backstop in
		// registerChunkStorage/add reconciles this when chunks load; surface the ordering so it is observable.
		if(this.savedData == null && this.world instanceof ServerLevel && OFF_THREAD_NEXTID_LOGGED.compareAndSet(false, true))
			Locks.LOGGER.warn("nextId() allocated an id before the persisted counter was bootstrapped (initIds/LevelEvent.Load). Ids will be reconciled via advanceLastId on chunk load. This message is logged once.");
		int id = this.lastId.incrementAndGet();
		this.persistLastId(id);
		return id;
	}

	// Ensures the id counter never hands out an id already used by a loaded lockable (defensive: also covers
	// pre-existing worlds whose persisted counter predates this fix).
	public void advanceLastId(int id)
	{
		int updated = this.lastId.updateAndGet(prev -> Math.max(prev, id));
		this.persistLastId(updated);
	}

	@Override
	public Int2ObjectMap<Lockable> getLoaded()
	{
		return this.lockables;
	}

	// Thread-safe snapshot of the loaded lockables for cross-thread readers (C2ME worker threads). Iterating or
	// copying getLoaded() directly off the main thread can crash; use this instead.
	@Override
	public List<Lockable> snapshotLoaded()
	{
		synchronized(this.mutex)
		{
			return new ArrayList<>(this.lockables.values());
		}
	}

	@Override
	public Int2ObjectMap<Lockable> getInChunk(BlockPos pos)
	{
		// getChunkNow is non-blocking (returns null if the chunk is not loaded to FULL); never use a blocking
		// getChunkAt here, which can re-park the main thread under C2ME's re-entrant chunk drains.
		LevelChunk ch = this.world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		if(ch == null)
			return null;
		ILockableStorage st = ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
		return st != null ? st.get() : null;
	}

	@Override
	public boolean add(Lockable lkb)
	{
		return this.add(lkb, LocksServerConfig.MAX_LOCKABLE_VOLUME.get());
	}

	@Override
	public boolean add(Lockable lkb, int maxVolume)
	{
		// A plain cuboid keeps the given volume limit ('Max Lockable Volume' unless a validated target such as a whole
		// Create vault supplies its own). A recognised door assembly is bounded by its own member limit instead, since
		// its broad bounds include gaps that are not protected.
		DoorBinding binding = lkb.binding;
		if(binding == null ? lkb.bb.volume() > maxVolume : binding.memberCount() > DoorCompat.limits().maxMembers())
			return false;
		List<ILockableStorage> sts = lkb.bb.<ILockableStorage>containedChunksTo((x, z) ->
		{
			LevelChunk ch = this.world.getChunkSource().getChunkNow(x, z); // non-blocking; null if not loaded
			if(ch == null)
				return null;
			ILockableStorage st = ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
			if(st == null)
				return null;
			return st.get().values().stream().anyMatch(lkb1 -> lkb1.overlaps(lkb)) ? null : st;
		}, true);
		if(sts == null)
			return false;

		// The authority first, so the record is canonical before anything can observe it. A record coming back under an
		// id that was deleted (a lock Carry On picked up and placed again) is made authoritative too: its tombstone goes,
		// and a stale copy left at its old position is recognised as outside its footprint.
		LockRecordStore store = this.world.isClientSide ? null : this.store();
		if(store != null && (lkb.spansChunks() || store.isDeleted(lkb.id)))
			store.put(lkb);
		// Add to chunk
		for(int a = 0; a < sts.size(); ++a)
			sts.get(a).add(lkb);
		// Add to world
		this.advanceLastId(lkb.id);
		synchronized(this.mutex)
		{
			this.lockables.put(lkb.id, lkb);
		}
		lkb.addObserver(this);
		LockEpoch.bump();
		// Do client/server extras
		if(this.world.isClientSide)
			lkb.swing(10);
		else
			LocksNetwork.MAIN.send(LocksPacketDistributors.TRACKING_AREA.with(() -> sts.stream().map(st -> ((LockableStorage) st).chunk)), new AddLockablePacket(lkb));
		return true;
	}

	@Override
	public void addDirect(Lockable lkb)
	{
		LockRecordStore store = this.world.isClientSide ? null : this.store();
		if(store != null && (lkb.spansChunks() || store.isDeleted(lkb.id)))
			store.put(lkb);
		synchronized(this.mutex)
		{
			this.lockables.put(lkb.id, lkb);
		}
		lkb.addObserver(this);
		lkb.bb.getContainedChunks((x, z) ->
		{
			LevelChunk ch = this.world.getChunkSource().getChunkNow(x, z); // non-blocking; null if not loaded
			if(ch != null)
				ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).ifPresent(st -> st.add(lkb));
			return false;
		});
		LockEpoch.bump();
		if(this.world.isClientSide)
			lkb.swing(10);
	}

	/**
	 * Removes a record from the world. Never loads a chunk: the copies in loaded chunks go now, and on the server the
	 * record's authority remembers the deletion (a tombstone naming every chunk of its footprint), so a copy still on
	 * disk in a chunk that was not loaded, or not yet saved, is dropped whenever that chunk loads instead of coming back.
	 */
	@Override
	public boolean remove(int id)
	{
		Lockable lkb = this.lockables.get(id);
		if(lkb == this.lockables.defaultReturnValue())
			return false;
		List<LevelChunk> chs = lkb.bb.containedChunksTo((x, z) -> this.world.getChunkSource().getChunkNow(x, z), false);
		boolean everyChunkLoaded = !chs.contains(null);

		// Remove from chunk
		for(int a = 0; a < chs.size(); ++a)
		{
			LevelChunk ch = chs.get(a);
			if(ch != null)
				ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).ifPresent(st -> st.remove(id));
		}
		// Remove from world
		synchronized(this.mutex)
		{
			this.lockables.remove(id);
		}
		lkb.deleteObserver(this);
		LockEpoch.bump();
		// Do client/server extras
		if(this.world.isClientSide)
			return true;
		LockRecordStore store = this.store();
		if(store != null && (store.contains(id) || lkb.spansChunks() || !everyChunkLoaded))
			store.delete(lkb);
		LocksNetwork.MAIN.send(LocksPacketDistributors.TRACKING_AREA.with(() -> chs.stream().filter(Objects::nonNull)), new RemoveLockablePacket(id));
		return true;
	}

	/**
	 * Moves a record to new door geometry in one step: its binding, its broad bounds, the chunk indexes holding it, the
	 * dirty flags of every chunk involved and every tracking client. The record keeps its identity, lock, combination,
	 * item, owner and observers, so this is never a remove-and-add (which would force-load every covered chunk and drop
	 * picking sessions). Refused, with nothing changed, when a chunk it must move between is not loaded: a stale copy
	 * would otherwise stay behind on disk. Server side; the client mirrors it from UpdateLockableGeometryPacket.
	 */
	@Override
	public boolean updateGeometry(Lockable lkb, @Nullable DoorBinding binding)
	{
		Cuboid6i oldBB = lkb.bb;
		Cuboid6i newBB = binding != null ? binding.bounds() : oldBB;
		LongOpenHashSet oldChunks = chunkKeys(oldBB), newChunks = chunkKeys(newBB);
		if(!this.world.isClientSide)
		{
			for(long key : oldChunks)
				if(this.world.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null)
					return false;
			for(long key : newChunks)
				if(this.world.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null)
					return false;
		}
		lkb.setGeometry(newBB, binding);
		// A moved record is always kept by the authority: a copy left on disk in a chunk it no longer touches must be
		// recognisable as stale whichever chunk loads first.
		LockRecordStore store = this.world.isClientSide ? null : this.store();
		if(store != null)
		{
			store.put(lkb);
			store.changed(lkb);
		}
		for(long key : oldChunks)
			if(!newChunks.contains(key))
			{
				LevelChunk ch = this.world.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
				if(ch != null)
					ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).ifPresent(st -> st.remove(lkb.id));
			}
		for(long key : newChunks)
		{
			LevelChunk ch = this.world.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if(ch == null)
				continue;
			ch.getCapability(LocksCapabilities.LOCKABLE_STORAGE).ifPresent(st -> st.add(lkb));
			ch.setUnsaved(true);
		}
		LockEpoch.bump();
		if(!this.world.isClientSide)
		{
			LongOpenHashSet all = new LongOpenHashSet(oldChunks);
			all.addAll(newChunks);
			LocksNetwork.MAIN.send(LocksPacketDistributors.TRACKING_AREA.with(() -> all.longStream().mapToObj(k -> this.world.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k))).filter(Objects::nonNull)),
				new UpdateLockableGeometryPacket(lkb));
		}
		return true;
	}

	private static LongOpenHashSet chunkKeys(Cuboid6i bb)
	{
		LongOpenHashSet keys = new LongOpenHashSet();
		bb.getContainedChunks((x, z) ->
		{
			keys.add(ChunkPos.asLong(x, z));
			return false;
		});
		return keys;
	}

	// Registers a freshly-loaded chunk's storage into the world-global loaded index. MAIN THREAD ONLY
	// (callers route off-thread chunk loads through LocksThreadUtil). Idempotent: safe to call more than
	// once for the same chunk, and deterministic regardless of the order adjacent chunks load.
	public void registerChunkStorage(LevelChunk chunk, ILockableStorage storage, boolean sync)
	{
		LockRecordStore store = this.world.isClientSide ? null : this.store();
		long chunkKey = chunk.getPos().toLong();
		boolean changed = false;
		for(Lockable parsed : storage.snapshot())
		{
			this.advanceLastId(parsed.id);
			Lockable canonical;
			synchronized(this.mutex)
			{
				canonical = this.lockables.get(parsed.id);
			}
			Lockable target;
			if(store != null)
			{
				Lockable stored = store.get(parsed.id);
				RecordAuthority.Verdict verdict = RecordAuthority.judge(stored != null, stored == null ? 0L : stored.recordRevision, parsed.recordRevision,
					stored != null && LockRecordStore.chunksOf(stored).contains(chunkKey), store.isDeleted(parsed.id));
				if(verdict == RecordAuthority.Verdict.DROP_DELETED || verdict == RecordAuthority.Verdict.DROP_OUTSIDE)
				{
					// A stale copy of a deleted or moved record: it leaves this chunk (which is then saved without it).
					storage.remove(parsed.id);
					Locks.LOGGER.debug("Dropped a stale copy of lock record {} from chunk {} ({})", parsed.id, chunk.getPos(), verdict);
					continue;
				}
				if(verdict == RecordAuthority.Verdict.USE_STORED)
					target = stored;
				else if(canonical != null)
					target = canonical;
				else
					target = parsed;
				if(target != stored && (target.spansChunks() || stored != null))
				{
					if(stored != null && canonical == null)
						Locks.LOGGER.warn("Lock record {} in chunk {} is newer (revision {}) than its stored authority (revision {}); using the newer copy", parsed.id, chunk.getPos(), parsed.recordRevision, stored.recordRevision);
					if(canonical == null || canonical == target)
						store.put(target);
				}
			}
			else
				target = canonical != null ? canonical : parsed;
			if(target != parsed)
				this.reportConflict(target, parsed, chunk);
			boolean added = false;
			synchronized(this.mutex)
			{
				Lockable current = this.lockables.get(target.id);
				if(current == null)
				{
					this.lockables.put(target.id, target);
					added = true;
				}
				else
					target = current;
			}
			if(added)
			{
				target.addObserver(this);
				changed = true;
			}
			if(target != parsed)
			{
				// Another chunk (or the authority) already provided this record. Point this chunk's storage at the
				// canonical instance so every occupied chunk references the same object and a stale chunk copy can
				// never overwrite live runtime state.
				storage.add(target);
			}
			if(sync && !this.world.isClientSide)
			{
				Lockable send = target;
				LocksNetwork.MAIN.send(PacketDistributor.TRACKING_CHUNK.with(() -> chunk), new AddLockableToChunkPacket(send, chunk));
			}
		}
		if(changed)
			LockEpoch.bump();
	}

	// Two saved copies of one record that disagree without either being newer can only come from saves made before
	// 1.8.2 (or a lost authority file). The loaded one is kept; nothing is re-rolled, and no credential is invented.
	private void reportConflict(Lockable kept, Lockable copy, LevelChunk chunk)
	{
		boolean newer = copy.recordRevision > kept.recordRevision;
		if(!newer && kept.lock.isLocked() == copy.lock.isLocked() && kept.lock.credential.equals(copy.lock.credential))
			return;
		synchronized(this.reportedConflicts)
		{
			if(!this.reportedConflicts.add(kept.id))
				return;
		}
		Locks.LOGGER.warn("Lock record {}: the copy saved in chunk {} ({}, revision {}) disagrees with the copy in use ({}, revision {}); keeping the one in use. Check the lock with /locks info",
			kept.id, chunk.getPos(), copy.lock.isLocked() ? "locked" : "unlocked", copy.recordRevision, kept.lock.isLocked() ? "locked" : "unlocked", kept.recordRevision);
	}

	// Drops the given (snapshotted) lockables from the world index when their chunk unloads, but only once
	// no OTHER occupied chunk they straddle is still loaded. The caller snapshots the storage and supplies the
	// unloading chunk pos, because the storage capability may already be invalidated by the time this runs.
	// MAIN THREAD ONLY on the server (the client runs it inline, having no server thread to defer to).
	public void unregisterChunkStorage(int chX, int chZ, List<Lockable> present)
	{
		for(Lockable lkb : present)
		{
			boolean anyOtherLoaded = !lkb.bb.getContainedChunks((x, z) -> !(x == chX && z == chZ) && this.world.hasChunk(x, z));
			if(!anyOtherLoaded)
			{
				synchronized(this.mutex)
				{
					this.lockables.remove(lkb.id);
				}
				lkb.deleteObserver(this);
				LockEpoch.bump();
			}
		}
	}

	// Marks every currently-loaded chunk the lockable occupies as unsaved, so lock-state changes that span a
	// chunk border persist consistently. Server-side only. The authority (when the record has one) is saved too.
	public void markDirty(Lockable lkb)
	{
		if(this.world.isClientSide)
			return;
		lkb.bb.getContainedChunks((x, z) ->
		{
			LevelChunk ch = this.world.getChunkSource().getChunkNow(x, z); // non-blocking; null if not loaded
			if(ch != null)
				ch.setUnsaved(true);
			return false;
		});
		LockRecordStore store = this.store();
		if(store != null)
			store.changed(lkb);
	}

	/** A durable change no observer reports (a rerolled combination, a removal policy): a new revision, saved and synced. */
	@Override
	public void markChanged(Lockable lkb)
	{
		++lkb.recordRevision;
		this.markDirty(lkb);
		if(!this.world.isClientSide)
			LocksNetwork.MAIN.send(LocksPacketDistributors.TRACKING_AREA.with(() -> lkb.bb.containedChunksTo((x, z) -> this.world.getChunkSource().getChunkNow(x, z), false).stream().filter(Objects::nonNull)), new UpdateLockablePacket(lkb));
	}

	@Override
	public void update(Observable o, Object arg)
	{
		if(!(o instanceof Lockable lockable))
			return;
		LockEpoch.bump();
		if(this.world.isClientSide)
			return;
		// Persist the state change across ALL occupied chunks, not just whichever one triggered it.
		this.markDirty(lockable);
		LocksNetwork.MAIN.send(LocksPacketDistributors.TRACKING_AREA.with(() -> lockable.bb.containedChunksTo((x, z) -> this.world.getChunkSource().getChunkNow(x, z), false).stream().filter(Objects::nonNull)), new UpdateLockablePacket(lockable));
		LockStateListeners.fire(this.world, lockable);
	}

	@Override
	public IntTag serializeNBT()
	{
		return IntTag.valueOf(this.lastId.get());
	}

	@Override
	public void deserializeNBT(IntTag nbt)
	{
		this.lastId.set(nbt.getAsInt());
	}
}
