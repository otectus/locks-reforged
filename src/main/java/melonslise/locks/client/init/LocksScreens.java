package melonslise.locks.client.init;

import melonslise.locks.client.gui.KeyRingScreen;
import melonslise.locks.client.gui.LockPickingScreen;
import melonslise.locks.common.init.LocksMenuTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@OnlyIn(Dist.CLIENT)
public final class LocksScreens
{
	private LocksScreens() {}

	// MenuScreens.register is no longer callable from client setup in 1.21.1; the registry is only open for the
	// duration of RegisterMenuScreensEvent, which LocksClientModEvents forwards here.
	public static void register(RegisterMenuScreensEvent event)
	{
		event.register(LocksMenuTypes.LOCK_PICKING.get(), LockPickingScreen::new);
		event.register(LocksMenuTypes.KEY_RING.get(), KeyRingScreen::new);
	}
}
