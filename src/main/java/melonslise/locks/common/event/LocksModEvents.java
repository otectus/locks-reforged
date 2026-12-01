package melonslise.locks.common.event;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.CarryOnCompat;
import melonslise.locks.common.compat.CuriosHelper;
import melonslise.locks.common.compat.RespawningStructuresCompat;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LockTypeRegistry;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import melonslise.locks.common.enchantment.EnchantmentPolicy;

/*
 * Mod-bus lifecycle. FMLCommonSetupEvent and ModConfigEvent are both IModBusEvents, so @EventBusSubscriber routes
 * them to the mod bus on its own.
 *
 * Networking is registered from RegisterPayloadHandlersEvent (LocksNetwork) and capabilities from
 * RegisterCapabilitiesEvent (LocksCapabilities), so neither is set up here any more. The recipe condition
 * serializer is a registry entry now (LocksConditions) instead of a CraftingHelper.register call.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksModEvents
{
	private LocksModEvents() {}

	@SubscribeEvent
	public static void onSetup(FMLCommonSetupEvent e)
	{
		e.enqueueWork(CuriosHelper::init);
		e.enqueueWork(RespawningStructuresCompat::init);
		e.enqueueWork(CarryOnCompat::init);
		e.enqueueWork(melonslise.locks.common.compat.door.CreateMovementCompat::register);
		e.enqueueWork(() ->
		{
			// Apply every accepted Create hook now, so the support decision and the startup report rest on confirmed hooks.
			melonslise.locks.common.compat.create.CreateCompat.confirmHooks();
			melonslise.locks.common.compat.create.CreateCompat.logStartupSummary();
			if(melonslise.locks.common.compat.create.CreateCompat.installed())
				melonslise.locks.common.storage.LockStateListeners.register(melonslise.locks.common.compat.create.CreateVaultLocks::onLockChanged);
		});
	}

	@SubscribeEvent
	public static void onConfigLoad(ModConfigEvent.Loading e)
	{
		onConfigChanged(e);
	}

	@SubscribeEvent
	public static void onConfigReload(ModConfigEvent.Reloading e)
	{
		onConfigChanged(e);
	}

	// The world closed or the client left the server: never let its enchantment policy leak into the next world
	// opened in this session.
	@SubscribeEvent
	public static void onConfigUnload(ModConfigEvent.Unloading e)
	{
		if(e.getConfig().getSpec() == LocksServerConfig.SPEC)
			EnchantmentPolicy.reset();
	}

	// ModConfigEvent no longer has a single postable base type to subscribe to, so Loading and Reloading are
	// separate handlers over the same body. getSpec() identifies which of our three specs was (re)loaded. Reloading
	// covers file edits and the copy a client receives from the server it joins; /reload does not re-read TOML files.
	private static void onConfigChanged(ModConfigEvent e)
	{
		if(e.getConfig().getSpec() == LocksConfig.SPEC)
		{
			LocksConfig.init();
			if (LockTypeRegistry.isLoaded())
				LockTypeRegistry.resetStats();
		}
		if(e.getConfig().getSpec() == LocksServerConfig.SPEC)
		{
			LocksServerConfig.init();
			EnchantmentPolicy.rebuildFromConfig();
		}
	}
}
