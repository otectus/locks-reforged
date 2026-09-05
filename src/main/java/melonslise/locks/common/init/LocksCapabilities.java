package melonslise.locks.common.init;

import melonslise.locks.Locks;
import melonslise.locks.common.item.KeyRingItem;
import melonslise.locks.common.storage.KeyRingInventory;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/*
 * NeoForge resolves capabilities externally, so the key ring no longer overrides initCapabilities: the handler is
 * registered here instead. RegisterCapabilitiesEvent is an IModBusEvent, so @EventBusSubscriber routes it to the
 * mod bus on its own.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksCapabilities
{
	private LocksCapabilities() {}

	@SubscribeEvent
	public static void registerCapabilities(RegisterCapabilitiesEvent event)
	{
		KeyRingItem keyRing = (KeyRingItem) LocksItems.KEY_RING.get();
		event.registerItem(Capabilities.ItemHandler.ITEM, (stack, ctx) -> new KeyRingInventory(stack, keyRing.rows, 9), keyRing);
	}
}
