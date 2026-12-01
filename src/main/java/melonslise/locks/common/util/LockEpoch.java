package melonslise.locks.common.util;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A counter that moves whenever any lock record anywhere is added, removed, moved, loaded, unloaded or changes state.
 * Caches of "is this inventory protected" (the Create vault guard, which may be asked thousands of times per tick by
 * automation) stay valid exactly while it does not move. Thread-safe.
 */
public final class LockEpoch
{
	private static final AtomicLong EPOCH = new AtomicLong();

	private LockEpoch() {}

	public static long current()
	{
		return EPOCH.get();
	}

	public static void bump()
	{
		EPOCH.incrementAndGet();
	}
}
