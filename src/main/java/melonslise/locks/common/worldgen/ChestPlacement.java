package melonslise.locks.common.worldgen;

import java.util.stream.Stream;

import com.mojang.serialization.MapCodec;

import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksPlacements;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.worldgen.locks.ContainerAdapters;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/**
 * Candidate discovery for generated container locks (registered as {@code locks:chest} — the id predates barrels and
 * is kept so existing datapacks keep working). Yields the position of every block entity in the chunk whose block a
 * generated-container adapter claims, including pending block-entity data the chunk has not turned into a block entity
 * yet; {@link LockChestsFeature} then applies the shared classification and generation policy to each one, which
 * records exactly why any of them stays unlocked.
 *
 * <p>Only the owning half of a joined double chest is offered, so the chunk holding the other half never rolls the
 * same chest again. With container generation off, or in an excluded dimension, the block-entity scan is skipped
 * entirely.
 */
public class ChestPlacement extends PlacementModifier
{
	public static final MapCodec<ChestPlacement> CODEC = MapCodec.unit(ChestPlacement::new);

	public ChestPlacement() {}

	@Override
	public Stream<BlockPos> getPositions(PlacementContext context, RandomSource rng, BlockPos pos)
	{
		GenerationConfig config = LocksConfig.generation();
		if (!config.anyContainers())
			return Stream.empty();
		WorldGenLevel level = context.getLevel();
		if (GeneratedLocks.dimensionExcluded(config, level.getLevel()))
			return Stream.empty();
		var allBEPos = level.getChunk(pos).getBlockEntitiesPos();
		// Most chunks have no block entities — skip building the filter stream entirely.
		if (allBEPos.isEmpty())
			return Stream.empty();
		return allBEPos.stream().filter(tePos -> isCandidate(level.getBlockState(tePos)));
	}

	private static boolean isCandidate(BlockState state)
	{
		if (ContainerAdapters.find(state) == null)
			return false;
		if (state.hasProperty(ChestBlock.TYPE) && state.hasProperty(ChestBlock.FACING))
			return LockGenerationPolicy.ownsChest(state.getValue(ChestBlock.TYPE) == ChestType.SINGLE, state.getValue(ChestBlock.TYPE) == ChestType.LEFT,
				LockTargetResolver.isLootrTarget(state));
		return true;
	}

	@Override
	public PlacementModifierType<?> type()
	{
		return LocksPlacements.CHEST.get();
	}
}
