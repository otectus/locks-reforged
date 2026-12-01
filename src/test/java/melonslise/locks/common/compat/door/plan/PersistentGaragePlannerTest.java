package melonslise.locks.common.compat.door.plan;

import static melonslise.locks.common.compat.door.plan.GarageWorld.WHITE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.plan.GarageCell.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Macaw's Doors 1.1.2 persistent-panel garages: every panel persists and only its open flag changes, and the private
 * {@code garageDoor} recursion visits the full 3x3x3 neighbourhood, so a diagonal neighbour of the same block and facing
 * is part of the same door. Expectations derived by hand from the released jar.
 */
public class PersistentGaragePlannerTest
{
	private static BlockPos p(int x, int y, int z)
	{
		return new BlockPos(x, y, z);
	}

	private static GarageCell panel(boolean open, Direction facing)
	{
		return GarageCell.garage(WHITE, Part.MIDDLE, facing, open, false);
	}

	@Test
	void diagonalNeighboursOpenTogetherButAnotherFacingDoesNot()
	{
		GarageWorld world = new GarageWorld()
			.set(p(0, 1, 0), panel(false, Direction.NORTH))
			.set(p(1, 2, 0), panel(false, Direction.NORTH))  // diagonal to the first
			.set(p(2, 3, 0), panel(false, Direction.NORTH))  // diagonal to the second
			.set(p(3, 3, 0), panel(false, Direction.EAST));  // adjacent but facing another way
		Simulation<GarageCell> sim = PersistentGaragePlanner.simulateUse(world, p(0, 1, 0), DoorLimits.DEFAULTS.budget());
		assertTrue(sim.ok());
		assertTrue(sim.opens());
		world.apply(sim);
		assertTrue(world.at(0, 1, 0).open());
		assertTrue(world.at(1, 2, 0).open());
		assertTrue(world.at(2, 3, 0).open());
		assertFalse(world.at(3, 3, 0).open(), "facing is part of the native match");
	}

	@Test
	void aPanelAlreadyInTheRequestedStateStopsPropagation()
	{
		// A malformed mixed-state door: the middle panel is already open, so a native open stops there and the panel
		// beyond it stays shut. The plan follows the actual states, not an idealised door.
		GarageWorld world = new GarageWorld()
			.set(p(0, 1, 0), panel(false, Direction.NORTH))
			.set(p(1, 1, 0), panel(true, Direction.NORTH))
			.set(p(2, 1, 0), panel(false, Direction.NORTH));
		world.apply(PersistentGaragePlanner.simulateUse(world, p(0, 1, 0), DoorLimits.DEFAULTS.budget()));
		assertTrue(world.at(0, 1, 0).open());
		assertFalse(world.at(2, 1, 0).open());
	}

	@Test
	void redstoneWritesPowerFirstThenOpensTowardsIt()
	{
		GarageWorld world = new GarageWorld().set(p(0, 1, 0), panel(false, Direction.NORTH)).set(p(0, 2, 0), panel(false, Direction.NORTH));
		Simulation<GarageCell> sim = PersistentGaragePlanner.simulateNeighborChanged(world, p(0, 1, 0), true, DoorLimits.DEFAULTS.budget());
		assertTrue(sim.opens());
		world.apply(sim);
		assertTrue(world.at(0, 1, 0).powered());
		assertTrue(world.at(0, 1, 0).open());
		assertTrue(world.at(0, 2, 0).open());

		// Losing power on an open door closes it: allowed under a lock, never an opening.
		Simulation<GarageCell> off = PersistentGaragePlanner.simulateNeighborChanged(world, p(0, 1, 0), false, DoorLimits.DEFAULTS.budget());
		assertFalse(off.opens());
	}

	@Test
	void theSinglePanelSetterOnlyTouchesOnePanel()
	{
		GarageWorld world = new GarageWorld().set(p(0, 1, 0), panel(false, Direction.NORTH)).set(p(1, 1, 0), panel(false, Direction.NORTH));
		Simulation<GarageCell> sim = PersistentGaragePlanner.simulateOpenDoor(world, WHITE, p(0, 1, 0), true, DoorLimits.DEFAULTS.budget());
		assertEquals(1, sim.writes().size());
		assertTrue(sim.opens());
	}

	@Test
	void identityIsTheConnectedSameFacingComponentWithAStableAnchor()
	{
		GarageWorld world = new GarageWorld();
		for(int x = 0; x < 4; ++x)
			for(int y = 1; y <= 3; ++y)
				world.set(p(x, y, 0), panel(x % 2 == 0, Direction.NORTH));
		world.set(p(6, 1, 0), panel(false, Direction.NORTH)); // not connected
		PersistentGaragePlanner.Resolution res = PersistentGaragePlanner.resolve(world, p(2, 1, 0), DoorLimits.DEFAULTS.budget());
		assertEquals(DoorOutcome.RESOLVED, res.outcome());
		assertEquals(12, res.assembly().members().length, "mixed open flags do not split the door");
		assertEquals(p(2, 3, 0), res.assembly().anchor(), "the anchor is the top of the clicked column");
		assertEquals(DoorOutcome.TOO_LARGE, PersistentGaragePlanner.resolve(world, p(2, 1, 0), new DoorLimits(5, 100, 64).budget()).outcome());
	}

	@Test
	void closingStartsOnlyFromPanelsThatAreStillOpen()
	{
		GarageWorld world = new GarageWorld();
		long[] members = new long[6];
		int n = 0;
		for(int x = 0; x < 3; ++x)
			for(int y = 1; y <= 2; ++y)
			{
				world.set(p(x, y, 0), panel(true, Direction.NORTH));
				members[n++] = p(x, y, 0).asLong();
			}
		List<BlockPos> seeds = PersistentGaragePlanner.planClose(world, WHITE, Direction.NORTH, members, DoorLimits.DEFAULTS.budget());
		assertNotNull(seeds);
		assertEquals(1, seeds.size(), "one native close reaches every connected open panel");
		assertFalse(PersistentGaragePlanner.verifyClosed(world, WHITE, Direction.NORTH, members));
		world.apply(PersistentGaragePlanner.simulateGarageDoor(world, WHITE, seeds.get(0), false, Direction.NORTH, DoorLimits.DEFAULTS.budget()));
		assertTrue(PersistentGaragePlanner.verifyClosed(world, WHITE, Direction.NORTH, members));
	}
}
