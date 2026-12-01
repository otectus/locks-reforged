package melonslise.locks.common.compat;

import javax.annotation.Nullable;

import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.worldgen.locks.ChestGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Pure decision for a lock that covers two chests which are no longer one joined double chest because Lootr turned at
 * least one of them into its own container.
 *
 * <p>World generation locks a vanilla double chest as one target. Lootr converts loot chests some time later, one block
 * at a time, and every Lootr chest is a single container (Lootr places it as {@link ChestType#SINGLE} and never joins
 * it). The old record would then sit on two independent chests, drawn on one of them. Such a record is replaced by one
 * record per chest; see {@link LootrChestLocks}.
 */
public final class LootrChestSplit
{
	private LootrChestSplit() {}

	/**
	 * One block of the record as the world shows it now.
	 *
	 * @param chest whether the block carries the vanilla chest type and facing properties
	 * @param lootr whether it is a Lootr block (registry namespace {@code lootr})
	 */
	public record Half(boolean chest, boolean lootr, @Nullable ChestType type, @Nullable Direction facing) {}

	/**
	 * The two blocks of a footprint that is exactly two horizontally adjacent blocks, or null for any other shape (a
	 * door's two vertical halves, a single block, a larger manual selection).
	 */
	@Nullable
	public static BlockPos[] pair(Cuboid6i bb)
	{
		if(bb.y2 - bb.y1 != 1 || bb.volume() != 2)
			return null;
		return new BlockPos[] { new BlockPos(bb.x1, bb.y1, bb.z1), new BlockPos(bb.x2 - 1, bb.y1, bb.z2 - 1) };
	}

	/**
	 * Whether a plain record over these two blocks must become two records: both are chests, at least one is a Lootr
	 * container, and they are not the two halves of one joined chest. Anything else (a joined pair, a chest beside some
	 * other block, two ordinary chests) is left exactly as it is.
	 */
	public static boolean shouldSplit(Half a, Half b, boolean sameBlock)
	{
		if(!a.chest() || !b.chest() || (!a.lootr() && !b.lootr()))
			return false;
		boolean joined = sameBlock && a.type() != null && b.type() != null && a.facing() != null && b.facing() != null
			&& ChestGeometry.matches(a.type(), a.facing(), b.type(), b.facing());
		return !joined;
	}
}
