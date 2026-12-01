package melonslise.locks.common.worldgen.locks;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Pure joined-chest geometry over the vanilla chest properties, shared by the target resolver and the generated
 * container classifier: which way the other half lies, which half owns the pair, and which blocks one lock covers.
 * Kept free of block states so it is unit-tested without Bootstrap.
 *
 * <p>A joined double chest is one target, owned by its {@link ChestType#LEFT} half: its canonical anchor is the left
 * half whichever half is offered, so both halves (and both chunks, when the pair crosses a chunk border) name the same
 * target and dedupe to one lock.
 */
public final class ChestGeometry
{
	private ChestGeometry() {}

	/** The direction from a joined half to its partner, exactly as {@code ChestBlock#getConnectedDirection}. */
	public static Direction towardsPartner(Direction facing, ChestType type)
	{
		return type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise();
	}

	public static BlockPos partner(BlockPos pos, Direction facing, ChestType type)
	{
		return pos.relative(towardsPartner(facing, type));
	}

	/** Whether this half owns the target it belongs to: a single chest, or the left half of a pair. */
	public static boolean owns(ChestType type)
	{
		return type != ChestType.RIGHT;
	}

	/** The owning position of the target this half belongs to. */
	public static BlockPos canonical(BlockPos pos, Direction facing, ChestType type)
	{
		return owns(type) ? pos.immutable() : partner(pos, facing, type).immutable();
	}

	/**
	 * Whether a neighbouring half really is the other half of this one: the opposite type, the same facing. Callers also
	 * require the same block. A single chest, or a half that points elsewhere, stays an independent container.
	 */
	public static boolean matches(ChestType type, Direction facing, ChestType partnerType, Direction partnerFacing)
	{
		return type != ChestType.SINGLE && partnerType == type.getOpposite() && partnerFacing == facing;
	}

	/** The blocks one lock on this chest covers: the chest itself, or both halves of a pair. */
	public static Cuboid6i footprint(BlockPos pos, Direction facing, ChestType type)
	{
		return type == ChestType.SINGLE ? new Cuboid6i(pos, pos) : new Cuboid6i(pos, partner(pos, facing, type));
	}
}
