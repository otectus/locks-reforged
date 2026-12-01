package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;

/*
 * Internal storage for lockables with almost no handling logic
 * Also stores lockables which are shared by multiple chunks. Duplicate shared lockables are handled by checking if they have already been loaded before
 *
 * Held as the locks:lockable_storage data attachment on a ChunkAccess (LocksAttachments.LOCKABLE_STORAGE). Because the
 * attachment object does not know which chunk owns it, the mutating helpers are static and take the chunk so they can
 * mark it unsaved.
 */
public class ChunkLockData
{
	public Int2ObjectMap<Lockable> lockables = new Int2ObjectLinkedOpenHashMap<Lockable>();

	// Saved records this build cannot read safely (a missing or malformed credential, a corrupt entry). They are kept
	// verbatim and written back on every save, never enforced and never given a made-up credential; /locks info reports
	// them. Guarded by the same monitor as the map.
	private final List<CompoundTag> quarantined = new ArrayList<>();

	// Guards the fastutil map. It is written off the main thread (attachment deserialization and legacy chunk
	// migration run on the chunk IO worker, and under async chunk mods like C2ME on C2ME worker threads) and read on
	// the main thread, so every mutation and the cross-thread snapshot() copy happen under this monitor to publish
	// writes safely (a fastutil open-addressing map copied while another thread rehashes it reads a torn backing array).
	private final Object mutex = new Object();

	// Returns the chunk's storage, attaching an empty one if it has none yet.
	public static ChunkLockData get(ChunkAccess chunk)
	{
		return chunk.getData(LocksAttachments.LOCKABLE_STORAGE.get());
	}

	// Returns the chunk's storage only if it already has one. Use for reads, so querying a lock-free chunk does not
	// attach anything to it. (IAttachmentHolder has no getExistingData.)
	@Nullable
	public static ChunkLockData getExisting(ChunkAccess chunk)
	{
		return chunk.hasData(LocksAttachments.LOCKABLE_STORAGE.get()) ? chunk.getData(LocksAttachments.LOCKABLE_STORAGE.get()) : null;
	}

	public static void add(ChunkAccess chunk, Lockable lkb)
	{
		get(chunk).add(lkb);
		chunk.setUnsaved(true);
	}

	public static void remove(ChunkAccess chunk, int id)
	{
		ChunkLockData data = getExisting(chunk);
		if(data == null)
			return;
		data.remove(id);
		chunk.setUnsaved(true);
	}

	// Returns the LIVE backing map. Main-thread callers only -- for cross-thread reads (worker threads under
	// async chunk mods like C2ME) use snapshot() instead, which copies under the storage monitor.
	public Int2ObjectMap<Lockable> get()
	{
		return this.lockables;
	}

	// Thread-safe copy of the loaded lockables for cross-thread readers.
	public List<Lockable> snapshot()
	{
		synchronized(this.mutex)
		{
			return new ArrayList<>(this.lockables.values());
		}
	}

	public boolean isEmpty()
	{
		synchronized(this.mutex)
		{
			return this.lockables.isEmpty() && this.quarantined.isEmpty();
		}
	}

	/** Copies of the records this chunk keeps verbatim because they cannot be read safely. */
	public List<CompoundTag> quarantined()
	{
		synchronized(this.mutex)
		{
			List<CompoundTag> out = new ArrayList<>(this.quarantined.size());
			for(CompoundTag raw : this.quarantined)
				out.add(raw.copy());
			return out;
		}
	}

	// Prefer the static add(ChunkAccess, Lockable): this does not mark the owning chunk unsaved.
	public void add(Lockable lkb)
	{
		synchronized(this.mutex)
		{
			this.lockables.put(lkb.id, lkb);
		}
	}

	// Prefer the static remove(ChunkAccess, int): this does not mark the owning chunk unsaved.
	public void remove(int id)
	{
		synchronized(this.mutex)
		{
			this.lockables.remove(id);
		}
	}

	public ListTag save(HolderLookup.Provider provider)
	{
		ListTag list = new ListTag();
		synchronized(this.mutex)
		{
			for(Lockable lkb : this.lockables.values())
				list.add(Lockable.toNbt(provider, lkb));
			for(CompoundTag raw : this.quarantined)
				list.add(raw.copy());
		}
		return list;
	}

	// Pure chunk-local hydration. This must be safe to run off the main server thread, because chunk attachments are
	// deserialized on the chunk IO worker (and on C2ME worker threads under async chunk mods). It therefore NEVER
	// touches the world-global LockableHandler, observers, packets or the chunk's level (doing so corrupted the
	// non-thread-safe handler map -> ArrayIndexOutOfBoundsException). Registration into the handler happens later on
	// the main thread via LockableHandler#registerChunkStorage, driven by ChunkEvent.Load. We also validate
	// defensively so one bad entry can never abort the whole load.
	public void load(HolderLookup.Provider provider, ListTag nbt, Object owner)
	{
		synchronized(this.mutex)
		{
			this.lockables.clear();
			this.quarantined.clear();
			for(int a = 0; a < nbt.size(); ++a)
			{
				CompoundTag nbt1 = nbt.getCompound(a);
				int id = Lockable.idFromNbt(nbt1);
				try
				{
					Lockable lkb = Lockable.fromNbt(provider, nbt1);
					if(lkb.bb.volume() <= 0)
					{
						Locks.LOGGER.warn("Quarantining lock record {} in chunk {}: non-positive bounding box volume", id, owner);
						this.quarantined.add(nbt1.copy());
						continue;
					}
					if(lkb.stack.isEmpty())
					{
						Locks.LOGGER.warn("Quarantining lock record {} in chunk {}: its lock item no longer exists", id, owner);
						this.quarantined.add(nbt1.copy());
						continue;
					}
					this.lockables.put(lkb.id, lkb);
				}
				catch(Exception e)
				{
					// Kept, not deleted: a record that cannot be read safely today is still the only copy of that lock.
					Locks.LOGGER.warn("Quarantining unreadable lock record {} in chunk {} (kept verbatim, not enforced): {}", id, owner, e.toString());
					this.quarantined.add(nbt1.copy());
				}
			}
		}
	}

	public static final IAttachmentSerializer<ListTag, ChunkLockData> SERIALIZER = new IAttachmentSerializer<ListTag, ChunkLockData>()
	{
		@Override
		public ChunkLockData read(IAttachmentHolder holder, ListTag tag, HolderLookup.Provider provider)
		{
			ChunkLockData data = new ChunkLockData();
			data.load(provider, tag, holder instanceof ChunkAccess ch ? ch.getPos() : holder);
			return data;
		}

		@Override
		@Nullable
		public ListTag write(ChunkLockData attachment, HolderLookup.Provider provider)
		{
			// Returning null keeps lock-free chunks from carrying any attachment data on disk.
			return attachment.isEmpty() ? null : attachment.save(provider);
		}
	};
}
