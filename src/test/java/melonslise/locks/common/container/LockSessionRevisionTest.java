package melonslise.locks.common.container;

import melonslise.locks.common.key.Credential;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockRevision;

/**
 * An administrative reset must take effect against a player mid-attempt. Identity, lock state and pins cannot see an
 * in-place reset that leaves the record the same object, still locked, with the same combination — only the record's
 * session revision can. These tests pin that down. Pure values plus a server-side Lock, no Bootstrap.
 */
public class LockSessionRevisionTest
{
	private static byte[] pins(Lock lock)
	{
		byte[] out = new byte[lock.getLength()];
		for(int i = 0; i < out.length; ++i)
			out[i] = (byte) lock.getPin(i);
		return out;
	}

	@Test
	void sameRevisionAndEpochIsTheSameSession()
	{
		assertTrue(LockPickingPolicy.isSameSession(3, 3, 1, 1));
	}

	@Test
	void resetThatKeepsLockAndCombinationStillRejectsPreResetAttempts()
	{
		Lock lock = Lock.generate(new Credential.Legacy(42), 6, true, new Random(9L));
		LockRevision revision = new LockRevision();
		int opened = revision.current();
		byte[] before = pins(lock);

		// "/locks relock <pos> keep" on an already-locked record: nothing visible changes...
		lock.setLocked(true);
		revision.bump();

		assertTrue(lock.isLocked());
		assertArrayEquals(before, pins(lock), "keep must not change the combination");
		// ...but the session opened before it is over.
		assertFalse(LockPickingPolicy.isSameSession(opened, revision.current(), 0, 0));
	}

	@Test
	void sessionOpenedAfterTheResetIsValid()
	{
		LockRevision revision = new LockRevision();
		revision.bump();
		int opened = revision.current();
		assertTrue(LockPickingPolicy.isSameSession(opened, revision.current(), 0, 0));
	}

	@Test
	void enchantmentPolicyChangeEndsTheSession()
	{
		assertFalse(LockPickingPolicy.isSameSession(0, 0, 4, 5), "cached enchantment levels must not outlive a policy change");
	}

	@Test
	void everyBumpIsDistinct()
	{
		LockRevision revision = new LockRevision();
		int a = revision.bump(), b = revision.bump(), c = revision.bump();
		assertTrue(a != b && b != c && a != c);
	}
}
