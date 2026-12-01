package melonslise.locks.common.capability;

import java.util.function.IntPredicate;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;

/**
 * The rules that keep a lock record that spans several chunks consistent across saves, restarts and chunk-load order.
 * Pure (plain numbers and chunk keys), so they are unit-tested; {@link LockRecordStore} applies them.
 *
 * <p>Every chunk a record touches stores a full copy of it, and only loaded chunks are rewritten when it changes, so a
 * chunk that was unloaded at the time keeps an older copy on disk. The authoritative copy of such a record lives in its
 * dimension's store together with its revision, which only ever grows. When a chunk loads, its copy is judged against
 * the store: an older copy never replaces newer state, a copy of a deleted record is dropped, and a copy left in a chunk
 * the record no longer touches is dropped. A deletion leaves a tombstone naming every chunk that may still hold a copy on
 * disk; each chunk is crossed off once it has been saved without that record, and the tombstone goes when none is left.
 */
public final class RecordAuthority
{
	private RecordAuthority() {}

	public enum Verdict
	{
		/** Use the store's record; the chunk's copy is replaced by it. */
		USE_STORED,
		/** No usable stored record: this copy becomes (or stays) the authority. */
		USE_COPY,
		/** The record was deleted; the copy must go. */
		DROP_DELETED,
		/** The stored record no longer touches this chunk; the copy must go. */
		DROP_OUTSIDE
	}

	/**
	 * @param stored           whether the store holds this record
	 * @param storedRevision   the stored record's revision (ignored when not stored)
	 * @param copyRevision     the loading chunk's copy's revision
	 * @param chunkInFootprint whether the stored record still touches the loading chunk (ignored when not stored)
	 * @param deleted          whether a tombstone exists for this record id
	 */
	public static Verdict judge(boolean stored, long storedRevision, long copyRevision, boolean chunkInFootprint, boolean deleted)
	{
		if(deleted)
			return Verdict.DROP_DELETED;
		if(!stored)
			return Verdict.USE_COPY;
		// A copy newer than the store can only exist when the store's own save was lost; the newer data wins.
		if(copyRevision > storedRevision)
			return Verdict.USE_COPY;
		return chunkInFootprint ? Verdict.USE_STORED : Verdict.DROP_OUTSIDE;
	}

	/** Deleted records, each with the chunks that may still hold a stale copy on disk. */
	public static final class Tombstones
	{
		private static final String KEY_ID = "Id", KEY_REVISION = "Rev", KEY_PENDING = "Pending";

		private final Int2ObjectMap<Entry> entries = new Int2ObjectOpenHashMap<>();

		public record Entry(long revision, LongSet pendingChunks) {}

		public boolean isDeleted(int id)
		{
			return this.entries.containsKey(id);
		}

		public int size()
		{
			return this.entries.size();
		}

		/** Records a deletion. Every chunk in {@code chunks} must later be saved without the record. */
		public void add(int id, long revision, LongSet chunks)
		{
			Entry previous = this.entries.get(id);
			LongSet pending = new LongOpenHashSet(chunks);
			if(previous != null)
				pending.addAll(previous.pendingChunks());
			if(pending.isEmpty())
				this.entries.remove(id);
			else
				this.entries.put(id, new Entry(Math.max(revision, previous == null ? revision : previous.revision()), pending));
		}

		/** A deleted id may come back only through an explicit restore (Carry On placing a carried lock, say). */
		public void forget(int id)
		{
			this.entries.remove(id);
		}

		/**
		 * One chunk was written to disk holding the record ids accepted by {@code presentInSave}. Every tombstone waiting
		 * for that chunk whose record is absent from it is satisfied for that chunk. Returns whether anything changed.
		 */
		public boolean confirmSaved(long chunk, IntPredicate presentInSave)
		{
			boolean changed = false;
			var it = this.entries.int2ObjectEntrySet().iterator();
			while(it.hasNext())
			{
				var e = it.next();
				if(!e.getValue().pendingChunks().contains(chunk) || presentInSave.test(e.getIntKey()))
					continue;
				e.getValue().pendingChunks().remove(chunk);
				changed = true;
				if(e.getValue().pendingChunks().isEmpty())
					it.remove();
			}
			return changed;
		}

		public ListTag save()
		{
			ListTag list = new ListTag();
			for(var e : this.entries.int2ObjectEntrySet())
			{
				CompoundTag tag = new CompoundTag();
				tag.putInt(KEY_ID, e.getIntKey());
				tag.putLong(KEY_REVISION, e.getValue().revision());
				tag.put(KEY_PENDING, new LongArrayTag(e.getValue().pendingChunks().toLongArray()));
				list.add(tag);
			}
			return list;
		}

		public void load(ListTag list)
		{
			this.entries.clear();
			for(int i = 0; i < list.size(); ++i)
			{
				CompoundTag tag = list.getCompound(i);
				if(!tag.contains(KEY_ID, Tag.TAG_ANY_NUMERIC) || !tag.contains(KEY_PENDING, Tag.TAG_LONG_ARRAY))
					continue;
				LongSet pending = new LongOpenHashSet(tag.getLongArray(KEY_PENDING));
				if(!pending.isEmpty())
					this.entries.put(tag.getInt(KEY_ID), new Entry(tag.getLong(KEY_REVISION), pending));
			}
		}
	}
}
