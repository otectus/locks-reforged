package melonslise.locks.common.compat.door.adapter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * Access to the private native toggles of Macaw's garage doors, added to {@code GarageDoor} by the version-specific
 * compatibility mixins. Locks closes a bound garage through these, so the door keeps its own sounds, states, flags and
 * neighbour updates, after a bounded preflight has proven the native loop terminates.
 */
public interface MacawGarageAccess
{
	/** Macaw's Doors 1.1.5: {@code toggleDoor(level, pos, open, facing)}. */
	interface Retracting
	{
		void locks$toggleDoor(Level level, BlockPos pos, boolean open, Direction facing);
	}

	/** Macaw's Doors 1.1.2: {@code garageDoor(level, pos, open, facing)}. */
	interface Persistent
	{
		void locks$garageDoor(Level level, BlockPos pos, boolean open, Direction facing);
	}
}
