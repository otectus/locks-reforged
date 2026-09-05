package melonslise.locks.common.storage;

import melonslise.locks.Locks;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

/*
 * Per-level persistent storage for the lockable id counter.
 *
 * The LockableHandler is a runtime-only side-table entry (LocksLevelServices), never written to disk. Previously this
 * meant the id counter reset to 0 on every server restart, so newly placed locks reused ids belonging to already-saved
 * (but unloaded) locks. When the old chunk reloaded, the by-id merge made the old lock adopt the new lock's
 * object/position and visually vanish. Persisting the counter here keeps lock ids globally unique across restarts.
 */
public class LocksSavedData extends SavedData
{
	// Unchanged from 1.20.1 so existing worlds' data/locks_lockables.dat is still found.
	public static final String NAME = Locks.ID + "_lockables";
	private static final String KEY_LAST_ID = "LastId";

	public static final SavedData.Factory<LocksSavedData> FACTORY = new SavedData.Factory<>(LocksSavedData::new, LocksSavedData::load, null);

	private int lastId;

	public LocksSavedData() {}

	public static LocksSavedData load(CompoundTag nbt, HolderLookup.Provider provider)
	{
		LocksSavedData data = new LocksSavedData();
		// Absent on a legacy world that predates the counter: lastId stays 0 and LockableHandler derives the
		// high-water mark lazily from the ids of the lockables it loads (advanceLastId).
		data.lastId = nbt.getInt(KEY_LAST_ID);
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag nbt, HolderLookup.Provider provider)
	{
		nbt.putInt(KEY_LAST_ID, this.lastId);
		return nbt;
	}

	public int getLastId()
	{
		return this.lastId;
	}

	public void setLastId(int id)
	{
		this.lastId = id;
	}
}
