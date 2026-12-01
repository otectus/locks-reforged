package melonslise.locks.common.capability;

import java.util.ArrayList;
import java.util.List;

import melonslise.locks.Locks;
import melonslise.locks.common.worldgen.locks.PendingGeneratedLock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.util.INBTSerializable;

/**
 * Per-chunk generated-lock bookkeeping, saved with the chunk as its own capability so the existing lock storage format
 * is untouched. It holds two things:
 * <ul>
 * <li><b>finalization pending</b>: set the moment a freshly generated chunk loads, cleared once the new-chunk pass has
 * run. If the chunk unloads first, the flag is saved with it and the pass resumes on its next load, so an eligible
 * container is never silently dropped. It is the only way an already generated chunk is ever scanned automatically;</li>
 * <li><b>waiting decisions</b> ({@link PendingGeneratedLock}): locks that were decided but cross into a chunk that was
 * not loaded yet.</li>
 * </ul>
 * Older builds ignore the capability and drop it on their next save. Every method is synchronized: chunk data may be
 * read and written off the server thread by async chunk mods.
 */
public final class PendingGeneratedLocks implements INBTSerializable<CompoundTag>
{
	public static final ResourceLocation ID = new ResourceLocation(Locks.ID, "pending_generated_locks");
	/** Most waiting decisions one chunk keeps; beyond this a new one is refused and reported. */
	public static final int MAX_RECORDS = 64;
	public static final int VERSION = 1;

	private static final String KEY_VERSION = "V", KEY_FINALIZE = "Finalize", KEY_RECORDS = "Records";

	private boolean finalizationPending;
	private final List<PendingGeneratedLock> records = new ArrayList<>();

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

	@Override
	public synchronized CompoundTag serializeNBT()
	{
		CompoundTag nbt = new CompoundTag();
		if(!this.finalizationPending && this.records.isEmpty())
			return nbt;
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

	@Override
	public synchronized void deserializeNBT(CompoundTag nbt)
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
}
