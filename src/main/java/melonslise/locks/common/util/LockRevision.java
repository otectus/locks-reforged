package melonslise.locks.common.util;

/**
 * The live session generation of one placed lock record. Server-side, main-thread, never persisted.
 *
 * <p>Every explicit administrative mutation of a record (re-lock, reroll, unlock, ensure) bumps it. A picking session
 * remembers the value it opened against and is refused once it differs, which is the only thing that can tell an
 * attempt made before an in-place reset from one made after it: a reset may leave the record the same object, still
 * locked, with the same combination, so identity, lock state and pins all look unchanged.
 *
 * <p>Deliberately separate from any future persisted record version. This one restarts at zero whenever the record
 * is loaded, which is fine because a session never outlives its loaded record.
 */
public final class LockRevision
{
	private int value;

	public int current()
	{
		return this.value;
	}

	/** Starts a new session generation and returns it. Wraps instead of overflowing; only equality matters. */
	public int bump()
	{
		return ++this.value;
	}
}
