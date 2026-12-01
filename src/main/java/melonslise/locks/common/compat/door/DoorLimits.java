package melonslise.locks.common.compat.door;

/**
 * Bounds on how much work resolving or operating one door may do. Every traversal checks these before it allocates
 * or visits anything more, and counts in overflow-safe arithmetic, so "any size" means flexible dimensions within
 * documented server limits, never unlimited work in one tick.
 *
 * @param maxMembers         most blocks one recognised door may consist of, counting every present and planned member
 * @param maxOperationBlocks most blocks one request may generate, remove or change
 * @param maxSpan            largest extent of one door along any axis, in blocks
 */
public record DoorLimits(int maxMembers, int maxOperationBlocks, int maxSpan)
{
	/** Ceilings no config value can exceed. */
	public static final int HARD_MAX_MEMBERS = 4096, HARD_MAX_OPERATION_BLOCKS = 8192, HARD_MAX_SPAN = 256;
	public static final DoorLimits DEFAULTS = new DoorLimits(1024, 2048, 64);

	public DoorLimits
	{
		maxMembers = clamp(maxMembers, 1, HARD_MAX_MEMBERS);
		maxOperationBlocks = clamp(maxOperationBlocks, 1, HARD_MAX_OPERATION_BLOCKS);
		maxSpan = clamp(maxSpan, 1, HARD_MAX_SPAN);
	}

	public Budget budget()
	{
		return new Budget(this);
	}

	private static int clamp(int value, int min, int max)
	{
		return Math.max(min, Math.min(max, value));
	}

	/** Whether two coordinates are within one door's span of each other along one axis. Overflow-safe. */
	public boolean withinSpan(int a, int b)
	{
		return Math.abs((long) a - (long) b) < this.maxSpan;
	}

	/**
	 * A one-shot work counter for a single resolution or operation. Each counter stops at its limit and reports the
	 * overflow instead of wrapping; once exhausted it stays exhausted.
	 */
	public static final class Budget
	{
		public final DoorLimits limits;
		private long members, writes, steps;
		private boolean exhausted;

		private Budget(DoorLimits limits)
		{
			this.limits = limits;
		}

		/** Counts one more member. False once the door is larger than allowed. */
		public boolean member()
		{
			if(++this.members > this.limits.maxMembers)
				this.exhausted = true;
			return !this.exhausted;
		}

		/** Counts one more planned block change. False once the operation is larger than allowed. */
		public boolean write()
		{
			if(++this.writes > this.limits.maxOperationBlocks)
				this.exhausted = true;
			return !this.exhausted;
		}

		/**
		 * Counts one unit of traversal work (a visited position or a loop step). The ceiling is generous, a fixed
		 * multiple of the member and operation limits, and exists so that no pathological shape can spin forever.
		 */
		public boolean step()
		{
			long ceiling = 32L * ((long) this.limits.maxMembers + (long) this.limits.maxOperationBlocks);
			if(++this.steps > ceiling)
				this.exhausted = true;
			return !this.exhausted;
		}

		public boolean exhausted()
		{
			return this.exhausted;
		}

		public long members()
		{
			return this.members;
		}

		public long writes()
		{
			return this.writes;
		}
	}
}
