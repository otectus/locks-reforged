package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.worldgen.locks.PendingGeneratedLock;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;

/**
 * Per-chunk generated-lock bookkeeping, saved with the chunk as its own data attachment
 * ({@code locks:pending_generated_locks}) so the existing lock storage format is untouched. It holds two things:
 * <ul>
 * <li><b>finalization pending</b>: set the moment a freshly generated chunk loads, cleared once the new-chunk pass has
 * run. If the chunk unloads first, the flag is saved with it and the pass resumes on its next load, so an eligible
 * container is never silently dropped. It is the only way an already generated chunk is ever scanned automatically;</li>
 * <li><b>waiting decisions</b> ({@link PendingGeneratedLock}): locks that were decided but cross into a chunk that was
 * not loaded yet.</li>
 * </ul>
 * Only server code attaches it, and an empty one writes nothing, so lock-free chunks carry no extra data. Older builds
 * ignore the attachment. Every method is synchronized: chunk data may be read and written off the server thread by
 * async chunk mods.
 */
public final class PendingGeneratedLocks
{
	/** Most waiting decisions one chunk keeps; beyond this a new one is refused and reported. */
	public static final int MAX_RECORDS = 64;
	public static final int VERSION = 1;

	private static final String KEY_VERSION = "V", KEY_FINALIZE = "Finalize", KEY_RECORDS = "Records";

	private boolean finalizationPending;
	private final List<PendingGeneratedLock> records = new ArrayList<>();

	/** The chunk's bookkeeping, attaching an empty one if it has none yet. Server side only. */
	public static PendingGeneratedLocks get(ChunkAccess chunk)
	{
		return chunk.getData(LocksAttachments.PENDING_GENERATED_LOCKS.get());
	}

	/** The chunk's bookkeeping only if it already has one, so a read never attaches anything. */
	@Nullable
	public static PendingGeneratedLocks getExisting(ChunkAccess chunk)
	{
		return chunk.getExistingDataOrNull(LocksAttachments.PENDING_GENERATED_LOCKS.get());
	}

	public synchronized boolean isFinalizationPending()
	{
		return this.finalizationPending;
	}

	public synchronized void markFinalizationPending()
	{
		this.finalizationPending = true;
	}

	public synchronized void clearFinalizationPending()
	{
		this.finalizationPending = false;
	}

	public synchronized boolean isEmpty()
	{
		return this.records.isEmpty();
	}

	public synchronized List<PendingGeneratedLock> snapshot()
	{
		return List.copyOf(this.records);
	}

	/** Adds a waiting decision. False when the chunk is full or a decision for the same anchor is already waiting. */
	public synchronized boolean add(PendingGeneratedLock record)
	{
		if(this.records.size() >= MAX_RECORDS)
			return false;
		for(PendingGeneratedLock existing : this.records)
			if(existing.anchor().equals(record.anchor()))
				return false;
		this.records.add(record);
		return true;
	}

	public synchronized boolean remove(PendingGeneratedLock record)
	{
		return this.records.remove(record);
	}

	public synchronized boolean isBlank()
	{
		return !this.finalizationPending && this.records.isEmpty();
	}

	public synchronized CompoundTag save()
	{
		CompoundTag nbt = new CompoundTag();
		nbt.putInt(KEY_VERSION, VERSION);
		if(this.finalizationPending)
			nbt.putBoolean(KEY_FINALIZE, true);
		ListTag list = new ListTag();
		for(PendingGeneratedLock record : this.records)
			list.add(record.toNbt());
		if(!list.isEmpty())
			nbt.put(KEY_RECORDS, list);
		return nbt;
	}

	public synchronized void load(CompoundTag nbt)
	{
		this.finalizationPending = nbt.getBoolean(KEY_FINALIZE);
		this.records.clear();
		ListTag list = nbt.getList(KEY_RECORDS, Tag.TAG_COMPOUND);
		for(int i = 0; i < list.size() && this.records.size() < MAX_RECORDS; ++i)
		{
			PendingGeneratedLock record = PendingGeneratedLock.fromNbt(list.getCompound(i));
			if(record != null)
				this.records.add(record);
		}
	}

	public static final IAttachmentSerializer<CompoundTag, PendingGeneratedLocks> SERIALIZER = new IAttachmentSerializer<CompoundTag, PendingGeneratedLocks>()
	{
		@Override
		public PendingGeneratedLocks read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider provider)
		{
			PendingGeneratedLocks data = new PendingGeneratedLocks();
			data.load(tag);
			return data;
		}

		@Override
		@Nullable
		public CompoundTag write(PendingGeneratedLocks attachment, HolderLookup.Provider provider)
		{
			// Nothing to resume and nothing waiting: write no data at all.
			return attachment.isBlank() ? null : attachment.save();
		}
	};
}
