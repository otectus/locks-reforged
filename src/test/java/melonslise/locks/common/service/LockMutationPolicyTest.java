package melonslise.locks.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.service.LockMutationPolicy.Operation;
import melonslise.locks.common.service.LockMutationPolicy.Outcome;
import melonslise.locks.common.service.LockMutationPolicy.Query;

/**
 * The integer results datapacks read through {@code execute store result}. A miscount here silently breaks every
 * arena scoreboard built on these commands. Pure values, no Bootstrap.
 */
public class LockMutationPolicyTest
{
	private static final Outcome WAS_OPEN = new Outcome(false, true, 0);
	private static final Outcome ALREADY_LOCKED = new Outcome(true, true, 0);
	private static final Outcome LOCKED_BUT_DOOR_OPEN = new Outcome(true, true, 1);

	@Test
	void relockKeepCountsOnlyRealChanges()
	{
		assertTrue(LockMutationPolicy.counts(Operation.RELOCK_KEEP, WAS_OPEN));
		assertFalse(LockMutationPolicy.counts(Operation.RELOCK_KEEP, ALREADY_LOCKED), "a redundant relock is a no-op, not a change");
		assertTrue(LockMutationPolicy.counts(Operation.RELOCK_KEEP, LOCKED_BUT_DOOR_OPEN), "closing an open door is a change");
	}

	@Test
	void rerollCountsEveryProcessedResetIncludingOnePin()
	{
		assertTrue(LockMutationPolicy.counts(Operation.RELOCK_REROLL, ALREADY_LOCKED), "the combination changed even though the flag did not");
		assertTrue(LockMutationPolicy.counts(Operation.RELOCK_REROLL, WAS_OPEN));
		// A one-pin lock keeps its only permutation, and is still a processed reset.
		assertEquals(3, LockMutationPolicy.total(Operation.RELOCK_REROLL, List.of(ALREADY_LOCKED, WAS_OPEN, ALREADY_LOCKED)));
	}

	@Test
	void unlockCountsOnlyLockedRecords()
	{
		assertTrue(LockMutationPolicy.counts(Operation.UNLOCK, new Outcome(true, false, 0)));
		assertFalse(LockMutationPolicy.counts(Operation.UNLOCK, new Outcome(false, false, 0)));
	}

	@Test
	void mixedGroupsSumPerRecord()
	{
		List<Outcome> mixed = List.of(WAS_OPEN, ALREADY_LOCKED, LOCKED_BUT_DOOR_OPEN, WAS_OPEN);
		assertEquals(3, LockMutationPolicy.total(Operation.RELOCK_KEEP, mixed));
		assertEquals(0, LockMutationPolicy.total(Operation.RELOCK_KEEP, List.of()), "no record is an ordinary zero");
	}

	private record Rec(int recordId, int credential) {}

	@Test
	void deduplicatesByRecordIdentityNotKeyCredential()
	{
		// A double chest is referenced from two chunks: same record twice. Two other locks share one key credential.
		List<Rec> seen = List.of(new Rec(7, 100), new Rec(7, 100), new Rec(8, 555), new Rec(9, 555));
		List<Rec> distinct = LockMutationPolicy.distinctByRecord(seen, Rec::recordId);
		assertEquals(List.of(new Rec(7, 100), new Rec(8, 555), new Rec(9, 555)), distinct,
			"two locks paired to the same key are still two targets");
	}

	@Test
	void absenceIsNotAnUnlockedLock()
	{
		assertEquals(0, LockMutationPolicy.query(Query.EXISTS, List.of()));
		assertEquals(0, LockMutationPolicy.query(Query.LOCKED, List.of()));
		assertEquals(0, LockMutationPolicy.query(Query.UNLOCKED, List.of()), "no record must not read as unlocked");
		assertEquals(0, LockMutationPolicy.query(Query.COUNT, List.of()));
	}

	@Test
	void queryMixedStates()
	{
		List<Boolean> mixed = List.of(true, false);
		assertEquals(1, LockMutationPolicy.query(Query.EXISTS, mixed));
		assertEquals(1, LockMutationPolicy.query(Query.LOCKED, mixed), "any locked record makes it locked");
		assertEquals(0, LockMutationPolicy.query(Query.UNLOCKED, mixed), "unlocked needs every record open");
		assertEquals(2, LockMutationPolicy.query(Query.COUNT, mixed));
		assertEquals(1, LockMutationPolicy.query(Query.UNLOCKED, List.of(false, false)));
	}

	@Test
	void ensureCreatesOnlyWhenNothingCovers()
	{
		assertTrue(LockMutationPolicy.ensureCreates(0));
		assertFalse(LockMutationPolicy.ensureCreates(1), "an existing lock always wins");
	}
}
