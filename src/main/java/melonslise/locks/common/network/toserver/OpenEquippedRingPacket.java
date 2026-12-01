package melonslise.locks.common.network.toserver;

import java.util.function.Supplier;

import melonslise.locks.common.container.KeyRingAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/**
 * "Open my equipped key ring", sent by the client for the sneak + empty-hand air gesture. Carries nothing: the client
 * cannot name a slot, an inventory or another player. The server decides everything itself, see
 * {@link KeyRingAccess#openEquipped}.
 */
public class OpenEquippedRingPacket
{
	public OpenEquippedRingPacket() {}

	public static OpenEquippedRingPacket decode(FriendlyByteBuf buf)
	{
		return new OpenEquippedRingPacket();
	}

	public static void encode(OpenEquippedRingPacket pkt, FriendlyByteBuf buf) {}

	public static void handle(OpenEquippedRingPacket pkt, Supplier<NetworkEvent.Context> ctx)
	{
		ServerPlayer sender = ctx.get().getSender();
		if(sender != null)
			ctx.get().enqueueWork(() -> KeyRingAccess.openEquipped(sender));
		ctx.get().setPacketHandled(true);
	}
}
