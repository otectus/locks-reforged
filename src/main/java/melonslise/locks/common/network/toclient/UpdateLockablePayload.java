package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

// Expandable: the lock state and the removal policy are the mutable record state that reaches the client today.
// Whether players may take the lock off by hand (protocol 7) is for client feedback only; the server decides.
public record UpdateLockablePayload(int id, boolean locked, boolean removable) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<UpdateLockablePayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("update_lockable"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UpdateLockablePayload> STREAM_CODEC = StreamCodec.composite(
		ByteBufCodecs.INT, UpdateLockablePayload::id,
		ByteBufCodecs.BOOL, UpdateLockablePayload::locked,
		ByteBufCodecs.BOOL, UpdateLockablePayload::removable,
		UpdateLockablePayload::new);

	public UpdateLockablePayload(Lockable lkb)
	{
		this(lkb.id, lkb.lock.isLocked(), lkb.removable);
	}

	@Override
	public CustomPacketPayload.Type<UpdateLockablePayload> type()
	{
		return TYPE;
	}
}
