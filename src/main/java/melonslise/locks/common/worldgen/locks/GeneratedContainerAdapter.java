package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Teaches generated-lock discovery one kind of container: which blocks it covers, how to read its loot facts, and its
 * footprint. Locks Reforged ships adapters for vanilla chests, trapped chests and barrels, for modded containers built
 * on the vanilla chest and barrel, and an opt-in one for Lootr. Another mod can add one for its own containers with
 * {@link LocksGeneratedContainers#registerAdapter}, without Locks Reforged depending on it.
 *
 * <p>An adapter must stay conservative: claim only real treasure containers, never an arbitrary block just because it
 * stores items. Every method may run on a world-generation worker thread, and must never unpack a loot table, load a
 * chunk or change the world.
 */
public interface GeneratedContainerAdapter
{
	/** A stable id for diagnostics, e.g. {@code somemod:crate}. */
	String id();

	/**
	 * Whether this block belongs to another mod, so that 'Enable Modded Container Adapters' governs it. Vanilla blocks
	 * and blocks a datapack listed explicitly in a Locks Reforged tag are not modded in this sense.
	 */
	boolean modded(BlockState state);

	/** Cheap, state-only test: whether this adapter handles the block at all. */
	boolean claims(BlockState state);

	/** The generation category whose switch and chance apply. */
	LockGenerationPolicy.TargetKind kind(BlockState state);

	/** Whether the block counts as a trapped chest for 'Generate Trapped Chest Locks'. */
	default boolean trapped(BlockState state)
	{
		return false;
	}

	/**
	 * Whether items stored without a loot table can be generated treasure. False for per-player containers, whose
	 * shared inventory says nothing about anyone's loot.
	 */
	default boolean trustsStoredItems()
	{
		return true;
	}

	/**
	 * The container's loot facts, from its live block entity or, when the chunk has not created one yet, from its
	 * pending block-entity NBT. Null when this is not a loot container after all.
	 *
	 * @param live    the block entity, never created or promoted for this call; may be null
	 * @param pending the pending NBT when there is no live block entity; may be null
	 */
	@Nullable
	ContainerContents read(BlockState state, BlockPos pos, @Nullable BlockEntity live, @Nullable CompoundTag pending);

	/** The canonical target and footprint. The default covers vanilla-shaped chests and single-block containers. */
	default LockTargetResolver.Resolution resolve(BlockGetter access, BlockPos pos, LockTargetResolver.Mode mode)
	{
		return LockTargetResolver.resolveGeometry(access, pos, mode);
	}
}
