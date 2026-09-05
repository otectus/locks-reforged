package melonslise.locks.common.network.toclient;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;

public record AddLockableToChunkPayload(Lockable lockable, int x, int z) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<AddLockableToChunkPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("add_lockable_to_chunk"));

	public static final StreamCodec<RegistryFriendlyByteBuf, AddLockableToChunkPayload> STREAM_CODEC = StreamCodec.composite(
		Lockable.STREAM_CODEC, AddLockableToChunkPayload::lockable,
		ByteBufCodecs.INT, AddLockableToChunkPayload::x,
		ByteBufCodecs.INT, AddLockableToChunkPayload::z,
		AddLockableToChunkPayload::new);

	public AddLockableToChunkPayload(Lockable lkb, ChunkPos pos)
	{
		this(lkb, pos.x, pos.z);
	}

	public AddLockableToChunkPayload(Lockable lkb, ChunkAccess ch)
	{
		this(lkb, ch.getPos());
	}

	@Override
	public CustomPacketPayload.Type<AddLockableToChunkPayload> type()
	{
		return TYPE;
	}
}
