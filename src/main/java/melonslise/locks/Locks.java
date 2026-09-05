package melonslise.locks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.init.LocksBlocks;
import melonslise.locks.common.init.LocksCreativeTabs;
import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.init.LocksFeatures;
import melonslise.locks.common.init.LocksItems;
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
		// Phase 6: container.registerConfig(Type.SERVER/COMMON/CLIENT, ...)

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
	}
}
