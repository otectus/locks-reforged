package melonslise.locks.client.network;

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

	// Phase 8: forward to the open LockPickingScreen (Minecraft.getInstance().screen instanceof LockPickingScreen
	// -> handlePin(correct, reset)) once client/ moves back. The menu's own pin bookkeeping already happened in
	// LockPickingContainer#handlePin, so only the pin animation is missing until then.
	public static void onTryPinResult(boolean correct, boolean reset) {}
}
