package melonslise.locks.common.compat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.LootrChestSplit.Half;
import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * A lock over a vanilla double chest that Lootr converted into two independent chests becomes one lock per chest; every
 * other two-block record keeps its shape. Pure data, no Bootstrap.
 */
public class LootrChestSplitTest
{
	private static Half lootr()
	{
		// Lootr places every chest as SINGLE and never joins it.
		return new Half(true, true, ChestType.SINGLE, Direction.NORTH);
	}

	private static Half vanilla(ChestType type)
	{
		return new Half(true, false, type, Direction.NORTH);
	}

	private static final Half NOT_A_CHEST = new Half(false, false, null, null);

	@Test
	void pairAcceptsTwoHorizontalNeighboursOnly()
	{
		BlockPos a = new BlockPos(10, 64, -3);
		assertArrayEquals(new BlockPos[] { a, a.east() }, LootrChestSplit.pair(new Cuboid6i(a, a.east())));
		assertArrayEquals(new BlockPos[] { a.north(), a }, LootrChestSplit.pair(new Cuboid6i(a, a.north())));
		// A door's two vertical halves, a single block and a larger selection are never chest pairs.
		assertNull(LootrChestSplit.pair(new Cuboid6i(a, a.above())));
		assertNull(LootrChestSplit.pair(new Cuboid6i(a, a)));
		assertNull(LootrChestSplit.pair(new Cuboid6i(a, a.east(2))));
		assertNull(LootrChestSplit.pair(new Cuboid6i(a, a.east().south())));
	}

	@Test
	void twoLootrChestsSplit()
	{
		assertTrue(LootrChestSplit.shouldSplit(lootr(), lootr(), true));
	}

	@Test
	void halfConvertedPairSplits()
	{
		// Lootr converts one block at a time: the other half is a vanilla chest that the removal already made SINGLE.
		assertTrue(LootrChestSplit.shouldSplit(lootr(), vanilla(ChestType.SINGLE), false));
		assertTrue(LootrChestSplit.shouldSplit(vanilla(ChestType.SINGLE), lootr(), false));
	}

	@Test
	void ordinaryChestsKeepTheirLock()
	{
		// A joined vanilla double chest stays one target, in a Lootr pack or not.
		assertFalse(LootrChestSplit.shouldSplit(vanilla(ChestType.LEFT), vanilla(ChestType.RIGHT), true));
		// Two ordinary single chests under one manual lock are the player's own choice.
		assertFalse(LootrChestSplit.shouldSplit(vanilla(ChestType.SINGLE), vanilla(ChestType.SINGLE), true));
	}

	@Test
	void lootrChestBesideAnotherBlockKeepsItsLock()
	{
		assertFalse(LootrChestSplit.shouldSplit(lootr(), NOT_A_CHEST, false));
		assertFalse(LootrChestSplit.shouldSplit(NOT_A_CHEST, lootr(), false));
	}

	@Test
	void aJoinedLootrPairWouldStayJoined()
	{
		// Lootr never builds one, but a block that really is joined to its partner is one chest and is never split.
		Half left = new Half(true, true, ChestType.LEFT, Direction.NORTH), right = new Half(true, true, ChestType.RIGHT, Direction.NORTH);
		assertFalse(LootrChestSplit.shouldSplit(left, right, true));
		assertTrue(LootrChestSplit.shouldSplit(left, right, false));
	}
}
