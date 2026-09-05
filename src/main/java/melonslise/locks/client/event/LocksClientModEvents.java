package melonslise.locks.client.event;

import melonslise.locks.Locks;
import melonslise.locks.client.init.LocksItemModelsProperties;
import melonslise.locks.client.init.LocksScreens;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/*
 * Every event here implements IModBusEvent, so the annotation routes them to the mod bus on its own; the
 * deprecated bus= attribute is not set anywhere in this port.
 */
@EventBusSubscriber(modid = Locks.ID, value = Dist.CLIENT)
public final class LocksClientModEvents
{
	private LocksClientModEvents() {}

	@SubscribeEvent
	public static void onSetup(FMLClientSetupEvent e)
	{
		// Screens moved to their own event; only the item model properties are left for setup, and those touch
		// the shared ItemProperties map, so they go through enqueueWork.
		e.enqueueWork(LocksItemModelsProperties::register);
	}

	@SubscribeEvent
	public static void onRegisterScreens(RegisterMenuScreensEvent e)
	{
		LocksScreens.register(e);
	}

	@SubscribeEvent
	public static void onRegisterLayers(RegisterGuiLayersEvent e)
	{
		// RenderGuiOverlayEvent.Pre is gone. The 1.20.1 code drew the lock tooltip during the HOTBAR overlay's
		// Pre phase; a layer registered directly above the hotbar reproduces that position in the draw order.
		e.registerAbove(VanillaGuiLayers.HOTBAR, Locks.id("lock_tooltip"), LocksClientGameEvents::renderLockTooltipLayer);
	}
}
