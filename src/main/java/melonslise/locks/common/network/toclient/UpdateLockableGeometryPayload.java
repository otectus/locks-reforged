package melonslise.locks.common.network.toclient;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A bound door's geometry changed (panels generated or retracted, a control destroyed, an older lock adopted): the
 * record's new broad bounds and its bounded display binding. Nothing secret travels here; the record keeps its id, and
 * the client keeps its existing copy and its observers.
 */
public record UpdateLockableGeometryPayload(int id, Cuboid6i bb, @Nullable DoorBinding binding) implements CustomPacketPayload
{
	public static final CustomPacketPayload.Type<UpdateLockableGeometryPayload> TYPE = new CustomPacketPayload.Type<>(Locks.id("update_lockable_geometry"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UpdateLockableGeometryPayload> STREAM_CODEC = StreamCodec.of(UpdateLockableGeometryPayload::encode, UpdateLockableGeometryPayload::decode);

	public UpdateLockableGeometryPayload(Lockable lkb)
	{
		this(lkb.id, lkb.bb, lkb.binding);
	}

	private static UpdateLockableGeometryPayload decode(RegistryFriendlyByteBuf buf)
	{
		int id = buf.readInt();
		Cuboid6i bb = Cuboid6i.fromBuf(buf);
		DoorBinding binding = buf.readBoolean() ? DoorBinding.fromBuf(buf) : null;
		return new UpdateLockableGeometryPayload(id, bb, binding);
	}

	private static void encode(RegistryFriendlyByteBuf buf, UpdateLockableGeometryPayload payload)
	{
		buf.writeInt(payload.id);
		Cuboid6i.toBuf(buf, payload.bb);
		buf.writeBoolean(payload.binding != null);
		if(payload.binding != null)
			DoorBinding.toBuf(buf, payload.binding);
	}

	@Override
	public CustomPacketPayload.Type<UpdateLockableGeometryPayload> type()
	{
		return TYPE;
	}
}
