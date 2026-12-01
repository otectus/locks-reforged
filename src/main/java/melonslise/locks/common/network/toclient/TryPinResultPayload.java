package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record TryPinResultPayload(int containerId, int sequence, int pin, int progress, boolean correct, boolean reset, boolean terminal) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<TryPinResultPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("try_pin_result"));

	public static final StreamCodec<RegistryFriendlyByteBuf, TryPinResultPayload> STREAM_CODEC = new StreamCodec<>()
	{
		@Override
		public TryPinResultPayload decode(RegistryFriendlyByteBuf buf)
		{
			return new TryPinResultPayload(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, TryPinResultPayload value)
		{
			buf.writeInt(value.containerId());
			buf.writeInt(value.sequence());
			buf.writeInt(value.pin());
			buf.writeInt(value.progress());
			buf.writeBoolean(value.correct());
			buf.writeBoolean(value.reset());
			buf.writeBoolean(value.terminal());
		}
	};

	@Override
	public CustomPacketPayload.Type<TryPinResultPayload> type()
	{
		return TYPE;
	}
}
