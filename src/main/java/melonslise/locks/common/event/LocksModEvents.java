package melonslise.locks.common.event;

import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.capability.ISelection;
import melonslise.locks.common.capability.PendingGeneratedLocks;
import melonslise.locks.common.compat.CarryOnCompat;
import melonslise.locks.common.compat.CuriosHelper;
import melonslise.locks.common.compat.RespawningStructuresCompat;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.init.LocksNetwork;
import melonslise.locks.common.steel.NativeSteelCondition;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import melonslise.locks.common.enchantment.EnchantmentPolicy;

@Mod.EventBusSubscriber(modid = Locks.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class LocksModEvents
{
	private LocksModEvents() {}

	@SubscribeEvent
	public static void onSetup(FMLCommonSetupEvent e)
	{
		LocksNetwork.register();
		// Recipe condition serializers must be registered before the first datapack load; enqueueWork keeps it
		// on the main thread as CraftingHelper's registry is not thread-safe.
		e.enqueueWork(() -> CraftingHelper.register(NativeSteelCondition.Serializer.INSTANCE));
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
				melonslise.locks.common.capability.LockStateListeners.register(melonslise.locks.common.compat.create.CreateVaultLocks::onLockChanged);
		});
	}

	@SubscribeEvent
	public static void onRegisterCaps(RegisterCapabilitiesEvent event)
	{
		event.register(ILockableHandler.class);
		event.register(ILockableStorage.class);
		event.register(ISelection.class);
		event.register(PendingGeneratedLocks.class);
	}

	// Fires for Loading, Reloading (file edits, and the copy a client receives from the server it joins) and Unloading.
	// /reload does not re-read TOML files: it only rebuilds datapack state.
	@SubscribeEvent
	public static void onConfigLoad(ModConfigEvent e)
	{
		boolean unloading = e instanceof ModConfigEvent.Unloading;
		if(e.getConfig().getSpec() == LocksConfig.SPEC && !unloading)
		{
			LocksConfig.init();
			if (LockTypeRegistry.isLoaded())
				LockTypeRegistry.resetStats();
		}
		if(e.getConfig().getSpec() == LocksServerConfig.SPEC)
		{
			if(unloading)
			{
				// The world closed or the client left the server: never let its enchantment policy leak into the
				// next world opened in this session.
				EnchantmentPolicy.reset();
				return;
			}
			LocksServerConfig.init();
			EnchantmentPolicy.rebuildFromConfig();
		}
	}
}
