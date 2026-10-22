package melonslise.locks.common.worldgen;

import java.util.stream.Stream;

import com.mojang.serialization.Codec;

import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksPlacements;
import melonslise.locks.common.service.LockTargetResolver;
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
 * is kept so existing datapacks keep working). Yields the position of every block entity in the chunk that could be
 * a chest or barrel target; {@link LockChestsFeature} then applies the full generation policy to each one.
 *
 * <p>Only the owning half of a joined double chest is offered, so the chunk holding the other half never rolls the
 * same chest again. With chest and barrel generation both off, or in an excluded dimension, the block-entity scan is
 * skipped entirely.
 */
public class ChestPlacement extends PlacementModifier
{
	public static final Codec<ChestPlacement> CODEC = Codec.unit(ChestPlacement::new);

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
		return allBEPos.stream().filter(tePos -> isCandidate(config, level.getBlockState(tePos)));
	}

	private static boolean isCandidate(GenerationConfig config, BlockState state)
	{
		if (state.hasProperty(ChestBlock.TYPE))
			return config.settings().chests()
				&& LockGenerationPolicy.ownsChest(state.getValue(ChestBlock.TYPE) == ChestType.SINGLE, state.getValue(ChestBlock.TYPE) == ChestType.LEFT,
					LockTargetResolver.isLootrTarget(state));
		return config.settings().barrels() && LockTargetResolver.isBarrel(state);
	}

	@Override
	public PlacementModifierType<?> type()
	{
		return LocksPlacements.CHEST.get();
	}
}
