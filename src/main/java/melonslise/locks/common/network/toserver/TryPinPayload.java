package melonslise.locks.common.network.toserver;

import melonslise.locks.Locks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record TryPinPayload(int containerId, int sequence, byte pin) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<TryPinPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("try_pin"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TryPinPayload> STREAM_CODEC = new StreamCodec<>()
	{
		@Override
		public TryPinPayload decode(RegistryFriendlyByteBuf buf)
		{
			return new TryPinPayload(buf.readInt(), buf.readInt(), buf.readByte());
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, TryPinPayload value)
		{
			buf.writeInt(value.containerId());
			buf.writeInt(value.sequence());
			buf.writeByte(value.pin());
		}
	};

	@Override
	public CustomPacketPayload.Type<TryPinPayload> type()
	{
		return TYPE;
	}
}
