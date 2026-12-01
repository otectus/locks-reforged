package melonslise.locks.common.service;

import melonslise.locks.common.util.Cuboid6i;

/**
 * An operator-selected region of blocks, expressed with <b>inclusive</b> block coordinates on both ends — the way
 * {@code /fill} and every other vanilla area command reads two positions. Pure integer math, no Minecraft runtime.
 *
 * <p>{@link Cuboid6i} stores an exclusive upper corner, so every conversion between the two lives here and nowhere
 * else. Sizes are computed in checked {@code long} arithmetic: a region spanning the world border on all three axes
 * overflows an {@code int} volume long before it reaches any configured budget.
 */
public final class LockRegion
{
	public final int minX, minY, minZ, maxX, maxY, maxZ;

	private LockRegion(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
	{
		this.minX = minX;
		this.minY = minY;
		this.minZ = minZ;
		this.maxX = maxX;
		this.maxY = maxY;
		this.maxZ = maxZ;
	}

	/** The region between two corner blocks, in either order. Both corners are inside the region. */
	public static LockRegion between(int x1, int y1, int z1, int x2, int y2, int z2)
	{
		return new LockRegion(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2), Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
	}

	/** Number of blocks in the region. Never overflows: the widest possible int box fits in a long. */
	public long volume()
	{
		long dx = (long) this.maxX - this.minX + 1L;
		long dy = (long) this.maxY - this.minY + 1L;
		long dz = (long) this.maxZ - this.minZ + 1L;
		return Math.multiplyExact(Math.multiplyExact(dx, dy), dz);
	}

	public int minChunkX()
	{
		return this.minX >> 4;
	}

	public int maxChunkX()
	{
		return this.maxX >> 4;
	}

	public int minChunkZ()
	{
		return this.minZ >> 4;
	}

	public int maxChunkZ()
	{
		return this.maxZ >> 4;
	}

	/** Number of chunk columns the region touches. Arithmetic shift is floor division, so negatives are exact. */
	public long chunkCount()
	{
		long cx = (long) this.maxChunkX() - this.minChunkX() + 1L;
		long cz = (long) this.maxChunkZ() - this.minChunkZ() + 1L;
		return Math.multiplyExact(cx, cz);
	}

	/** Whether the whole protected volume of {@code bb} lies inside this region. */
	public boolean contains(Cuboid6i bb)
	{
		return bb.x1 >= this.minX && bb.y1 >= this.minY && bb.z1 >= this.minZ
			&& (long) bb.x2 - 1L <= this.maxX && (long) bb.y2 - 1L <= this.maxY && (long) bb.z2 - 1L <= this.maxZ;
	}

	/** Whether {@code bb} shares at least one block with this region. */
	public boolean intersects(Cuboid6i bb)
	{
		return bb.x1 <= this.maxX && (long) bb.x2 - 1L >= this.minX
			&& bb.y1 <= this.maxY && (long) bb.y2 - 1L >= this.minY
			&& bb.z1 <= this.maxZ && (long) bb.z2 - 1L >= this.minZ;
	}

	/** A record that only partly overlaps the region: area commands act on it whole, after checking its whole footprint. */
	public boolean straddles(Cuboid6i bb)
	{
		return this.intersects(bb) && !this.contains(bb);
	}

	/** The region as a {@link Cuboid6i}, whose upper corner is exclusive. Callers check world bounds first. */
	public Cuboid6i toCuboid()
	{
		return new Cuboid6i(this.minX, this.minY, this.minZ, this.maxX + 1, this.maxY + 1, this.maxZ + 1);
	}

	public enum BudgetCheck
	{
		OK,
		VOLUME_EXCEEDED,
		CHUNKS_EXCEEDED
	}

	/** Checks the region against the configured volume and chunk budgets, in that order. */
	public BudgetCheck checkBudget(long maxVolume, long maxChunks)
	{
		if(this.volume() > maxVolume)
			return BudgetCheck.VOLUME_EXCEEDED;
		if(this.chunkCount() > maxChunks)
			return BudgetCheck.CHUNKS_EXCEEDED;
		return BudgetCheck.OK;
	}

	@Override
	public String toString()
	{
		return "[" + this.minX + " " + this.minY + " " + this.minZ + " .. " + this.maxX + " " + this.maxY + " " + this.maxZ + "]";
	}
}
