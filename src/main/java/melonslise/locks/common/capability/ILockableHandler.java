package melonslise.locks.common.capability;

import java.util.List;
import java.util.Observer;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.util.Lockable;
import net.minecraft.nbt.IntTag;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.util.INBTSerializable;

public interface ILockableHandler extends INBTSerializable<IntTag>, Observer
{
	int nextId();

	void initIds();

	Int2ObjectMap<Lockable> getLoaded();

	List<Lockable> snapshotLoaded();

	Int2ObjectMap<Lockable> getInChunk(BlockPos pos);

	/** Adds a record within 'Max Lockable Volume' (a door binding is bounded by its member limit instead). */
	boolean add(Lockable lkb);

	/** Adds a record whose validated target allows a different plain-cuboid volume (a whole Create vault). */
	boolean add(Lockable lkb, int maxVolume);

	void addDirect(Lockable lkb);

	/** Removes a record without loading any chunk; see LockableHandler#remove. */
	boolean remove(int id);

	/** Moves a record to new door geometry, keeping its identity; see LockableHandler#updateGeometry. */
	boolean updateGeometry(Lockable lkb, @Nullable DoorBinding binding);

	void registerChunkStorage(LevelChunk chunk, ILockableStorage storage, boolean sync);

	void unregisterChunkStorage(int chX, int chZ, List<Lockable> present);

	void markDirty(Lockable lkb);

	/** A durable change that notifies no observer (a reroll, a removal policy): new revision, persisted, synced. */
	void markChanged(Lockable lkb);

	/** The dimension's authority for multi-chunk records; null on the client. */
	@Nullable
	LockRecordStore store();
}
