package melonslise.locks.common.compat.door;

/**
 * How resolving a door at a position ended. Only {@link #RESOLVED} carries an assembly. {@link #NOT_APPLICABLE} is the
 * one outcome that may fall back to the ordinary cuboid behaviour; every other outcome means "this is a door Locks
 * recognises but cannot safely bind right now", and a recognised door never silently degrades into a one-panel lock.
 */
public enum DoorOutcome
{
	RESOLVED("resolved"),
	/** Not a door any adapter claims. Ordinary cuboid locking applies. */
	NOT_APPLICABLE("not_applicable"),
	/** A recognised door mod whose installed version (or missing protection hooks) is not supported. */
	UNSUPPORTED_VERSION("unsupported_version"),
	/** Part of the door is unloaded, outside the world or otherwise unreadable. */
	INCOMPLETE("incomplete"),
	/** The door, or the work one operation on it would need, exceeds a configured or hard limit. */
	TOO_LARGE("too_large"),
	/** The door overlaps another lock or another door in a way that cannot be told apart safely. */
	CONFLICT("conflict"),
	/** A physically unusual arrangement whose behaviour cannot be represented without ambiguity. */
	UNSUPPORTED_SHAPE("unsupported_shape");

	public final String id;

	DoorOutcome(String id)
	{
		this.id = id;
	}

	public boolean resolved()
	{
		return this == RESOLVED;
	}

	/** The translatable player message for a refused placement, relock or operation. */
	public String messageKey()
	{
		return switch(this)
		{
			case UNSUPPORTED_VERSION -> "locks.status.door.unsupported";
			case INCOMPLETE -> "locks.status.door.unloaded";
			case TOO_LARGE -> "locks.status.door.too_large";
			case CONFLICT -> "locks.status.door.conflict";
			case UNSUPPORTED_SHAPE -> "locks.status.door.unsupported_shape";
			default -> "locks.status.door.whole_door";
		};
	}
}
