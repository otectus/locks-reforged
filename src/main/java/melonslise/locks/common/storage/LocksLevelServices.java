package melonslise.locks.common.storage;

import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

import net.minecraft.world.level.Level;

/*
 * Per-level LockableHandler registry. NeoForge dropped Level capabilities, so the world-global lockable index lives in
 * a side table instead of on the Level itself. Weak keys mean a level that is unloaded and dropped by the server does
 * not keep its handler (or the chunks it references) alive if clear() was missed.
 *
 * Every accessor is synchronized on the map: levels are created and torn down on the main thread, but handlers are
 * looked up from chunk-loading worker threads under async chunk mods (C2ME).
 */
public final class LocksLevelServices
{
	private static final Map<Level, LockableHandler> HANDLERS = new WeakHashMap<>();

	private LocksLevelServices() {}

	// Returns the level's handler, creating it on first use.
	public static LockableHandler get(Level world)
	{
		synchronized(HANDLERS)
		{
			return HANDLERS.computeIfAbsent(world, LockableHandler::new);
		}
	}

	// Returns the level's handler only if one has already been created.
	@Nullable
	public static LockableHandler getExisting(Level world)
	{
		synchronized(HANDLERS)
		{
			return HANDLERS.get(world);
		}
	}

	// Called from LevelEvent.Unload (LocksGameEvents). The client side goes through clearAll instead, from
	// LocksClientGameEvents on ClientPlayerNetworkEvent.LoggingOut.
	public static void clear(Level world)
	{
		synchronized(HANDLERS)
		{
			HANDLERS.remove(world);
		}
	}

	// Called from ServerStoppedEvent (LocksGameEvents).
	public static void clearAll()
	{
		synchronized(HANDLERS)
		{
			HANDLERS.clear();
		}
	}
}
