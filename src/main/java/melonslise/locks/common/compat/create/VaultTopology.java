package melonslise.locks.common.compat.create;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * One complete, verified Create vault: its dimension, its controller (the minimum corner), axis and size, its exact
 * protected volume and a fingerprint that changes whenever any of those does. Only {@link CreateVaultLocks#resolve}
 * produces one, after checking every member.
 */
public record VaultTopology(ResourceKey<Level> dimension, BlockPos controller, VaultGeometry.Axis axis, int width, int length, Cuboid6i bounds, long fingerprint)
{
	public static VaultTopology of(ResourceKey<Level> dimension, BlockPos controller, VaultGeometry.Axis axis, int width, int length)
	{
		BlockPos c = controller.immutable();
		return new VaultTopology(dimension, c, axis, width, length, VaultGeometry.bounds(c.getX(), c.getY(), c.getZ(), axis, width, length),
			VaultGeometry.fingerprint(c.asLong(), axis, width, length));
	}

	public int memberCount()
	{
		return VaultGeometry.memberCount(this.width, this.length);
	}

	/** Width x height x length as a player reads it, e.g. "3x3x9". */
	public String size()
	{
		return this.width + "x" + this.width + "x" + this.length;
	}
}
