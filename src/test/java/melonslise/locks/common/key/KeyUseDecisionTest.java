package melonslise.locks.common.key;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.key.KeyUseDecision.Actor;
import melonslise.locks.common.key.KeyUseDecision.Outcome;
import melonslise.locks.common.key.KeyUseDecision.RecordFact;

/**
 * One key gesture, one decision: the records it opens all end in the same state, whatever order they are found in,
 * however often they are seen, and records it does not open keep blocking.
 */
public class KeyUseDecisionTest
{
	private static final Credential A = new Credential.Legacy(1), B = new Credential.Legacy(2), M = new Credential.Modern(UUID.randomUUID());

	@Test
	void mixedOpenAndClosedRecordsConvergeOnUnlocked()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(3, false, A), new RecordFact(1, true, A), new RecordFact(2, false, A)), Actor.of(List.of(A)));
		assertTrue(outcome.unlock(), "any locked authorized record means the whole set unlocks");
		assertEquals(List.of(1, 2, 3), outcome.authorized());
	}

	@Test
	void allOpenRecordsLockTogether()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(5, false, A), new RecordFact(4, false, A)), Actor.of(List.of(A)));
		assertFalse(outcome.unlock());
		assertEquals(List.of(4, 5), outcome.authorized());
	}

	@Test
	void orderNeverChangesTheDecision()
	{
		List<RecordFact> facts = new ArrayList<>(List.of(new RecordFact(1, true, A), new RecordFact(2, false, A), new RecordFact(3, true, B), new RecordFact(4, false, M)));
		Outcome first = KeyUseDecision.decide(facts, Actor.of(List.of(A, M)));
		Random rng = new Random(11L);
		for(int i = 0; i < 50; ++i)
		{
			Collections.shuffle(facts, rng);
			assertEquals(first, KeyUseDecision.decide(facts, Actor.of(List.of(M, A))));
		}
	}

	@Test
	void aRecordSeenTwiceIsDecidedOnce()
	{
		// A double chest on a chunk border is indexed by both chunks; two equal keys on a ring present one credential.
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(9, true, A), new RecordFact(9, true, A)), Actor.of(List.of(A, A)));
		assertEquals(List.of(9), outcome.authorized());
	}

	@Test
	void unmatchedLocksStayEffective()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(1, true, A), new RecordFact(2, true, B)), Actor.of(List.of(A)));
		assertEquals(List.of(1), outcome.authorized(), "a key never acts on someone else's lock");
		assertTrue(outcome.unlock());
		assertTrue(outcome.stillBlocked(), "the other lock still denies access after this key opened its own");
	}

	@Test
	void anOpenAuthorizedRecordLocksEvenBesideAForeignLockedOne()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(1, false, A), new RecordFact(2, true, B)), Actor.of(List.of(A)));
		assertFalse(outcome.unlock(), "none of the key's own records is locked, so it locks them");
		assertTrue(outcome.stillBlocked());
	}

	@Test
	void noMatchMeansNoAction()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(1, true, B)), Actor.of(List.of(A)));
		assertFalse(outcome.acts());
		assertFalse(KeyUseDecision.decide(List.of(), Actor.of(List.of(A))).acts());
	}

	@Test
	void legacyAndModernCredentialsNeverStandInForEachOther()
	{
		Credential modernFive = new Credential.Modern(new UUID(0L, 5L));
		assertFalse(KeyUseDecision.decide(List.of(new RecordFact(1, true, modernFive)), Actor.of(List.of(new Credential.Legacy(5)))).acts());
		assertFalse(KeyUseDecision.decide(List.of(new RecordFact(1, true, new Credential.Legacy(5))), Actor.of(List.of(modernFive))).acts());
	}

	@Test
	void theMasterKeyOpensEverythingExplicitly()
	{
		Outcome outcome = KeyUseDecision.decide(List.of(new RecordFact(2, false, A), new RecordFact(1, true, B)), Actor.master());
		assertEquals(List.of(1, 2), outcome.authorized());
		assertTrue(outcome.unlock());
		assertFalse(outcome.stillBlocked());
		assertTrue(Actor.master().opens(M));
		assertFalse(Actor.of(Set.of()).opens(M));
	}
}
