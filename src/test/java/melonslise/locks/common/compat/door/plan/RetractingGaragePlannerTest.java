package melonslise.locks.common.compat.door.plan;

import static melonslise.locks.common.compat.door.plan.GarageWorld.GRAY;
import static melonslise.locks.common.compat.door.plan.GarageWorld.WHITE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorOutcome;
import melonslise.locks.common.compat.door.plan.GarageCell.Part;
import melonslise.locks.common.compat.door.plan.RetractingGaragePlanner.Readiness;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Macaw's Doors 1.1.5 retracting garages, replayed against hand-built worlds. Every expectation here was derived by
 * hand from the released jar's {@code toggleDoor}, {@code use} and {@code neighborChanged}, including their asymmetric
 * stepped propagation and the stale write {@code neighborChanged} makes after toggling, so these tests pin native
 * behaviour rather than restate the planner's loops.
 */
public class RetractingGaragePlannerTest
{
	private static DoorLimits.Budget budget()
	{
		return DoorLimits.DEFAULTS.budget();
	}

	private static BlockPos p(int x, int y, int z)
	{
		return new BlockPos(x, y, z);
	}

	@Test
	void openingFromALowerPanelRetractsEveryConnectedColumn()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 5, 4, 0, Direction.NORTH, true);
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateUse(world, p(2, 1, 0), budget());
		assertTrue(sim.ok());
		assertTrue(sim.opens(), "clicking a generated panel always opens");
		assertEquals(5 + 15, sim.writes().size(), "five tops and fifteen panels change");
		world.apply(sim);
		for(int x = 0; x < 5; ++x)
		{
			assertTrue(world.at(x, 4, 0).open());
			for(int y = 1; y <= 3; ++y)
				assertTrue(world.at(x, y, 0).isAir(), "panel " + x + "," + y + " retracted");
		}
	}

	@Test
	void closingFillsEveryColumnDownToTheFirstObstruction()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, false).solid(p(1, 2, 0));
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateUse(world, p(0, 4, 0), budget());
		assertTrue(sim.ok());
		assertFalse(sim.opens());
		world.apply(sim);
		assertEquals(Part.MIDDLE, world.at(0, 1, 0).part());
		// The middle column stops on the block in its way instead of replacing it.
		assertEquals(Part.MIDDLE, world.at(1, 3, 0).part());
		assertEquals(GarageCell.Kind.OTHER, world.at(1, 2, 0).kind());
		assertTrue(world.at(1, 1, 0).isAir());
		assertFalse(world.at(2, 4, 0).open());
	}

	@Test
	void steppedColumnsPropagateOpeningUpwardButCloseOneAtATime()
	{
		GarageWorld closed = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, true).column(WHITE, 1, 5, 0, Direction.NORTH, true).column(WHITE, 2, 6, 0, Direction.NORTH, true);
		Simulation<GarageCell> open = RetractingGaragePlanner.simulateUse(closed, p(0, 1, 0), budget());
		closed.apply(open);
		for(int x = 0; x < 3; ++x)
			assertTrue(closed.at(x, 4 + x, 0).open(), "opening from the lowest column reaches column " + x);

		// From the open state, closing the tallest column finds only air at its top's height beside it.
		GarageWorld fromTall = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, false).column(WHITE, 1, 5, 0, Direction.NORTH, false).column(WHITE, 2, 6, 0, Direction.NORTH, false);
		fromTall.apply(RetractingGaragePlanner.simulateUse(fromTall, p(2, 6, 0), budget()));
		assertFalse(fromTall.at(2, 6, 0).open());
		assertTrue(fromTall.at(1, 5, 0).open(), "closing does not step down to a lower open column");
		assertTrue(fromTall.at(1, 4, 0).isAir());

		GarageWorld fromLow = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, false).column(WHITE, 1, 5, 0, Direction.NORTH, false);
		fromLow.apply(RetractingGaragePlanner.simulateUse(fromLow, p(0, 4, 0), budget()));
		assertFalse(fromLow.at(0, 4, 0).open());
		assertTrue(fromLow.at(1, 5, 0).open(), "nor up to a taller one");
	}

	@Test
	void propagationCrossesAFacingChangeButNotABlockChange()
	{
		GarageWorld world = new GarageWorld().column(WHITE, 0, 3, 0, Direction.NORTH, true).column(WHITE, 1, 3, 0, Direction.EAST, true).column(GRAY, 2, 3, 0, Direction.NORTH, true);
		world.apply(RetractingGaragePlanner.simulateUse(world, p(0, 1, 0), budget()));
		assertTrue(world.at(1, 3, 0).open(), "facing is not compared");
		assertFalse(world.at(2, 3, 0).open(), "another colour is another door");
		assertEquals(Part.MIDDLE, world.at(2, 1, 0).part());
	}

	@Test
	void aFillThatWouldRunOutOfTheWorldIsUnbounded()
	{
		GarageWorld world = new GarageWorld().noFloor().heights(0, 100).column(WHITE, 0, 4, 0, Direction.NORTH, false);
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateUse(world, p(0, 4, 0), budget());
		assertEquals(Simulation.Status.UNBOUNDED, sim.status());
		assertFalse(sim.ok());
	}

	@Test
	void aFillDeeperThanTheSpanLimitIsTooLarge()
	{
		GarageWorld world = new GarageWorld().noFloor().column(WHITE, 0, 4, 0, Direction.NORTH, false);
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateUse(world, p(0, 4, 0), new DoorLimits(1024, 2048, 16).budget());
		assertEquals(Simulation.Status.TOO_LARGE, sim.status());
	}

	@Test
	void anUnloadedNeighbourMakesThePlanIncomplete()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 2, 4, 0, Direction.NORTH, true).unload(p(1, 4, 0));
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateUse(world, p(0, 1, 0), budget());
		assertEquals(Simulation.Status.INCOMPLETE, sim.status());
	}

	@Test
	void redstoneAtALowerPanelLeavesAStaleMiddleBehind()
	{
		GarageWorld world = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, true);
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateNeighborChanged(world, p(0, 2, 0), true, budget());
		assertTrue(sim.opens());
		world.apply(sim);
		assertTrue(world.at(0, 4, 0).open());
		assertTrue(world.at(0, 3, 0).isAir());
		assertTrue(world.at(0, 1, 0).isAir());
		GarageCell stale = world.at(0, 2, 0);
		assertEquals(Part.MIDDLE, stale.part(), "the incoming state is written back after the toggle");
		assertTrue(stale.powered());
		assertFalse(stale.open());
	}

	@Test
	void redstoneAtTheTopLeavesItReadingClosedOverAnEmptyOpening()
	{
		GarageWorld world = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, true);
		world.apply(RetractingGaragePlanner.simulateNeighborChanged(world, p(0, 4, 0), true, budget()));
		assertFalse(world.at(0, 4, 0).open(), "the stale incoming state reverts the top's flag");
		assertTrue(world.at(0, 3, 0).isAir());
		long[] controls = { p(0, 4, 0).asLong() };
		assertFalse(RetractingGaragePlanner.verifyClosed(world, WHITE, controls), "a closed-looking top over air is not closed");
		RetractingGaragePlanner.ClosePlan plan = RetractingGaragePlanner.planClose(world, WHITE, controls, budget());
		assertEquals(Readiness.READY, plan.result());
		assertEquals(3, plan.panelsToAdd());
	}

	@Test
	void unchangedPowerIsNoOperation()
	{
		GarageWorld world = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, true);
		Simulation<GarageCell> sim = RetractingGaragePlanner.simulateNeighborChanged(world, p(0, 4, 0), false, budget());
		assertTrue(sim.writes().isEmpty());
		assertFalse(sim.opens());
	}

	@Test
	void identityIsTheSameFromAnyColumnInEitherState()
	{
		for(boolean closed : new boolean[] { true, false })
		{
			GarageWorld world = new GarageWorld().column(WHITE, 0, 4, 0, Direction.NORTH, closed).column(WHITE, 1, 5, 0, Direction.NORTH, closed).column(WHITE, 2, 6, 0, Direction.NORTH, closed);
			long[] expected = null;
			for(BlockPos start : new BlockPos[] { p(0, 4, 0), p(1, 5, 0), p(2, 6, 0) })
			{
				RetractingGaragePlanner.Resolution res = RetractingGaragePlanner.resolve(world, start, budget());
				assertEquals(DoorOutcome.RESOLVED, res.outcome(), "closed=" + closed + " from " + start);
				long[] controls = res.assembly().controls();
				Arrays.sort(controls);
				if(expected == null)
					expected = controls;
				assertArrayEquals(expected, controls, "the same three columns, closed=" + closed);
			}
			assertEquals(3, expected.length);
		}
	}

	@Test
	void membersAreExactNotTheBoundingBox()
	{
		// An L of three columns, and a fourth column one block away that is not part of it.
		GarageWorld world = new GarageWorld().column(WHITE, 0, 3, 0, Direction.NORTH, true).column(WHITE, 1, 3, 0, Direction.NORTH, true)
			.column(WHITE, 1, 3, 1, Direction.EAST, true).column(WHITE, 3, 3, 0, Direction.NORTH, true);
		RetractingGaragePlanner.Resolution res = RetractingGaragePlanner.resolve(world, p(0, 2, 0), budget());
		assertEquals(DoorOutcome.RESOLVED, res.outcome());
		long[] members = res.assembly().members();
		assertEquals(9, members.length, "three columns of a top and two panels");
		assertTrue(contains(members, p(1, 1, 1)));
		assertFalse(contains(members, p(0, 1, 1)), "the gap in the L is not a member");
		assertFalse(contains(members, p(3, 3, 0)), "a separate door one block away is not a member");
		assertEquals(p(0, 3, 0), res.assembly().anchor(), "the anchor is the clicked column's own top");
	}

	@Test
	void aStrayPanelWithoutAControlIsNotLockable()
	{
		GarageWorld world = new GarageWorld().set(p(0, 2, 0), GarageCell.garage(WHITE, Part.MIDDLE, Direction.NORTH, false, true));
		assertEquals(DoorOutcome.UNSUPPORTED_SHAPE, RetractingGaragePlanner.resolve(world, p(0, 2, 0), budget()).outcome());
	}

	@Test
	void aDoorOverTheMemberLimitIsTooLarge()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 5, 4, 0, Direction.NORTH, true);
		assertEquals(DoorOutcome.TOO_LARGE, RetractingGaragePlanner.resolve(world, p(0, 4, 0), new DoorLimits(10, 2048, 64).budget()).outcome());
		assertEquals(DoorOutcome.RESOLVED, RetractingGaragePlanner.resolve(world, p(0, 4, 0), new DoorLimits(20, 2048, 64).budget()).outcome(), "exactly at the limit is fine");
	}

	@Test
	void anUnloadedColumnMakesResolutionIncomplete()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, true).unload(p(2, 2, 0));
		assertEquals(DoorOutcome.INCOMPLETE, RetractingGaragePlanner.resolve(world, p(0, 4, 0), budget()).outcome());
	}

	@Test
	void planCloseCountsTheWorkAndRefusesWhatCannotFinish()
	{
		GarageWorld open = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, false);
		long[] controls = { p(0, 4, 0).asLong(), p(1, 4, 0).asLong(), p(2, 4, 0).asLong() };
		RetractingGaragePlanner.ClosePlan plan = RetractingGaragePlanner.planClose(open, WHITE, controls, budget());
		assertEquals(Readiness.READY, plan.result());
		assertEquals(3, plan.topsToClose().size());
		assertEquals(9, plan.panelsToAdd());

		GarageWorld closed = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, true);
		assertEquals(Readiness.ALREADY_CLOSED, RetractingGaragePlanner.planClose(closed, WHITE, controls, budget()).result());
		assertTrue(RetractingGaragePlanner.verifyClosed(closed, WHITE, controls));

		GarageWorld bottomless = new GarageWorld().noFloor().heights(0, 100).door(WHITE, 0, 3, 4, 0, Direction.NORTH, false);
		assertEquals(Readiness.OBSTRUCTED, RetractingGaragePlanner.planClose(bottomless, WHITE, controls, budget()).result());

		GarageWorld damaged = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, false).set(p(1, 4, 0), GarageCell.AIR);
		assertEquals(Readiness.INCOMPLETE, RetractingGaragePlanner.planClose(damaged, WHITE, controls, budget()).result());
	}

	@Test
	void retractionKeepsTheDoorAndOnlyDestructionMovesOrDropsIt()
	{
		GarageWorld world = new GarageWorld().door(WHITE, 0, 3, 4, 0, Direction.NORTH, true);
		RetractingGaragePlanner.Assembly assembly = RetractingGaragePlanner.resolve(world, p(1, 1, 0), budget()).assembly();
		DoorBinding binding = DoorBinding.of(RetractingGaragePlanner.PROVIDER, RetractingGaragePlanner.SCHEMA, assembly.anchor(), assembly.controls(), assembly.members(), 1, null);
		assertEquals(12, binding.memberCount());

		// An authorized opening retracts nine panels: every control survives and the members shrink to the tops.
		world.apply(RetractingGaragePlanner.simulateUse(world, p(1, 1, 0), budget()));
		long[] survivors = RetractingGaragePlanner.survivingControls(world, WHITE, binding.controls());
		assertEquals(3, survivors.length);
		DoorBinding open = binding.withSurvivingControls(survivors, RetractingGaragePlanner.currentMembers(world, WHITE, survivors, DoorLimits.DEFAULTS));
		assertNotNull(open);
		assertEquals(3, open.memberCount());
		assertEquals(binding.anchor, open.anchor, "same durable anchor");
		assertEquals(binding.revision + 1, open.revision);

		// Destroying the anchor's own control moves the anchor to a surviving control; the record is unchanged otherwise.
		world.set(p(1, 4, 0), GarageCell.AIR);
		long[] fewer = RetractingGaragePlanner.survivingControls(world, WHITE, open.controls());
		DoorBinding shrunk = open.withSurvivingControls(fewer, RetractingGaragePlanner.currentMembers(world, WHITE, fewer, DoorLimits.DEFAULTS));
		assertEquals(2, shrunk.controlCount());
		assertTrue(shrunk.isControl(shrunk.anchor));

		// Only when no control survives is the door gone.
		world.set(p(0, 4, 0), GarageCell.AIR).set(p(2, 4, 0), GarageCell.AIR);
		assertEquals(0, RetractingGaragePlanner.survivingControls(world, WHITE, shrunk.controls()).length);
		assertNull(shrunk.withSurvivingControls(new long[0], new long[0]));
	}

	@Test
	void aReplacementBlockAtAnOldControlIsNotAdopted()
	{
		DoorBinding binding = DoorBinding.of(RetractingGaragePlanner.PROVIDER, 1, p(0, 4, 0), new long[] { p(0, 4, 0).asLong() }, new long[0], 1, null);
		// A brand-new position offered as a "survivor" is ignored: only existing controls can survive.
		assertNull(binding.withSurvivingControls(new long[] { p(5, 4, 0).asLong() }, new long[0]));
	}

	@Test
	void anUpgradedPersistentDoorResolvesWholeUnderTheRetractingRules()
	{
		// A 1.1.2 door after updating to 1.1.5: its old "bottom" panels load with 1.1.5's default part, top. The climb
		// still finds each column's real top, and every old panel is a member, so the binding can be migrated.
		GarageWorld world = new GarageWorld();
		for(int x = 0; x < 3; ++x)
		{
			world.set(p(x, 4, 0), GarageCell.garage(WHITE, Part.TOP, Direction.NORTH, false, false));
			world.set(p(x, 3, 0), GarageCell.garage(WHITE, Part.MIDDLE, Direction.NORTH, false, false));
			world.set(p(x, 2, 0), GarageCell.garage(WHITE, Part.MIDDLE, Direction.NORTH, false, false));
			world.set(p(x, 1, 0), GarageCell.garage(WHITE, Part.TOP, Direction.NORTH, false, false));
		}
		RetractingGaragePlanner.Resolution res = RetractingGaragePlanner.resolve(world, p(1, 1, 0), budget());
		assertEquals(DoorOutcome.RESOLVED, res.outcome());
		long[] members = res.assembly().members();
		for(int x = 0; x < 3; ++x)
			for(int y = 1; y <= 4; ++y)
				assertTrue(contains(members, p(x, y, 0)), "old panel " + x + "," + y + " is a member");
		assertEquals(3, res.assembly().controls().length, "the real tops are the controls");
	}

	private static boolean contains(long[] positions, BlockPos pos)
	{
		long packed = pos.asLong();
		for(long p : positions)
			if(p == packed)
				return true;
		return false;
	}
}
