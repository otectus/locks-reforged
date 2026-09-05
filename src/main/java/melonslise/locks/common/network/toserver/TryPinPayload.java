package melonslise.locks.common.network.toserver;

import melonslise.locks.Locks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record TryPinPayload(byte pin) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<TryPinPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("try_pin"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TryPinPayload> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.BYTE, TryPinPayload::pin,
		TryPinPayload::new);

	@Override
	public CustomPacketPayload.Type<TryPinPayload> type()
	{
		return TYPE;
	}
}
