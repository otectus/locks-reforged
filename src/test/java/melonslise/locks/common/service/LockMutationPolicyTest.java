package melonslise.locks.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.service.LockMutationPolicy.EnsureVerdict;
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
	private static final Outcome DOOR_WOULD_NOT_CLOSE = new Outcome(false, false, 0);

	@Test
	void relockResultCountsEveryRecordNowLockedIncludingAlreadyLockedOnes()
	{
		List<Outcome> mixed = List.of(WAS_OPEN, ALREADY_LOCKED, LOCKED_BUT_DOOR_OPEN, WAS_OPEN);
		assertEquals(4, LockMutationPolicy.matched(Operation.RELOCK_KEEP, mixed), "already locked is the requested state, not a failure");
		assertEquals(4, LockMutationPolicy.matched(Operation.RELOCK_KEEP, mixed), "a retried reset returns the same number");
		assertEquals(1, LockMutationPolicy.matched(Operation.RELOCK_KEEP, List.of(WAS_OPEN, DOOR_WOULD_NOT_CLOSE)), "a lock left open is not counted");
		assertEquals(0, LockMutationPolicy.matched(Operation.RELOCK_KEEP, List.of()));
	}

	@Test
	void changedCountsOnlyRealChanges()
	{
		assertTrue(LockMutationPolicy.changed(Operation.RELOCK_KEEP, WAS_OPEN));
		assertFalse(LockMutationPolicy.changed(Operation.RELOCK_KEEP, ALREADY_LOCKED), "a redundant relock is a no-op, not a change");
		assertTrue(LockMutationPolicy.changed(Operation.RELOCK_KEEP, LOCKED_BUT_DOOR_OPEN), "closing an open door is a change");
		assertEquals(3, LockMutationPolicy.changed(Operation.RELOCK_KEEP, List.of(WAS_OPEN, ALREADY_LOCKED, LOCKED_BUT_DOOR_OPEN, WAS_OPEN)));
	}

	@Test
	void rerollChangesEveryProcessedResetIncludingOnePin()
	{
		assertTrue(LockMutationPolicy.changed(Operation.RELOCK_REROLL, ALREADY_LOCKED), "the combination changed even though the flag did not");
		assertTrue(LockMutationPolicy.changed(Operation.RELOCK_REROLL, WAS_OPEN));
		// A one-pin lock keeps its only permutation, and is still a processed reset.
		assertEquals(3, LockMutationPolicy.changed(Operation.RELOCK_REROLL, List.of(ALREADY_LOCKED, WAS_OPEN, ALREADY_LOCKED)));
		assertEquals(3, LockMutationPolicy.matched(Operation.RELOCK_REROLL, List.of(ALREADY_LOCKED, WAS_OPEN, ALREADY_LOCKED)));
	}

	@Test
	void unlockResultCountsRecordsNowOpen()
	{
		Outcome opened = new Outcome(true, false, 0), alreadyOpen = new Outcome(false, false, 0);
		assertTrue(LockMutationPolicy.changed(Operation.UNLOCK, opened));
		assertFalse(LockMutationPolicy.changed(Operation.UNLOCK, alreadyOpen));
		assertEquals(2, LockMutationPolicy.matched(Operation.UNLOCK, List.of(opened, alreadyOpen)), "idempotent: an open lock is in the requested state");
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
	void queriesCountDistinctRecords()
	{
		List<Boolean> mixed = List.of(true, false, true);
		assertEquals(2, LockMutationPolicy.query(Query.LOCKED, mixed));
		assertEquals(1, LockMutationPolicy.query(Query.UNLOCKED, mixed));
		assertEquals(3, LockMutationPolicy.query(Query.PRESENT, mixed));
		assertEquals(3, LockMutationPolicy.query(Query.COUNT, mixed), "count stays an alias of present");
		assertEquals(1, LockMutationPolicy.query(Query.EXISTS, mixed), "exists stays a 0/1 answer");
	}

	@Test
	void absenceIsAnOrdinaryZeroNotAnUnlockedLock()
	{
		for(Query query : Query.values())
			assertEquals(0, LockMutationPolicy.query(query, List.of()), query.name());
	}

	@Test
	void ensureReusesOnlyCompatibleLocksAndNeverReplacesOthers()
	{
		assertEquals(EnsureVerdict.CREATE, LockMutationPolicy.ensure(List.of(), "locks:iron_lock"));
		assertEquals(EnsureVerdict.REUSE, LockMutationPolicy.ensure(List.of("locks:iron_lock"), "locks:iron_lock"));
		assertEquals(EnsureVerdict.REUSE, LockMutationPolicy.ensure(List.of("locks:iron_lock", "locks:iron_lock"), "locks:iron_lock"));
		assertEquals(EnsureVerdict.CONFLICT, LockMutationPolicy.ensure(List.of("locks:diamond_lock"), "locks:iron_lock"), "a different tier is reported, never upgraded");
		assertEquals(EnsureVerdict.CONFLICT, LockMutationPolicy.ensure(List.of("locks:iron_lock", "locks:gold_lock"), "locks:iron_lock"));
		assertTrue(LockMutationPolicy.ensureCreates(0));
		assertFalse(LockMutationPolicy.ensureCreates(1), "an existing lock always wins");
	}
}
