package melonslise.locks.common.worldgen;

import com.mojang.serialization.Codec;

import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.service.LockTargetResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Locks generated containers — chests and barrels — at the positions {@link ChestPlacement} offers. Registered as
 * {@code locks:lock_chests} and placed at {@code top_layer_modification}, the last decoration step, so every structure
 * piece of the chunk is already in place. The id is kept from the chest-only versions for datapack compatibility.
 */
public class LockChestsFeature extends Feature<NoneFeatureConfiguration>
{
	public LockChestsFeature(Codec<NoneFeatureConfiguration> codec)
	{
		super(codec);
	}

	@Override
	public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context)
	{
		WorldGenLevel world = context.level();
		BlockPos pos = context.origin();
		GeneratedLocks.Attempt attempt = GeneratedLocks.tryContainer(world, world.getLevel(), pos, context.random(), LocksConfig.generation(),
			LockTargetResolver.Mode.GENERATION, bounds -> GeneratedLocks.hasLockDuringGeneration(world, bounds));
		if (attempt.lockable() == null)
		{
			GeneratedLocks.logRejection("container", pos, attempt.rejection());
			return false;
		}
		GeneratedLocks.registerDuringGeneration(world, attempt.lockable());
		GeneratedLocks.logGenerated(attempt);
		return true;
	}
}
