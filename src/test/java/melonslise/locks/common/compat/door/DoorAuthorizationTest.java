package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.door.DoorAuthorization.Actor;
import melonslise.locks.common.compat.door.DoorAuthorization.LockFact;
import melonslise.locks.common.compat.door.DoorAuthorization.Request;

/**
 * The authorization rule shared by every door entry point: every affected lock is evaluated, Awareness only ever
 * helps a verified player with their own lock, and automation never inherits anyone's rights.
 */
public class DoorAuthorizationTest
{
	private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

	@Test
	void anOpenLockNeverBlocksAndAClosedOneVetoesOpening()
	{
		assertTrue(DoorAuthorization.decide(Request.OPEN, List.of(new LockFact(1, false, null)), Actor.AUTOMATION).allowed());
		DoorAuthorization.Decision denied = DoorAuthorization.decide(Request.OPEN, List.of(new LockFact(7, true, null)), Actor.verifiedPlayer(OWNER));
		assertFalse(denied.allowed());
		assertEquals(7, denied.deniedBy());
	}

	@Test
	void closingIsAlwaysAllowed()
	{
		assertTrue(DoorAuthorization.decide(Request.CLOSE, List.of(new LockFact(1, true, null)), Actor.AUTOMATION).allowed());
	}

	@Test
	void anOwnerOpensTheirOwnAwarenessLockButNotSomeoneElsesBesideIt()
	{
		LockFact own = new LockFact(1, true, OWNER);
		assertTrue(DoorAuthorization.decide(Request.OPEN, List.of(own), Actor.verifiedPlayer(OWNER)).allowed());
		LockFact foreign = new LockFact(2, true, OTHER);
		DoorAuthorization.Decision both = DoorAuthorization.decide(Request.OPEN, List.of(own, foreign), Actor.verifiedPlayer(OWNER));
		assertFalse(both.allowed(), "one owner-authorized record must not hide another locked record");
		assertEquals(2, both.deniedBy());
		LockFact plain = new LockFact(3, true, null);
		assertFalse(DoorAuthorization.decide(Request.OPEN, List.of(own, plain), Actor.verifiedPlayer(OWNER)).allowed());
	}

	@Test
	void automationAndUnverifiedPlayersNeverUseAwareness()
	{
		LockFact own = new LockFact(1, true, OWNER);
		assertFalse(DoorAuthorization.decide(Request.OPEN, List.of(own), Actor.AUTOMATION).allowed(), "redstone the owner built is still automation");
		assertFalse(DoorAuthorization.decide(Request.OPEN, List.of(own), new Actor(OWNER, false)).allowed(), "a remembered or remote player is not verified");
		assertFalse(DoorAuthorization.decide(Request.OPEN, List.of(own), Actor.verifiedPlayer(OTHER)).allowed());
	}

	@Test
	void structuralChangesNeedEveryLockOpenEvenForTheOwner()
	{
		assertFalse(DoorAuthorization.decide(Request.MODIFY, List.of(new LockFact(1, true, OWNER)), Actor.verifiedPlayer(OWNER)).allowed());
		assertTrue(DoorAuthorization.decide(Request.MODIFY, List.of(new LockFact(1, false, OWNER)), Actor.verifiedPlayer(OWNER)).allowed());
	}

	@Test
	void recordsAreDeduplicatedAndReportedInIdOrder()
	{
		LockFact a = new LockFact(9, true, null), b = new LockFact(4, true, null), aAgain = new LockFact(9, true, null);
		DoorAuthorization.Decision d = DoorAuthorization.decide(Request.OPEN, List.of(a, b, aAgain), Actor.AUTOMATION);
		assertEquals(4, d.deniedBy(), "the lowest locked record id is reported, whatever the discovery order");
	}
}
