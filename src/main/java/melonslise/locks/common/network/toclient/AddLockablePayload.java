package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record AddLockablePayload(Lockable lockable) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<AddLockablePayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("add_lockable"));

	public static final StreamCodec<RegistryFriendlyByteBuf, AddLockablePayload> STREAM_CODEC = StreamCodec.composite(
		Lockable.STREAM_CODEC, AddLockablePayload::lockable,
		AddLockablePayload::new);

	@Override
	public CustomPacketPayload.Type<AddLockablePayload> type()
	{
		return TYPE;
	}
}
