package melonslise.locks.common.worldgen;

import com.mojang.serialization.Codec;

import melonslise.locks.common.worldgen.locks.GeneratedLockCoordinator;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Locks generated containers — chests and barrels — at the positions {@link ChestPlacement} offers. Registered as
 * {@code locks:lock_chests} and placed at {@code top_layer_modification}, the last decoration step, so every structure
 * piece of the chunk is already in place. The id is kept from the chest-only versions for datapack compatibility.
 *
 * <p>This is the early path. Classification, valuation, selection and commit are the shared
 * {@link GeneratedLockCoordinator} service, which the new-chunk finalizer and structure respawns also use; the
 * finalizer catches what this pass cannot see, such as containers another mod's feature adds to the chunk afterwards.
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
		return GeneratedLockCoordinator.placeFeature(world, context.origin(), context.random());
	}
}
