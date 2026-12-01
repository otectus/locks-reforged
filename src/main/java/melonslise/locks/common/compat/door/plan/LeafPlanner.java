package melonslise.locks.common.compat.door.plan;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Resolution of hinged door leaves made of stacked parts: vanilla-style two-half doors and their subclasses, Dramatic
 * Doors' three-third tall doors and one-block short doors. A leaf is only accepted when every part is present, of the
 * same block, in the right order, with one facing and one hinge, whichever part the request started from. A double
 * door pair additionally needs the same block and facing, opposite hinges and the same height; merely adjacent doors
 * of one type facing different ways are two separate doors.
 */
public final class LeafPlanner
{
	private LeafPlanner() {}

	/** A validated leaf, canonicalised to its lowest part. */
	public record Leaf(Object block, BlockPos lower, int parts, Direction facing, boolean rightHinge, boolean open, boolean powered)
	{
		public long[] positions()
		{
			long[] out = new long[this.parts];
			for(int a = 0; a < this.parts; ++a)
				out[a] = this.lower.above(a).asLong();
			return out;
		}

		public boolean contains(BlockPos pos)
		{
			return pos.getX() == this.lower.getX() && pos.getZ() == this.lower.getZ() && pos.getY() >= this.lower.getY() && pos.getY() < this.lower.getY() + this.parts;
		}

		public Cuboid6i bounds()
		{
			return new Cuboid6i(this.lower, this.lower.above(this.parts - 1));
		}

		public Direction partnerSide()
		{
			return this.rightHinge ? this.facing.getCounterClockWise() : this.facing.getClockWise();
		}
	}

	public record Resolution(DoorOutcome outcome, @Nullable Leaf leaf) {}

	public static Resolution resolveLeaf(CellView<LeafCell> view, BlockPos pos, int parts)
	{
		LeafCell cell = view.cell(pos);
		if(cell == null)
			return new Resolution(DoorOutcome.INCOMPLETE, null);
		if(!cell.isDoor())
			return new Resolution(DoorOutcome.NOT_APPLICABLE, null);
		if(cell.part() < 0 || cell.part() >= parts)
			return new Resolution(DoorOutcome.UNSUPPORTED_SHAPE, null);
		BlockPos lower = pos.below(cell.part());
		LeafCell lowerCell = null;
		for(int a = 0; a < parts; ++a)
		{
			LeafCell part = view.cell(lower.above(a));
			if(part == null)
				return new Resolution(DoorOutcome.INCOMPLETE, null);
			if(!part.isBlock(cell.block()) || part.part() != a || part.facing() != cell.facing() || part.rightHinge() != cell.rightHinge())
				return new Resolution(DoorOutcome.UNSUPPORTED_SHAPE, null);
			if(a == 0)
				lowerCell = part;
		}
		return new Resolution(DoorOutcome.RESOLVED, new Leaf(cell.block(), lower, parts, cell.facing(), cell.rightHinge(), lowerCell.open(), lowerCell.powered()));
	}

	/**
	 * The validated partner of a double door, or null when there is none. The partner must stand on the leaf's partner
	 * side at the same height, be complete, and have the same block and facing with the opposite hinge.
	 */
	@Nullable
	public static Leaf partner(CellView<LeafCell> view, Leaf leaf)
	{
		BlockPos side = leaf.lower().relative(leaf.partnerSide());
		Resolution res = resolveLeaf(view, side, leaf.parts());
		if(!res.outcome().resolved())
			return null;
		Leaf other = res.leaf();
		if(other.lower().getY() != leaf.lower().getY() || !other.block().equals(leaf.block()) || other.facing() != leaf.facing() || other.rightHinge() == leaf.rightHinge())
			return null;
		return other;
	}

	/** The leaf plus its validated partner, if any: everything one paired lock should cover. */
	public static List<Leaf> pair(CellView<LeafCell> view, Leaf leaf)
	{
		List<Leaf> out = new ArrayList<>(2);
		out.add(leaf);
		Leaf other = partner(view, leaf);
		if(other != null)
			out.add(other);
		return out;
	}

	/**
	 * Where Dramatic Doors' {@code tryOpenDoubleDoor} would write when called with the state of {@code pos}, or null when
	 * it would write nothing. Replays the 3.3.x logic (unchanged in 1.21.1), including its offset: for a tall door it subtracts only one block
	 * for every non-lower third, so a call from an upper third targets the partner's <em>middle</em> third. Callers use
	 * the returned position to find the partner's lock, whichever third it hits.
	 */
	@Nullable
	public static BlockPos dramaticCoupledTarget(CellView<LeafCell> view, BlockPos pos, boolean tall)
	{
		LeafCell state = view.cell(pos);
		if(state == null || !state.isDoor())
			return null;
		BlockPos mirror = pos.relative(state.partnerSide());
		BlockPos target = !tall || state.part() == 0 ? mirror : mirror.below();
		LeafCell other = view.cell(target);
		if(other == null || !other.isBlock(state.block()) || other.facing() != state.facing() || other.powered() || other.open() != state.open() || other.rightHinge() == state.rightHinge())
			return null;
		return target;
	}
}
