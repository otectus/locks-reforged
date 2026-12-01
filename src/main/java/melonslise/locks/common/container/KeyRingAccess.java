package melonslise.locks.common.container;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import melonslise.locks.common.compat.CuriosCompat;
import melonslise.locks.common.compat.CuriosHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkHooks;

/**
 * Server side of opening a worn key ring. Every condition the client already checked is checked again here, against the
 * server's own view: the sender is alive and not a spectator, has no other menu open, is sneaking with a genuinely empty
 * main hand, Curios is installed, and a key ring is actually worn. The ring is chosen by the server's fixed order, never
 * by the client. Requests are rate-limited per player.
 */
public final class KeyRingAccess
{
	// Ticks between two accepted requests from one player.
	private static final int COOLDOWN_TICKS = 10;
	private static final Map<ServerPlayer, Integer> LAST_OPEN = new WeakHashMap<>();

	private KeyRingAccess() {}

	public static void openEquipped(ServerPlayer player)
	{
		if(!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu)
			return;
		if(!player.isShiftKeyDown() || !player.getMainHandItem().isEmpty() || !CuriosHelper.isLoaded())
			return;
		int now = player.getServer() == null ? 0 : player.getServer().getTickCount();
		Integer last = LAST_OPEN.get(player);
		if(last != null && now - last >= 0 && now - last < COOLDOWN_TICKS)
			return;
		List<CuriosCompat.EquippedRing> rings = CuriosHelper.equippedRings(player);
		if(rings.isEmpty())
			return;
		LAST_OPEN.put(player, now);
		CuriosCompat.EquippedRing ring = rings.get(0);
		KeyRingContainer.Location location = KeyRingContainer.Location.curio(ring.slot(), ring.index());
		NetworkHooks.openScreen(player, new KeyRingContainer.Provider(ring.stack(), location), new KeyRingContainer.Writer(location));
	}
}
