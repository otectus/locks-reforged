package melonslise.locks.common.compat.door.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Validation of hinged leaves (vanilla two-half doors, Dramatic Doors' three-third and one-block doors) and of
 * double-door pairing: a pair needs the same block, the same facing, opposite hinges and the same height, and every
 * part of both leaves.
 */
public class LeafPlannerTest
{
	private static final String OAK = "oak_door", SPRUCE = "spruce_door";

	private static final class World implements CellView<LeafCell>
	{
		final Map<Long, LeafCell> cells = new HashMap<>();

		@Override
		public LeafCell cell(BlockPos pos)
		{
			return this.cells.getOrDefault(pos.asLong(), LeafCell.NONE);
		}

		@Override
		public int minY()
		{
			return -64;
		}

		@Override
		public int maxY()
		{
			return 319;
		}

		World leaf(String block, int x, int y, int z, int parts, Direction facing, boolean right, boolean open)
		{
			for(int a = 0; a < parts; ++a)
				this.cells.put(new BlockPos(x, y + a, z).asLong(), LeafCell.of(block, a, facing, right, open, false));
			return this;
		}
	}

	@Test
	void aLeafResolvesFromAnyPartToItsLowestPart()
	{
		World world = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf("tall", 5, 1, 0, 3, Direction.NORTH, false, false);
		for(int y = 1; y <= 2; ++y)
		{
			LeafPlanner.Resolution res = LeafPlanner.resolveLeaf(world, new BlockPos(0, y, 0), 2);
			assertEquals(DoorOutcome.RESOLVED, res.outcome());
			assertEquals(new BlockPos(0, 1, 0), res.leaf().lower());
		}
		for(int y = 1; y <= 3; ++y)
			assertEquals(new BlockPos(5, 1, 0), LeafPlanner.resolveLeaf(world, new BlockPos(5, y, 0), 3).leaf().lower(), "any third canonicalises to the lower one");
		assertEquals(new Cuboid6i(0, 1, 0, 1, 3, 1), LeafPlanner.resolveLeaf(world, new BlockPos(0, 2, 0), 2).leaf().bounds());
	}

	@Test
	void aMalformedLeafIsRefusedNotTruncated()
	{
		World world = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false);
		world.cells.put(new BlockPos(0, 2, 0).asLong(), LeafCell.of(OAK, 1, Direction.NORTH, true, false, false)); // hinge mismatch
		assertEquals(DoorOutcome.UNSUPPORTED_SHAPE, LeafPlanner.resolveLeaf(world, new BlockPos(0, 1, 0), 2).outcome());

		World missing = new World();
		missing.cells.put(new BlockPos(0, 1, 0).asLong(), LeafCell.of(OAK, 0, Direction.NORTH, false, false, false));
		assertEquals(DoorOutcome.UNSUPPORTED_SHAPE, LeafPlanner.resolveLeaf(missing, new BlockPos(0, 1, 0), 2).outcome(), "an upper half is required");
	}

	@Test
	void aPairNeedsTheSameBlockFacingAndHeightWithOppositeHinges()
	{
		// Facing north with a left hinge, the partner stands clockwise: to the east.
		World pair = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf(OAK, 1, 1, 0, 2, Direction.NORTH, true, false);
		LeafPlanner.Leaf left = LeafPlanner.resolveLeaf(pair, new BlockPos(0, 1, 0), 2).leaf();
		assertNotNull(LeafPlanner.partner(pair, left));
		assertEquals(2, LeafPlanner.pair(pair, left).size());

		World sameHinge = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf(OAK, 1, 1, 0, 2, Direction.NORTH, false, false);
		assertNull(LeafPlanner.partner(sameHinge, LeafPlanner.resolveLeaf(sameHinge, new BlockPos(0, 1, 0), 2).leaf()));

		World otherFacing = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf(OAK, 1, 1, 0, 2, Direction.SOUTH, true, false);
		assertNull(LeafPlanner.partner(otherFacing, LeafPlanner.resolveLeaf(otherFacing, new BlockPos(0, 1, 0), 2).leaf()), "adjacent doors facing different ways are two doors");

		World otherBlock = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf(SPRUCE, 1, 1, 0, 2, Direction.NORTH, true, false);
		assertNull(LeafPlanner.partner(otherBlock, LeafPlanner.resolveLeaf(otherBlock, new BlockPos(0, 1, 0), 2).leaf()));

		World offset = new World().leaf(OAK, 0, 1, 0, 2, Direction.NORTH, false, false).leaf(OAK, 1, 2, 0, 2, Direction.NORTH, true, false);
		assertNull(LeafPlanner.partner(offset, LeafPlanner.resolveLeaf(offset, new BlockPos(0, 1, 0), 2).leaf()), "a leaf one block higher is not a partner");
	}

	@Test
	void dramaticCouplingFromAnUpperThirdTargetsThePartnersMiddleThird()
	{
		World world = new World().leaf("tall", 0, 1, 0, 3, Direction.NORTH, false, true).leaf("tall", 1, 1, 0, 3, Direction.NORTH, true, true);
		assertEquals(new BlockPos(1, 1, 0), LeafPlanner.dramaticCoupledTarget(world, new BlockPos(0, 1, 0), true), "the lower third targets the lower third");
		assertEquals(new BlockPos(1, 1, 0), LeafPlanner.dramaticCoupledTarget(world, new BlockPos(0, 2, 0), true), "the middle third subtracts one block");
		assertEquals(new BlockPos(1, 2, 0), LeafPlanner.dramaticCoupledTarget(world, new BlockPos(0, 3, 0), true), "the upper third also subtracts only one: the native hazard");

		World mismatched = new World().leaf("tall", 0, 1, 0, 3, Direction.NORTH, false, true).leaf("tall", 1, 1, 0, 3, Direction.NORTH, true, false);
		assertNull(LeafPlanner.dramaticCoupledTarget(mismatched, new BlockPos(0, 1, 0), true), "a partner in the other state is not toggled");

		World shortPair = new World().leaf("short", 0, 1, 0, 1, Direction.EAST, true, false).leaf("short", 0, 1, -1, 1, Direction.EAST, false, false);
		assertEquals(new BlockPos(0, 1, -1), LeafPlanner.dramaticCoupledTarget(shortPair, new BlockPos(0, 1, 0), false));
	}
}
