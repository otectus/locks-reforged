package melonslise.locks.common.network.toclient;

import java.util.function.Supplier;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/**
 * A bound door's geometry changed (panels generated or retracted, a control destroyed, an older lock adopted): the
 * record's new broad bounds and its bounded display binding. Nothing secret travels here; the record keeps its id, and
 * the client keeps its existing copy and its observers.
 */
public class UpdateLockableGeometryPacket
{
	private final int id;
	private final Cuboid6i bb;
	@Nullable
	private final DoorBinding binding;

	public UpdateLockableGeometryPacket(int id, Cuboid6i bb, @Nullable DoorBinding binding)
	{
		this.id = id;
		this.bb = bb;
		this.binding = binding;
	}

	public UpdateLockableGeometryPacket(Lockable lkb)
	{
		this(lkb.id, lkb.bb, lkb.binding);
	}

	public static UpdateLockableGeometryPacket decode(FriendlyByteBuf buf)
	{
		int id = buf.readInt();
		Cuboid6i bb = Cuboid6i.fromBuf(buf);
		DoorBinding binding = buf.readBoolean() ? DoorBinding.fromBuf(buf) : null;
		return new UpdateLockableGeometryPacket(id, bb, binding);
	}

	public static void encode(UpdateLockableGeometryPacket pkt, FriendlyByteBuf buf)
	{
		buf.writeInt(pkt.id);
		Cuboid6i.toBuf(buf, pkt.bb);
		buf.writeBoolean(pkt.binding != null);
		if(pkt.binding != null)
			DoorBinding.toBuf(buf, pkt.binding);
	}

	public static void handle(UpdateLockableGeometryPacket pkt, Supplier<NetworkEvent.Context> ctx)
	{
		// Use runnable, lambda causes issues with class loading
		ctx.get().enqueueWork(new Runnable()
		{
			@Override
			public void run()
			{
				if(Minecraft.getInstance().level == null)
					return;
				Minecraft.getInstance().level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).ifPresent(handler ->
				{
					Lockable lkb = handler.getLoaded().get(pkt.id);
					if(lkb == null)
						return;
					// The client moves its own chunk storages exactly as the server did; it never loads anything.
					handler.updateGeometry(lkb, pkt.binding);
				});
			}
		});
		ctx.get().setPacketHandled(true);
	}
}
