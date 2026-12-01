package melonslise.locks.common.network.toclient;

import java.util.function.Supplier;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.util.Lockable;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

public class UpdateLockablePacket
{
	private final int id;
	// Expandable
	private final boolean locked;
	// Whether players may take the lock off by hand (protocol 6); clients use it for feedback only.
	private final boolean removable;

	public UpdateLockablePacket(int id, boolean locked, boolean removable)
	{
		this.id = id;
		this.locked = locked;
		this.removable = removable;
	}

	public UpdateLockablePacket(Lockable lkb)
	{
		this(lkb.id, lkb.lock.isLocked(), lkb.removable);
	}

	public static UpdateLockablePacket decode(FriendlyByteBuf buf)
	{
		return new UpdateLockablePacket(buf.readInt(), buf.readBoolean(), buf.readBoolean());
	}

	public static void encode(UpdateLockablePacket pkt, FriendlyByteBuf buf)
	{
		buf.writeInt(pkt.id);
		buf.writeBoolean(pkt.locked);
		buf.writeBoolean(pkt.removable);
	}

	public static void handle(UpdateLockablePacket pkt, Supplier<NetworkEvent.Context> ctx)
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
					Int2ObjectMap<Lockable> lkbs = handler.getLoaded();
					Lockable lkb = lkbs.get(pkt.id);
					if(lkb == lkbs.defaultReturnValue())
						return;
					lkb.removable = pkt.removable;
					lkb.lock.setLocked(pkt.locked);
				});
			}
		});
		ctx.get().setPacketHandled(true);
	}
}
