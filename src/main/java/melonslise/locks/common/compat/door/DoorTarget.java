package melonslise.locks.common.compat.door;

import javax.annotation.Nullable;

import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;

/**
 * A resolved door, ready to be locked: its broad bounds, the binding when the door needs one (irregular or changing
 * geometry), where its lock model sits, and every block one lock on it protects. A target without a binding is a plain
 * cuboid lock, exactly as every door lock was before 1.8.1.
 */
public record DoorTarget(DoorOutcome outcome, @Nullable DoorAdapter adapter, @Nullable Cuboid6i bounds, @Nullable DoorBinding binding,
	@Nullable Transform transform, @Nullable BlockPos anchor, long[] members)
{
	public static DoorTarget notApplicable()
	{
		return new DoorTarget(DoorOutcome.NOT_APPLICABLE, null, null, null, null, null, new long[0]);
	}

	public static DoorTarget fail(DoorAdapter adapter, DoorOutcome outcome)
	{
		return new DoorTarget(outcome, adapter, null, null, null, null, new long[0]);
	}

	public static DoorTarget cuboid(DoorAdapter adapter, Cuboid6i bounds, Transform transform, BlockPos anchor, long[] members)
	{
		return new DoorTarget(DoorOutcome.RESOLVED, adapter, bounds, null, transform, anchor, members);
	}

	public static DoorTarget bound(DoorAdapter adapter, DoorBinding binding, Transform transform)
	{
		return new DoorTarget(DoorOutcome.RESOLVED, adapter, binding.bounds(), binding, transform, binding.anchorPos(), binding.members());
	}

	public boolean resolved()
	{
		return this.outcome == DoorOutcome.RESOLVED;
	}

	public boolean applicable()
	{
		return this.outcome != DoorOutcome.NOT_APPLICABLE;
	}

	public int memberCount()
	{
		return this.members.length;
	}
}
