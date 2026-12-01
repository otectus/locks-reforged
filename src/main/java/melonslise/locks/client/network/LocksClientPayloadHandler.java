package melonslise.locks.client.network;

import melonslise.locks.client.gui.LockPickingScreen;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.network.toclient.TryPinResultPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Client-only result dispatch. Reject stale replies before mutating either the menu or the screen. */
@OnlyIn(Dist.CLIENT)
public final class LocksClientPayloadHandler
{
	private LocksClientPayloadHandler() {}

	public static void onTryPinResult(TryPinResultPayload payload)
	{
		Minecraft mc = Minecraft.getInstance();
		if(mc.player == null || !(mc.player.containerMenu instanceof LockPickingContainer menu)
			|| menu.containerId != payload.containerId()
			|| !(mc.screen instanceof LockPickingScreen screen) || screen.getMenu() != menu
			|| !screen.acceptsResult(payload.sequence(), payload.pin(), payload.progress(), payload.terminal()))
			return;
		menu.handlePin(payload.progress());
		screen.handlePin(payload.sequence(), payload.pin(), payload.progress(), payload.correct(), payload.reset(), payload.terminal());
	}
}
