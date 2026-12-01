package melonslise.locks.common.compat.door.plan;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

/**
 * A small read-only view of the world in a planner's own cell model. Planners only ever read through one of these,
 * which is what lets them run under the plain JUnit harness against hand-built fixtures.
 *
 * <p>{@link #cell} returns null when the position cannot be read without loading a chunk; a planner treats that as
 * an incomplete door, never as "nothing there". Positions outside the build height are readable and report whatever
 * the game itself reports there (void air for blocks), so a planner sees exactly what the native code would.
 */
public interface CellView<C>
{
	@Nullable
	C cell(BlockPos pos);

	/** Lowest y inside the build height. */
	int minY();

	/** Highest y inside the build height, inclusive. */
	int maxY();

	default boolean insideHeight(int y)
	{
		return y >= this.minY() && y <= this.maxY();
	}
}
