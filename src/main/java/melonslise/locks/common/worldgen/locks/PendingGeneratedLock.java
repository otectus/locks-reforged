package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * A generated lock that was decided but could not be committed yet, because part of its container lies in a chunk that
 * is not loaded (the far half of a double chest across a chunk border). Persisted on the chunk holding the canonical
 * half, and replayed only when every chunk of the footprint is loaded. Replay revalidates the container first, so a
 * chest that was removed, replaced, opened or looted meanwhile never receives a surprise lock.
 *
 * @param anchor    the canonical (owning) position
 * @param footprint every block the lock will cover
 * @param lootTable the canonical half's unresolved loot table when staged, or null for a prefilled container; replay
 *                  requires the same table to still be unresolved
 * @param lockItem  the lock item already chosen, so a restart or a config change never rerolls the decision
 * @param stagedAt  game time when staged, for diagnostics
 */
public record PendingGeneratedLock(BlockPos anchor, Cuboid6i footprint, GenerationOrigin origin, @Nullable String lootTable, String lockItem, long stagedAt)
{
	/** Schema of one record. A newer schema is skipped rather than misread. */
	public static final int VERSION = 1;

	private static final String KEY_VERSION = "V", KEY_X = "X", KEY_Y = "Y", KEY_Z = "Z", KEY_BB = "Bb", KEY_ORIGIN = "Origin",
		KEY_LOOT_TABLE = "LootTable", KEY_LOCK = "Lock", KEY_STAGED = "Staged";

	public PendingGeneratedLock
	{
		anchor = anchor.immutable();
	}

	/** Whether the footprint reaches into a chunk column. */
	public boolean touchesChunk(int cx, int cz)
	{
		// getContainedChunks is true when the predicate holds for no chunk.
		return !this.footprint.getContainedChunks((x, z) -> x == cx && z == cz);
	}

	public CompoundTag toNbt()
	{
		CompoundTag nbt = new CompoundTag();
		nbt.putInt(KEY_VERSION, VERSION);
		nbt.putInt(KEY_X, this.anchor.getX());
		nbt.putInt(KEY_Y, this.anchor.getY());
		nbt.putInt(KEY_Z, this.anchor.getZ());
		nbt.put(KEY_BB, Cuboid6i.toNbt(this.footprint));
		nbt.putString(KEY_ORIGIN, this.origin.id);
		if(this.lootTable != null)
			nbt.putString(KEY_LOOT_TABLE, this.lootTable);
		nbt.putString(KEY_LOCK, this.lockItem);
		nbt.putLong(KEY_STAGED, this.stagedAt);
		return nbt;
	}

	/** The record, or null for one that is malformed or from a newer schema. */
	@Nullable
	public static PendingGeneratedLock fromNbt(CompoundTag nbt)
	{
		if(!nbt.contains(KEY_VERSION, Tag.TAG_INT) || nbt.getInt(KEY_VERSION) < 1 || nbt.getInt(KEY_VERSION) > VERSION)
			return null;
		if(!nbt.contains(KEY_BB, Tag.TAG_COMPOUND) || !nbt.contains(KEY_LOCK, Tag.TAG_STRING))
			return null;
		Cuboid6i footprint = Cuboid6i.fromNbt(nbt.getCompound(KEY_BB));
		String lock = LootIds.qualify(nbt.getString(KEY_LOCK));
		BlockPos anchor = new BlockPos(nbt.getInt(KEY_X), nbt.getInt(KEY_Y), nbt.getInt(KEY_Z));
		if(lock == null || footprint.volume() <= 0 || !footprint.intersects(anchor))
			return null;
		String table = nbt.contains(KEY_LOOT_TABLE, Tag.TAG_STRING) ? LootIds.qualify(nbt.getString(KEY_LOOT_TABLE)) : null;
		return new PendingGeneratedLock(anchor, footprint, GenerationOrigin.byId(nbt.getString(KEY_ORIGIN)), table, lock, nbt.getLong(KEY_STAGED));
	}
}
