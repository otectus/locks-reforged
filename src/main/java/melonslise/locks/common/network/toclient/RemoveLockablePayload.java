package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record RemoveLockablePayload(int id) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<RemoveLockablePayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("remove_lockable"));

	public static final StreamCodec<RegistryFriendlyByteBuf, RemoveLockablePayload> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.INT, RemoveLockablePayload::id,
		RemoveLockablePayload::new);

	@Override
	public CustomPacketPayload.Type<RemoveLockablePayload> type()
	{
		return TYPE;
	}
}
