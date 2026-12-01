package melonslise.locks.common.network.toserver;

import melonslise.locks.Locks;
import melonslise.locks.common.container.KeyRingAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * "Open my equipped key ring", sent by the client for the sneak + empty-hand air gesture. Carries nothing: the client
 * cannot name a slot, an inventory or another player. The server decides everything itself, see
 * {@link KeyRingAccess#openEquipped}.
 */
public record OpenEquippedRingPayload() implements CustomPacketPayload
{
	public static final OpenEquippedRingPayload INSTANCE = new OpenEquippedRingPayload();

	public static final CustomPacketPayload.Type<OpenEquippedRingPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("open_equipped_ring"));

	public static final StreamCodec<RegistryFriendlyByteBuf, OpenEquippedRingPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public CustomPacketPayload.Type<OpenEquippedRingPayload> type()
	{
		return TYPE;
	}
}
