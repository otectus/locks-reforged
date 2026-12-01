package melonslise.locks.common.util;

import melonslise.locks.common.key.Credential;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

/**
 * {@code /locks relock ... reroll}: a new server-side combination for an existing record, keeping its key credential
 * and pin count. The result must be a valid permutation, must differ whenever more than one permutation exists (with
 * bounded work), must never alias either array, and must not depend on the public record or key ids. No Bootstrap.
 */
public class LockRerollTest
{
	private static byte[] pins(Lock lock)
	{
		byte[] out = new byte[lock.getLength()];
		for(int i = 0; i < out.length; ++i)
			out[i] = (byte) lock.getPin(i);
		return out;
	}

	@Test
	void rerollAlwaysDiffersWhenMoreThanOnePermutationExists()
	{
		for(int length = 2; length <= LockSecretPolicy.MAX_LENGTH; ++length)
			for(long seed = 0; seed < 200; ++seed)
			{
				byte[] current = LockSecretPolicy.generate(new Random(seed * 31 + length), length);
				byte[] next = LockSecretPolicy.rerollDistinct(new Random(seed), current);
				assertTrue(LockSecretPolicy.isValidPermutation(next, length), "length " + length + " seed " + seed);
				assertFalse(Arrays.equals(current, next), "length " + length + " seed " + seed + " reproduced the old order");
			}
	}

	@Test
	void twoPinLockAlwaysSwaps()
	{
		// Half of all draws reproduce a two-pin order; the bounded fix-up must catch every one of them.
		for(long seed = 0; seed < 500; ++seed)
			assertArrayEquals(new byte[] {1, 0}, LockSecretPolicy.rerollDistinct(new Random(seed), new byte[] {0, 1}));
	}

	@Test
	void onePinLockKeepsItsOnlyPermutation()
	{
		assertArrayEquals(new byte[] {0}, LockSecretPolicy.rerollDistinct(new Random(1L), new byte[] {0}));
	}

	@Test
	void rerollCopiesDefensively()
	{
		byte[] current = {2, 0, 3, 1};
		byte[] snapshot = current.clone();
		byte[] next = LockSecretPolicy.rerollDistinct(new Random(5L), current);
		assertNotSame(current, next);
		assertArrayEquals(snapshot, current, "the input must not be modified");
		next[0] = 9;
		assertArrayEquals(snapshot, current, "the result must not alias the input");
	}

	@Test
	void invalidInputIsRefused()
	{
		assertThrows(IllegalArgumentException.class, () -> LockSecretPolicy.rerollDistinct(new Random(), new byte[] {0, 0}));
		assertThrows(IllegalArgumentException.class, () -> LockSecretPolicy.rerollDistinct(new Random(), new byte[0]));
		assertThrows(IllegalArgumentException.class, () -> LockSecretPolicy.rerollDistinct(new Random(), null));
	}

	@Test
	void lockRerollKeepsCredentialLengthAndState()
	{
		Lock lock = Lock.generate(new Credential.Legacy(1234), 7, true, new Random(3L));
		byte[] before = pins(lock);
		lock.reroll(new Random(77L));
		assertEquals(new Credential.Legacy(1234), lock.credential, "keys must keep fitting");
		assertEquals(7, lock.getLength());
		assertTrue(lock.isLocked());
		assertFalse(Arrays.equals(before, pins(lock)));
		assertTrue(LockSecretPolicy.isValidPermutation(pins(lock), 7));
	}

	@Test
	void rerollSurvivesSaveAndLoad()
	{
		Lock lock = Lock.generate(new Credential.Legacy(55), 9, true, new Random(8L));
		lock.reroll(new Random(13L));
		Lock restored = Lock.fromNbt(Lock.toNbt(lock));
		assertArrayEquals(pins(lock), pins(restored), "a rerolled combination must persist exactly");
	}

	@Test
	void rerollIsIndependentOfPublicIds()
	{
		byte[] start = {0, 1, 2, 3, 4, 5, 6, 7};
		// Same server entropy, very different ids: the same result, so the id contributes nothing a client could use.
		Lock a = Lock.restore(new Credential.Legacy(1), start, true);
		Lock b = Lock.restore(new Credential.Legacy(999_999), start, true);
		a.reroll(new Random(21L));
		b.reroll(new Random(21L));
		assertArrayEquals(pins(a), pins(b));
		// Same id, different entropy: different results, so the entropy is what decides.
		Lock c = Lock.restore(new Credential.Legacy(1), start, true);
		c.reroll(new Random(22L));
		assertFalse(Arrays.equals(pins(a), pins(c)));
	}

	@Test
	void clientViewCannotBeRerolled()
	{
		Lock view = Lock.clientView(new Credential.Legacy(5), 4, true);
		assertThrows(IllegalStateException.class, () -> view.reroll(new Random()));
	}
}
