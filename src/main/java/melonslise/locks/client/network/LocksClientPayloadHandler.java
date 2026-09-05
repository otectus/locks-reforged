package melonslise.locks.client.network;

import melonslise.locks.client.gui.LockPickingScreen;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/*
 * The client-only tail of the payload handlers. LocksNetwork names this class only inside a method body, so a
 * dedicated server never resolves it while still running the common half of the same handler.
 */
@OnlyIn(Dist.CLIENT)
public final class LocksClientPayloadHandler
{
	private LocksClientPayloadHandler() {}

	/*
	 * 1.20.1 did the whole of TryPinResultPacket#handle at the menu level: it read
	 * Minecraft.getInstance().player.containerMenu, checked the menu type and called
	 * LockPickingContainer#handlePin, which then drove the screen. Phase 5 already does that menu half in the
	 * common handler (LocksNetwork#handleTryPinResult, off context.player().containerMenu), and the container's
	 * handlePin deliberately names nothing client-only, so the pin animation is all that is left for here.
	 */
	public static void onTryPinResult(boolean correct, boolean reset)
	{
		if(Minecraft.getInstance().screen instanceof LockPickingScreen screen)
			screen.handlePin(correct, reset);
	}
}
