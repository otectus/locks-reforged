package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

// Expandable: locked is the only mutable lock state that reaches the client today.
public record UpdateLockablePayload(int id, boolean locked) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<UpdateLockablePayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("update_lockable"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UpdateLockablePayload> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.INT, UpdateLockablePayload::id,
		ByteBufCodecs.BOOL, UpdateLockablePayload::locked,
		UpdateLockablePayload::new);

	public UpdateLockablePayload(Lockable lkb)
	{
		this(lkb.id, lkb.lock.isLocked());
	}

	@Override
	public CustomPacketPayload.Type<UpdateLockablePayload> type()
	{
		return TYPE;
	}
}
