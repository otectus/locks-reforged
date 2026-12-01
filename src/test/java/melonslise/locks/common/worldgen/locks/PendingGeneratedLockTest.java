package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.storage.PendingGeneratedLocks;
import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * Decisions that wait for a neighbouring chunk, and the per-chunk bookkeeping that saves them: versioned, tolerant of
 * damaged data, and separate from the lock storage format.
 */
public class PendingGeneratedLockTest
{
	// A double chest crossing the x = 15 / 16 chunk border.
	private static final BlockPos LEFT = new BlockPos(15, 64, 3);
	private static final Cuboid6i PAIR = new Cuboid6i(LEFT, LEFT.east());

	private static PendingGeneratedLock record(BlockPos anchor)
	{
		return new PendingGeneratedLock(anchor, new Cuboid6i(anchor, anchor.east()), GenerationOrigin.NEW_CHUNK_FINALIZATION, "minecraft:chests/simple_dungeon",
			"locks:iron_lock", 1200L);
	}

	@Test
	void roundTripsThroughNbt()
	{
		PendingGeneratedLock original = record(LEFT);
		assertEquals(original, PendingGeneratedLock.fromNbt(original.toNbt()));
		PendingGeneratedLock prefilled = new PendingGeneratedLock(LEFT, PAIR, GenerationOrigin.WORLDGEN_FEATURE, null, "locks:wood_lock", 0L);
		assertEquals(prefilled, PendingGeneratedLock.fromNbt(prefilled.toNbt()), "no loot table round-trips as no loot table");
	}

	@Test
	void knowsWhichChunksItWaitsFor()
	{
		PendingGeneratedLock r = record(LEFT);
		assertTrue(r.touchesChunk(0, 0));
		assertTrue(r.touchesChunk(1, 0), "the far half's chunk");
		assertFalse(r.touchesChunk(-1, 0));
		assertFalse(r.touchesChunk(0, 1));
	}

	@Test
	void damagedOrNewerRecordsAreSkipped()
	{
		CompoundTag newer = record(LEFT).toNbt();
		newer.putInt("V", PendingGeneratedLock.VERSION + 1);
		assertNull(PendingGeneratedLock.fromNbt(newer), "a newer schema is skipped, not misread");
		CompoundTag noVersion = record(LEFT).toNbt();
		noVersion.remove("V");
		assertNull(PendingGeneratedLock.fromNbt(noVersion));
		CompoundTag noLock = record(LEFT).toNbt();
		noLock.remove("Lock");
		assertNull(PendingGeneratedLock.fromNbt(noLock));
		CompoundTag outside = record(LEFT).toNbt();
		outside.putInt("X", 500);
		assertNull(PendingGeneratedLock.fromNbt(outside), "the anchor must lie in the footprint");
		CompoundTag badOrigin = record(LEFT).toNbt();
		badOrigin.putString("Origin", "something_else");
		assertEquals(GenerationOrigin.NEW_CHUNK_FINALIZATION, PendingGeneratedLock.fromNbt(badOrigin).origin());
	}

	@Test
	void chunkBookkeepingSavesOnlyWhatIsPending()
	{
		// NeoForge: the attachment serializer writes nothing at all for a chunk with nothing pending.
		PendingGeneratedLocks fresh = new PendingGeneratedLocks();
		assertNull(PendingGeneratedLocks.SERIALIZER.write(fresh, null), "a chunk with nothing pending adds no data");
		fresh.markFinalizationPending();
		assertTrue(fresh.add(record(LEFT)));
		assertFalse(fresh.add(record(LEFT)), "one waiting decision per container");
		PendingGeneratedLocks loaded = PendingGeneratedLocks.SERIALIZER.read(null, PendingGeneratedLocks.SERIALIZER.write(fresh, null), null);
		assertTrue(loaded.isFinalizationPending(), "a pass that did not run yet resumes after a reload");
		assertEquals(fresh.snapshot(), loaded.snapshot());
		loaded.clearFinalizationPending();
		assertTrue(loaded.remove(record(LEFT)));
		assertNull(PendingGeneratedLocks.SERIALIZER.write(loaded, null));
	}

	@Test
	void chunkBookkeepingIsBoundedAndTolerant()
	{
		PendingGeneratedLocks pending = new PendingGeneratedLocks();
		for(int i = 0; i < PendingGeneratedLocks.MAX_RECORDS; ++i)
			assertTrue(pending.add(record(new BlockPos(i * 2, 70, 0))));
		assertFalse(pending.add(record(new BlockPos(999, 70, 0))), "full: refused and reported, never unbounded");
		CompoundTag damaged = new CompoundTag();
		damaged.putInt("V", 1);
		ListTag list = new ListTag();
		list.add(new CompoundTag());
		list.add(record(LEFT).toNbt());
		damaged.put("Records", list);
		PendingGeneratedLocks loaded = new PendingGeneratedLocks();
		loaded.load(damaged);
		assertEquals(1, loaded.snapshot().size(), "a damaged record is dropped, the rest survive");
		assertFalse(loaded.isFinalizationPending());
	}
}
