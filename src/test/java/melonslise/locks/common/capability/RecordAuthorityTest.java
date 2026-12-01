package melonslise.locks.common.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.common.capability.RecordAuthority.Tombstones;
import melonslise.locks.common.capability.RecordAuthority.Verdict;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;

/**
 * The rules that keep a lock spanning several chunks consistent whatever order its chunks load in after a restart, and
 * that keep a deleted or moved record from coming back from a chunk that was not loaded when it changed.
 */
public class RecordAuthorityTest
{
	private static final long A = ChunkPos.asLong(0, 0), B = ChunkPos.asLong(1, 0), C = ChunkPos.asLong(-1, 5);

	@Test
	void aStaleCopyNeverOverwritesNewerStoredState()
	{
		assertEquals(Verdict.USE_STORED, RecordAuthority.judge(true, 5L, 3L, true, false));
		assertEquals(Verdict.USE_STORED, RecordAuthority.judge(true, 5L, 5L, true, false), "equal revisions: the authority stays");
	}

	@Test
	void aNewerCopyWinsOnlyWhenTheAuthorityItselfIsBehind()
	{
		// Possible only when the authority file's own save was lost; the newest data is never thrown away.
		assertEquals(Verdict.USE_COPY, RecordAuthority.judge(true, 2L, 9L, true, false));
	}

	@Test
	void withoutAnAuthorityTheCopyIsUsed()
	{
		assertEquals(Verdict.USE_COPY, RecordAuthority.judge(false, 0L, 0L, false, false), "single-chunk records and pre-1.8.2 saves");
	}

	@Test
	void deletedRecordsNeverComeBack()
	{
		assertEquals(Verdict.DROP_DELETED, RecordAuthority.judge(false, 0L, 99L, false, true));
		assertEquals(Verdict.DROP_DELETED, RecordAuthority.judge(true, 1L, 99L, true, true));
	}

	@Test
	void aCopyLeftInAChunkTheRecordNoLongerTouchesIsDropped()
	{
		assertEquals(Verdict.DROP_OUTSIDE, RecordAuthority.judge(true, 4L, 4L, false, false), "a moved door binding's old chunk");
	}

	private static LongSet chunks(long... keys)
	{
		return new LongOpenHashSet(keys);
	}

	@Test
	void tombstonesWaitForEveryChunkToBeSavedWithoutTheRecord()
	{
		Tombstones t = new Tombstones();
		t.add(7, 12L, chunks(A, B));
		assertTrue(t.isDeleted(7));
		assertFalse(t.confirmSaved(A, id -> id == 7), "a save that still holds the record changes nothing");
		assertTrue(t.isDeleted(7));
		assertTrue(t.confirmSaved(A, id -> false));
		assertTrue(t.isDeleted(7), "chunk B may still hold a stale copy on disk");
		assertTrue(t.confirmSaved(B, id -> false));
		assertFalse(t.isDeleted(7), "every chunk saved clean: the tombstone is no longer needed");
	}

	@Test
	void unrelatedChunkSavesDoNotSatisfyATombstone()
	{
		Tombstones t = new Tombstones();
		t.add(3, 1L, chunks(A));
		assertFalse(t.confirmSaved(C, id -> false));
		assertTrue(t.isDeleted(3));
	}

	@Test
	void anExplicitRestoreForgetsTheTombstone()
	{
		Tombstones t = new Tombstones();
		t.add(3, 1L, chunks(A));
		t.forget(3);
		assertFalse(t.isDeleted(3));
	}

	@Test
	void repeatedDeletionKeepsEveryPendingChunk()
	{
		Tombstones t = new Tombstones();
		t.add(5, 1L, chunks(A));
		t.add(5, 2L, chunks(B));
		assertTrue(t.confirmSaved(A, id -> false));
		assertTrue(t.isDeleted(5), "chunk B from the second footprint is still pending");
	}

	@Test
	void tombstonesSurviveASaveAndLoad()
	{
		Tombstones t = new Tombstones();
		t.add(11, 4L, chunks(A, C));
		t.add(12, 6L, chunks(B));
		ListTag saved = t.save();
		Tombstones loaded = new Tombstones();
		loaded.load(saved);
		assertTrue(loaded.isDeleted(11));
		assertTrue(loaded.isDeleted(12));
		assertEquals(2, loaded.size());
		loaded.confirmSaved(C, id -> false);
		loaded.confirmSaved(A, id -> false);
		assertFalse(loaded.isDeleted(11));
	}
}
