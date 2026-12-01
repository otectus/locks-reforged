package melonslise.locks.common.compat.door.plan;

import java.util.Objects;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;

/**
 * One block of a hinged door leaf as the leaf planners see it: vanilla-style two-half doors ({@code part} 0 lower,
 * 1 upper) and Dramatic Doors' three-third tall doors ({@code part} 0 lower, 1 middle, 2 upper). Short doors are one
 * part. Block identity is an opaque key, compared like the native code compares blocks.
 */
public record LeafCell(@Nullable Object block, int part, @Nullable Direction facing, boolean rightHinge, boolean open, boolean powered)
{
	public static final LeafCell NONE = new LeafCell(null, -1, null, false, false, false);

	public static LeafCell of(Object block, int part, Direction facing, boolean rightHinge, boolean open, boolean powered)
	{
		return new LeafCell(Objects.requireNonNull(block), part, facing, rightHinge, open, powered);
	}

	public boolean isDoor()
	{
		return this.block != null;
	}

	public boolean isBlock(Object block)
	{
		return this.block != null && Objects.equals(this.block, block);
	}

	public LeafCell withOpen(boolean open)
	{
		return new LeafCell(this.block, this.part, this.facing, this.rightHinge, open, this.powered);
	}

	/**
	 * The side a double-door partner stands on: clockwise of the facing for a left hinge, counter-clockwise for a right
	 * one. The same rule vanilla's placement, Quark, Create and Dramatic Doors use to find the other leaf.
	 */
	public Direction partnerSide()
	{
		return this.rightHinge ? this.facing.getCounterClockWise() : this.facing.getClockWise();
	}
}
