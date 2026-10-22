package melonslise.locks.common.container;

import javax.annotation.Nullable;

/**
 * The rules of a lock-picking session, expressed over plain booleans so they can be reasoned about
 * and unit-tested without a running game. LockPickingContainer and LocksForgeEvents gather the world
 * state and delegate here; all the actual decisions live in this file.
 */
public final class LockPickingPolicy
{
	/** Standard container reach, matching vanilla's ContainerLevelAccess check. */
	public static final double MAX_REACH_SQR = 64.0d;

	/** What a wrong or right pin actually did, so the server never has to ask "did an item break?" to mean "reset". */
	public enum PinOutcome
	{
		CORRECT,
		WRONG_CONTINUE,
		WRONG_RESET,
		PICK_BROKE
	}

	private LockPickingPolicy() {}

	/**
	 * Which mode a fresh interaction should start, or null for none. A valid pick always wins, so
	 * enabling itemless picking never changes what a pick-carrying player experiences.
	 */
	@Nullable
	public static LockPickingMode decide(boolean holdingValidPick, boolean handEmpty, boolean itemlessAllowed)
	{
		if(holdingValidPick)
			return LockPickingMode.ITEM_BACKED;
		if(handEmpty && itemlessAllowed)
			return LockPickingMode.ITEMLESS;
		return null;
	}

	/**
	 * Whether an already-open session may keep going. Checked every tick server-side, so moving away,
	 * dying, going spectator, changing dimension, losing the target record, filling the recorded hand,
	 * losing the lock, or an operator turning the option off mid-session all end it.
	 */
	public static boolean isSessionValid(LockPickingMode mode, boolean lockLocked, boolean spectator,
		double distSqr, boolean holdingValidPick, boolean handEmpty, boolean itemlessAllowed,
		boolean sameDimension, boolean targetStillCanonical)
	{
		// sameDimension and targetStillCanonical are the session's identity half: the player must still be in the
		// dimension the menu was opened in, and the lockable it was opened against must still be the live record
		// under that id. Without them a session survives a teleport, or keeps mutating a lockable that has since
		// been removed and replaced.
		if(!lockLocked || spectator || distSqr > MAX_REACH_SQR || !sameDimension || !targetStillCanonical)
			return false;
		return switch(mode)
		{
			case ITEM_BACKED -> holdingValidPick;
			case ITEMLESS -> itemlessAllowed && handEmpty;
		};
	}

	/**
	 * Whether a session still belongs to the generation of the record and of the enchantment policy it opened under.
	 *
	 * <p>The record revision changes on every explicit administrative reset, including one that leaves the record the
	 * same object, still locked, with the same combination — identity, lock state and pins cannot see that reset, so
	 * without this an attempt queued before {@code /locks relock} could still finish the old session afterwards. The
	 * policy epoch changes when a config reload alters which enchantment effects apply; the menu caches the lock's
	 * effective enchantment levels when it opens, so it must not outlive that change either.
	 */
	public static boolean isSameSession(int openedRevision, int currentRevision, int openedEpoch, int currentEpoch)
	{
		return openedRevision == currentRevision && openedEpoch == currentEpoch;
	}

	/**
	 * Whether a wrong pin should cost the held pick durability at all. Never in ITEMLESS: there is no
	 * item to wear down, so no durability, no replacement-pick search, and no break event.
	 */
	public static boolean shouldWearPick(LockPickingMode mode, boolean correct)
	{
		return !correct && mode == LockPickingMode.ITEM_BACKED;
	}

	/** Callers must pass pickBroke == false whenever shouldWearPick said not to wear the pick. */
	public static PinOutcome resolve(LockPickingMode mode, boolean correct, boolean pickBroke)
	{
		if(correct)
			return PinOutcome.CORRECT;
		// An itemless miss still has to cost something, so it drops every solved pin instead.
		if(mode == LockPickingMode.ITEMLESS)
			return PinOutcome.WRONG_RESET;
		return pickBroke ? PinOutcome.PICK_BROKE : PinOutcome.WRONG_CONTINUE;
	}

	public static boolean resetsProgress(PinOutcome outcome)
	{
		return outcome == PinOutcome.WRONG_RESET || outcome == PinOutcome.PICK_BROKE;
	}

	/** Only a real pick breaking may fire the Shocking pick-break trigger. */
	public static boolean triggersPickBreakShock(PinOutcome outcome)
	{
		return outcome == PinOutcome.PICK_BROKE;
	}

	/** The wrong-pin trigger stays available to both modes, including an itemless miss. */
	public static boolean triggersWrongPinShock(PinOutcome outcome)
	{
		return outcome == PinOutcome.WRONG_CONTINUE || outcome == PinOutcome.WRONG_RESET;
	}
}
