package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-dimension authority for lock records whose footprint spans more than one chunk (a double chest on a chunk border,
 * a large Create vault, a door or an arena lock across a border), stored as {@code data/locks_records.dat} beside the
 * dimension's {@link LocksSavedData}.
 *
 * <p>The chunks keep their copies, which older builds still read, but for these records the store decides: see
 * {@link RecordAuthority}. Records inside one chunk need no entry, because their only copy is always saved with that
 * chunk. Main thread only; chunk deserialization (which may run on worker threads) never touches this.
 */
public class LockRecordStore extends SavedData
{
	public static final String NAME = Locks.ID + "_records";
	private static final String KEY_VERSION = "Version", KEY_RECORDS = "Records", KEY_TOMBSTONES = "Tombstones", KEY_UNREADABLE = "Unreadable";
	private static final int VERSION = 1;

	// The canonical instances: the same objects the handler and every chunk storage refer to while loaded.
	private final Int2ObjectMap<Lockable> records = new Int2ObjectOpenHashMap<>();
	private final RecordAuthority.Tombstones tombstones = new RecordAuthority.Tombstones();
	// Entries this build could not read, kept verbatim so a later build can.
	private final List<CompoundTag> unreadable = new ArrayList<>();

	public static final SavedData.Factory<LockRecordStore> FACTORY = new SavedData.Factory<>(LockRecordStore::new, LockRecordStore::load, null);

	public LockRecordStore() {}

	public static LockRecordStore load(CompoundTag nbt, HolderLookup.Provider provider)
	{
		LockRecordStore store = new LockRecordStore();
		ListTag records = nbt.getList(KEY_RECORDS, Tag.TAG_COMPOUND);
		for(int i = 0; i < records.size(); ++i)
		{
			CompoundTag raw = records.getCompound(i);
			try
			{
				Lockable lkb = Lockable.fromNbt(provider, raw);
				store.records.put(lkb.id, lkb);
			}
			catch(RuntimeException e)
			{
				Locks.LOGGER.warn("Keeping an unreadable stored lock record verbatim: {}", e.toString());
				store.unreadable.add(raw.copy());
			}
		}
		store.tombstones.load(nbt.getList(KEY_TOMBSTONES, Tag.TAG_COMPOUND));
		ListTag unreadable = nbt.getList(KEY_UNREADABLE, Tag.TAG_COMPOUND);
		for(int i = 0; i < unreadable.size(); ++i)
			store.unreadable.add(unreadable.getCompound(i).copy());
		return store;
	}

	@Override
	public CompoundTag save(CompoundTag nbt, HolderLookup.Provider provider)
	{
		nbt.putInt(KEY_VERSION, VERSION);
		ListTag records = new ListTag();
		for(Lockable lkb : this.records.values())
			records.add(Lockable.toNbt(provider, lkb));
		nbt.put(KEY_RECORDS, records);
		nbt.put(KEY_TOMBSTONES, this.tombstones.save());
		if(!this.unreadable.isEmpty())
		{
			ListTag unreadable = new ListTag();
			for(CompoundTag raw : this.unreadable)
				unreadable.add(raw.copy());
			nbt.put(KEY_UNREADABLE, unreadable);
		}
		return nbt;
	}

	@Nullable
	public Lockable get(int id)
	{
		return this.records.get(id);
	}

	public boolean contains(int id)
	{
		return this.records.containsKey(id);
	}

	public boolean isDeleted(int id)
	{
		return this.tombstones.isDeleted(id);
	}

	public int size()
	{
		return this.records.size();
	}

	public int tombstoneCount()
	{
		return this.tombstones.size();
	}

	/** Makes this instance the authority for its record id. */
	public void put(Lockable lkb)
	{
		if(this.records.put(lkb.id, lkb) != lkb)
			this.setDirty();
		this.tombstones.forget(lkb.id);
	}

	/** The record's durable state changed; it is saved with the next world save. */
	public void changed(Lockable lkb)
	{
		if(this.records.get(lkb.id) == lkb)
			this.setDirty();
	}

	/**
	 * Deletes a record: it leaves the store and a tombstone remembers every chunk of its last footprint, each of which may
	 * still hold a stale copy until it is saved without it.
	 */
	public void delete(Lockable lkb)
	{
		this.records.remove(lkb.id);
		LongSet chunks = chunksOf(lkb);
		this.tombstones.add(lkb.id, lkb.recordRevision, chunks);
		this.setDirty();
		Locks.LOGGER.debug("Lock record {} deleted; tombstone waits for {} chunk save(s)", lkb.id, chunks.size());
	}

	public static LongSet chunksOf(Lockable lkb)
	{
		LongSet out = new LongOpenHashSet();
		lkb.bb.getContainedChunks((x, z) ->
		{
			out.add(ChunkPos.asLong(x, z));
			return false;
		});
		return out;
	}

	// ---- Chunk saves, reported from any thread ------------------------------------------------------------------

	/** What one chunk save contained, captured on whatever thread wrote it and applied on the main thread. */
	public record SavedChunk(long chunk, IntSet ids) {}

	private final ConcurrentLinkedQueue<SavedChunk> savedChunks = new ConcurrentLinkedQueue<>();

	/** Thread-safe. Called from the chunk-save event with the record ids found in the saved attachment. */
	public void reportSaved(long chunk, IntSet ids)
	{
		if(this.tombstones.size() > 0)
			this.savedChunks.add(new SavedChunk(chunk, ids));
	}

	/** Main thread: applies the chunk saves reported since the last call. */
	public void drainSaved()
	{
		SavedChunk saved;
		boolean changed = false;
		while((saved = this.savedChunks.poll()) != null)
		{
			IntSet ids = saved.ids();
			changed |= this.tombstones.confirmSaved(saved.chunk(), ids::contains);
		}
		if(changed)
		{
			this.setDirty();
			Locks.LOGGER.debug("Chunk saves confirmed; {} tombstone(s) still waiting", this.tombstones.size());
		}
	}

	/** The record ids in a chunk's saved Locks storage attachment list. Pure NBT, safe on any thread. */
	public static IntSet idsIn(@Nullable ListTag storage)
	{
		IntSet ids = new IntOpenHashSet();
		if(storage == null)
			return ids;
		for(int i = 0; i < storage.size(); ++i)
			ids.add(storage.getCompound(i).getInt(Lockable.KEY_ID));
		return ids;
	}
}
