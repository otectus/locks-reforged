package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record TryPinResultPayload(boolean correct, boolean reset) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<TryPinResultPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("try_pin_result"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TryPinResultPayload> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.BOOL, TryPinResultPayload::correct,
		ByteBufCodecs.BOOL, TryPinResultPayload::reset,
		TryPinResultPayload::new);

	@Override
	public CustomPacketPayload.Type<TryPinResultPayload> type()
	{
		return TYPE;
	}
}
