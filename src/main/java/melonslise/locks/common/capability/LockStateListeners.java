package melonslise.locks.common.capability;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.world.level.Level;

/**
 * Server-side callbacks run after a lock record's state changed and was persisted and synchronized. Optional
 * integrations register here (the Create vault adapter tells Create's inventory-version tracking that a vault's
 * accessibility changed, even though no item moved). A failing listener is logged and never blocks the change.
 */
public final class LockStateListeners
{
	private static final List<BiConsumer<Level, Lockable>> LISTENERS = new CopyOnWriteArrayList<>();

	private LockStateListeners() {}

	public static void register(BiConsumer<Level, Lockable> listener)
	{
		LISTENERS.add(listener);
	}

	public static void fire(Level level, Lockable lockable)
	{
		for(BiConsumer<Level, Lockable> listener : LISTENERS)
		{
			try
			{
				listener.accept(level, lockable);
			}
			catch(RuntimeException e)
			{
				Locks.LOGGER.error("A lock state listener failed for record {}", lockable.id, e);
			}
		}
	}
}
