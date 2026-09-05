package melonslise.locks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

import melonslise.locks.common.config.LocksClientConfig;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.init.LocksBlocks;
import melonslise.locks.common.init.LocksConditions;
import melonslise.locks.common.init.LocksCreativeTabs;
import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.init.LocksFeatures;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.init.LocksLootModifiers;
import melonslise.locks.common.init.LocksMenuTypes;
import melonslise.locks.common.init.LocksPlacements;
import melonslise.locks.common.init.LocksRecipeSerializers;
import melonslise.locks.common.init.LocksSoundEvents;

@Mod(Locks.ID)
public final class Locks
{
	public static final String ID = "locks";

	public static final Logger LOGGER = LogManager.getLogger();

	public static ResourceLocation id(String path)
	{
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}

	public Locks(IEventBus modBus, ModContainer container)
	{
		// File names are stated explicitly and match the 1.20.1 defaults, so an upgraded instance keeps loading
		// its existing locks-server/common/client.toml instead of silently resetting to defaults (doc §75).
		container.registerConfig(ModConfig.Type.SERVER, LocksServerConfig.SPEC, "locks-server.toml");
		container.registerConfig(ModConfig.Type.COMMON, LocksConfig.SPEC, "locks-common.toml");
		container.registerConfig(ModConfig.Type.CLIENT, LocksClientConfig.SPEC, "locks-client.toml");

		LocksBlocks.register(modBus);
		LocksItems.register(modBus);
		LocksDataComponents.register(modBus);
		LocksSoundEvents.register(modBus);
		LocksPlacements.register(modBus);
		LocksFeatures.register(modBus);
		LocksMenuTypes.register(modBus);
		LocksRecipeSerializers.register(modBus);
		LocksCreativeTabs.register(modBus);
		LocksAttachments.register(modBus);
		LocksConditions.register(modBus);
		LocksLootModifiers.register(modBus);
	}
}
