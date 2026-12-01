package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Double-chest geometry: one canonical anchor and one footprint whichever half is offered, across chunk borders too,
 * and neighbouring chests that are not a pair stay separate.
 */
public class ChestGeometryTest
{
	private static final Direction[] HORIZONTAL = { Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST };

	@Test
	void partnerDirectionMatchesVanilla()
	{
		// ChestBlock#getConnectedDirection: LEFT -> clockwise, otherwise counter-clockwise.
		assertEquals(Direction.EAST, ChestGeometry.towardsPartner(Direction.NORTH, ChestType.LEFT));
		assertEquals(Direction.WEST, ChestGeometry.towardsPartner(Direction.NORTH, ChestType.RIGHT));
		assertEquals(Direction.NORTH, ChestGeometry.towardsPartner(Direction.WEST, ChestType.LEFT));
		assertEquals(Direction.SOUTH, ChestGeometry.towardsPartner(Direction.WEST, ChestType.RIGHT));
	}

	@Test
	void eitherHalfNamesTheSameTarget()
	{
		BlockPos origin = new BlockPos(7, 60, -9);
		for(Direction facing : HORIZONTAL)
		{
			BlockPos left = origin;
			BlockPos right = ChestGeometry.partner(left, facing, ChestType.LEFT);
			assertEquals(left, ChestGeometry.partner(right, facing, ChestType.RIGHT), facing + ": the halves point at each other");
			assertEquals(left, ChestGeometry.canonical(left, facing, ChestType.LEFT));
			assertEquals(left, ChestGeometry.canonical(right, facing, ChestType.RIGHT), facing + ": the left half owns the pair");
			Cuboid6i fromLeft = ChestGeometry.footprint(left, facing, ChestType.LEFT), fromRight = ChestGeometry.footprint(right, facing, ChestType.RIGHT);
			assertEquals(fromLeft, fromRight, facing + ": one footprint, so one lock");
			assertEquals(2, fromLeft.volume());
			assertTrue(fromLeft.intersects(left) && fromLeft.intersects(right));
		}
		assertTrue(ChestGeometry.owns(ChestType.SINGLE));
		assertTrue(ChestGeometry.owns(ChestType.LEFT));
		assertFalse(ChestGeometry.owns(ChestType.RIGHT));
		assertEquals(1, ChestGeometry.footprint(origin, Direction.NORTH, ChestType.SINGLE).volume());
	}

	@Test
	void aPairAcrossAChunkBorderIsOneTargetInTwoChunks()
	{
		// Facing south, the left half's partner is to the west: x = 16 and x = 15 sit in chunks 1 and 0.
		BlockPos left = new BlockPos(16, 64, 5);
		BlockPos right = ChestGeometry.partner(left, Direction.SOUTH, ChestType.LEFT);
		assertEquals(15, right.getX());
		Cuboid6i footprint = ChestGeometry.footprint(right, Direction.SOUTH, ChestType.RIGHT);
		List<String> chunks = new ArrayList<>();
		footprint.getContainedChunks((x, z) ->
		{
			chunks.add(x + "," + z);
			return false;
		});
		assertEquals(List.of("0,0", "1,0"), chunks);
		assertEquals(left, ChestGeometry.canonical(right, Direction.SOUTH, ChestType.RIGHT), "both chunks name the left half in chunk 1");
	}

	@Test
	void unrelatedNeighboursStaySeparate()
	{
		assertTrue(ChestGeometry.matches(ChestType.LEFT, Direction.NORTH, ChestType.RIGHT, Direction.NORTH));
		assertFalse(ChestGeometry.matches(ChestType.LEFT, Direction.NORTH, ChestType.SINGLE, Direction.NORTH), "a single chest next door is its own container");
		assertFalse(ChestGeometry.matches(ChestType.LEFT, Direction.NORTH, ChestType.LEFT, Direction.NORTH), "two left halves are not a pair");
		assertFalse(ChestGeometry.matches(ChestType.LEFT, Direction.NORTH, ChestType.RIGHT, Direction.SOUTH), "a half facing elsewhere is not a pair");
		assertFalse(ChestGeometry.matches(ChestType.SINGLE, Direction.NORTH, ChestType.SINGLE, Direction.NORTH));
	}
}
