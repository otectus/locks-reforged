package melonslise.locks.common.init;

import melonslise.locks.Locks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class LocksFeatures
{
	public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, Locks.ID);

	// Phase 2 stub: LockChestsFeature needs Lockable / LocksUtil / chunk lockable storage, which land with the
	// storage rework. Registering a no-op feature keeps the registry name locks:lock_chests alive so the
	// configured/placed feature JSON still resolves.
	public static final DeferredHolder<Feature<?>, Feature<NoneFeatureConfiguration>>
		LOCK_CHESTS = FEATURES.register("lock_chests", () -> new Feature<NoneFeatureConfiguration>(NoneFeatureConfiguration.CODEC)
		{
			@Override
			public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context)
			{
				return false;
			}
		});

	private LocksFeatures() {}

	public static void register(IEventBus modBus)
	{
		FEATURES.register(modBus);
	}
}
