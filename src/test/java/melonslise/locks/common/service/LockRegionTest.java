package melonslise.locks.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;

/**
 * Region selection for {@code /locks area}. Endpoints are inclusive and order-independent like vanilla's area
 * commands, sizes use checked long arithmetic, and only records wholly inside the region are ever acted on — a lock
 * that crosses the boundary must be reported, never silently changed. Pure integer math, no Bootstrap.
 */
public class LockRegionTest
{
	private static Cuboid6i block(int x, int y, int z)
	{
		return new Cuboid6i(new BlockPos(x, y, z), new BlockPos(x, y, z));
	}

	@Test
	void endpointsAreInclusiveAndOrderIndependent()
	{
		LockRegion a = LockRegion.between(10, 64, -5, 12, 66, -3);
		LockRegion b = LockRegion.between(12, 66, -3, 10, 64, -5);
		assertEquals(a.toString(), b.toString());
		assertEquals(27L, a.volume(), "3 x 3 x 3 blocks, both corners included");
		assertTrue(a.contains(block(10, 64, -5)), "the min corner block is inside");
		assertTrue(a.contains(block(12, 66, -3)), "the max corner block is inside");
		assertFalse(a.contains(block(13, 66, -3)));
	}

	@Test
	void singleBlockRegion()
	{
		LockRegion r = LockRegion.between(0, 0, 0, 0, 0, 0);
		assertEquals(1L, r.volume());
		assertEquals(1L, r.chunkCount());
		assertTrue(r.contains(block(0, 0, 0)));
	}

	@Test
	void negativeCoordinatesMapToTheRightChunks()
	{
		// -1 is in chunk -1 and -16 is in chunk -1; -17 is in chunk -2. Division would round toward zero and be wrong.
		LockRegion r = LockRegion.between(-17, 0, -1, -16, 0, -1);
		assertEquals(-2, r.minChunkX());
		assertEquals(-1, r.maxChunkX());
		assertEquals(-1, r.minChunkZ());
		assertEquals(-1, r.maxChunkZ());
		assertEquals(2L, r.chunkCount());
	}

	@Test
	void chunkEdgesAreExact()
	{
		assertEquals(1L, LockRegion.between(0, 0, 0, 15, 0, 15).chunkCount(), "0..15 is exactly one chunk");
		assertEquals(4L, LockRegion.between(0, 0, 0, 16, 0, 16).chunkCount(), "16 starts the next chunk on both axes");
		assertEquals(4L, LockRegion.between(-16, 0, -16, 15, 0, 15).chunkCount());
	}

	@Test
	void volumeUsesCheckedLongArithmetic()
	{
		// A world-border-wide column overflows an int volume many times over.
		LockRegion huge = LockRegion.between(-30_000_000, -64, -30_000_000, 30_000_000, 319, 30_000_000);
		long expected = 60_000_001L * 384L * 60_000_001L;
		assertEquals(expected, huge.volume());
		assertTrue(huge.volume() > Integer.MAX_VALUE);
		assertEquals(LockRegion.BudgetCheck.VOLUME_EXCEEDED, huge.checkBudget(1_048_576L, 64L));
	}

	@Test
	void budgetsAreCheckedVolumeFirstThenChunks()
	{
		LockRegion r = LockRegion.between(0, 0, 0, 255, 0, 255); // 65536 blocks, 256 chunks
		assertEquals(LockRegion.BudgetCheck.CHUNKS_EXCEEDED, r.checkBudget(1_048_576L, 64L));
		assertEquals(LockRegion.BudgetCheck.OK, r.checkBudget(1_048_576L, 256L));
		assertEquals(LockRegion.BudgetCheck.VOLUME_EXCEEDED, r.checkBudget(65_535L, 256L));
	}

	@Test
	void containedVersusBoundaryRecords()
	{
		LockRegion r = LockRegion.between(0, 60, 0, 9, 70, 9);
		Cuboid6i inside = new Cuboid6i(new BlockPos(1, 64, 1), new BlockPos(2, 64, 1)); // a double chest inside
		Cuboid6i straddling = new Cuboid6i(new BlockPos(9, 64, 4), new BlockPos(10, 64, 4)); // half in, half out
		Cuboid6i outside = block(20, 64, 4);
		assertTrue(r.contains(inside));
		assertFalse(r.straddles(inside));
		assertFalse(r.contains(straddling), "a record crossing the boundary is never treated as contained");
		assertTrue(r.straddles(straddling));
		assertFalse(r.intersects(outside));
		assertFalse(r.straddles(outside));
	}

	@Test
	void doorLeafTouchingTheTopFaceIsBoundary()
	{
		LockRegion r = LockRegion.between(0, 64, 0, 5, 64, 5); // a one-block-high slice
		Cuboid6i door = new Cuboid6i(new BlockPos(2, 64, 2), new BlockPos(2, 65, 2));
		assertTrue(r.straddles(door), "the upper half is outside the slice, so the leaf must not be changed");
	}

	@Test
	void theRegionAsACuboidKeepsItsInclusiveCorners()
	{
		LockRegion region = LockRegion.between(5, 70, -3, -2, 64, 4);
		Cuboid6i box = region.toCuboid();
		assertEquals(new Cuboid6i(-2, 64, -3, 6, 71, 5), box);
		assertEquals(region.volume(), box.volume());
	}

	@Test
	void recordsCrossingTheEdgeIntersectAndAreReportedAsBoundary()
	{
		LockRegion region = LockRegion.between(0, 0, 0, 15, 15, 15);
		// A double chest whose far half sits just outside the selected region.
		Cuboid6i crossing = new Cuboid6i(15, 5, 5, 17, 6, 6);
		assertTrue(region.intersects(crossing), "area commands act on it whole");
		assertTrue(region.straddles(crossing));
		Cuboid6i outside = new Cuboid6i(16, 5, 5, 18, 6, 6);
		assertFalse(region.intersects(outside));
	}
}
