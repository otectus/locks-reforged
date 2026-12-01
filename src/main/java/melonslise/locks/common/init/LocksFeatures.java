package melonslise.locks.common.init;

import melonslise.locks.Locks;
import melonslise.locks.common.worldgen.LockChestsFeature;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import melonslise.locks.common.worldgen.LockDoorsFeature;

public final class LocksFeatures
{
	public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, Locks.ID);

	// lock_chests also locks barrels; the id predates them and is kept so existing datapacks keep working.
	public static final DeferredHolder<Feature<?>, LockChestsFeature>
		LOCK_CHESTS = FEATURES.register("lock_chests", () -> new LockChestsFeature(NoneFeatureConfiguration.CODEC));
	public static final DeferredHolder<Feature<?>, LockDoorsFeature>
		LOCK_DOORS = FEATURES.register("lock_doors", () -> new LockDoorsFeature(NoneFeatureConfiguration.CODEC));

	private LocksFeatures() {}

	public static void register(IEventBus modBus)
	{
		FEATURES.register(modBus);
	}
}
