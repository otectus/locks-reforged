package melonslise.locks.common.compat.door;

/**
 * The outcome of a request to put a lock into the locked state, which for a door means physically closing it first.
 * Replaces the old fire-and-forget closure: a caller may only commit a new lock, consume an item, play a success sound
 * or report success when {@link #succeeded()} is true.
 */
public enum LockStateResult
{
	/** The door was closed (or nothing needed closing) and the lock is now in the requested state. */
	SUCCESS("success"),
	/** The assembly was already verified closed; nothing was written. Still a success. */
	ALREADY_CLOSED("already_closed"),
	/** Part of the door is unloaded or unreadable, so closure cannot be verified. Nothing was committed. */
	INCOMPLETE("incomplete"),
	/** A section could not close: something is in the way, or native closing would not stop inside the limits. */
	OBSTRUCTED("obstructed"),
	/** Another lock or door intervened, or the world changed during the operation. */
	CONFLICT("conflict"),
	/** The door's mod version or shape is not supported for a safe close. */
	UNSUPPORTED("unsupported"),
	/** The door, or the close, exceeds the server's door limits. */
	TOO_LARGE("too_large");

	public final String id;

	LockStateResult(String id)
	{
		this.id = id;
	}

	public boolean succeeded()
	{
		return this == SUCCESS || this == ALREADY_CLOSED;
	}

	public static LockStateResult fromOutcome(DoorOutcome outcome)
	{
		return switch(outcome)
		{
			case RESOLVED, NOT_APPLICABLE -> SUCCESS;
			case INCOMPLETE -> INCOMPLETE;
			case TOO_LARGE -> TOO_LARGE;
			case CONFLICT -> CONFLICT;
			case UNSUPPORTED_VERSION, UNSUPPORTED_SHAPE -> UNSUPPORTED;
		};
	}

	/** The translatable player message explaining a failure. */
	public String messageKey()
	{
		return switch(this)
		{
			case INCOMPLETE -> "locks.status.door.unloaded";
			case OBSTRUCTED -> "locks.status.door.obstructed";
			case CONFLICT -> "locks.status.door.conflict";
			case UNSUPPORTED -> "locks.status.door.unsupported";
			case TOO_LARGE -> "locks.status.door.too_large";
			default -> "locks.status.door.whole_door";
		};
	}
}
