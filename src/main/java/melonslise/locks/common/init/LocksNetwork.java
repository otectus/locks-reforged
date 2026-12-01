package melonslise.locks.common.init;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.network.toclient.AddLockablePayload;
import melonslise.locks.common.network.toclient.AddLockableToChunkPayload;
import melonslise.locks.common.network.toclient.RemoveLockablePayload;
import melonslise.locks.common.network.toclient.TryPinResultPayload;
import melonslise.locks.common.network.toclient.UpdateLockableGeometryPayload;
import melonslise.locks.common.network.toclient.UpdateLockablePayload;
import melonslise.locks.common.network.toserver.OpenEquippedRingPayload;
import melonslise.locks.common.network.toserver.TryPinPayload;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.Lockable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/*
 * Payload registration and handling. RegisterPayloadHandlersEvent is an IModBusEvent, so @EventBusSubscriber routes
 * it to the mod bus on its own.
 *
 * The clientbound handlers live here, in a common class, and must stay free of net.minecraft.client imports: the level
 * comes from the context player, not from Minecraft. The one client-only side effect (the lock-picking screen) is
 * reached through LocksClientPayloadHandler, named only inside a method body so loading this class on a dedicated
 * server never resolves it.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksNetwork
{
	// Version 5 adds container identity, request sequences and authoritative progress to the NeoForge wire format; version 6
	// (1.8.1) adds optional door bindings to lock records and the geometry update; version 7 (1.8.2) synchronizes a typed
	// credential (legacy integer or 128-bit) and each record's removal policy, opens key ring screens bound to an exact
	// slot, and lets the client ask to open its worn key ring. The registrar version is exact-match, so a mismatched client
	// is refused at the handshake instead of decoding bad state.
	private static final String PROTOCOL_VERSION = "7";

	private LocksNetwork() {}

	@SubscribeEvent
	public static void registerPayloads(RegisterPayloadHandlersEvent event)
	{
		PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
		registrar.playToClient(AddLockablePayload.TYPE, AddLockablePayload.STREAM_CODEC, LocksNetwork::handleAddLockable);
		registrar.playToClient(AddLockableToChunkPayload.TYPE, AddLockableToChunkPayload.STREAM_CODEC, LocksNetwork::handleAddLockableToChunk);
		registrar.playToClient(RemoveLockablePayload.TYPE, RemoveLockablePayload.STREAM_CODEC, LocksNetwork::handleRemoveLockable);
		registrar.playToClient(UpdateLockablePayload.TYPE, UpdateLockablePayload.STREAM_CODEC, LocksNetwork::handleUpdateLockable);
		registrar.playToClient(UpdateLockableGeometryPayload.TYPE, UpdateLockableGeometryPayload.STREAM_CODEC, LocksNetwork::handleUpdateLockableGeometry);
		registrar.playToClient(TryPinResultPayload.TYPE, TryPinResultPayload.STREAM_CODEC, LocksNetwork::handleTryPinResult);
		registrar.playToServer(TryPinPayload.TYPE, TryPinPayload.STREAM_CODEC, LocksNetwork::handleTryPin);
		registrar.playToServer(OpenEquippedRingPayload.TYPE, OpenEquippedRingPayload.STREAM_CODEC, LocksNetwork::handleOpenEquippedRing);
	}

	private static void handleAddLockable(AddLockablePayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			// Skip validation on client — server already validated volume and intersection
			LocksLevelServices.get(context.player().level()).addDirect(payload.lockable());
		});
	}

	private static void handleAddLockableToChunk(AddLockableToChunkPayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			Level world = context.player().level();
			LockableHandler handler = LocksLevelServices.get(world);
			// The world handler is the client's authoritative render source, so always register here.
			Int2ObjectMap<Lockable> lkbs = handler.getLoaded();
			Lockable existing = lkbs.get(payload.lockable().id);
			final Lockable lkb;
			if(existing == lkbs.defaultReturnValue())
			{
				lkb = payload.lockable();
				lkb.addObserver(handler);
				lkbs.put(lkb.id, lkb);
			}
			else
				lkb = existing;
			// Best-effort: add to the chunk's storage only if it is already loaded. NEVER force-load the
			// chunk (world.getChunk(x, z) would create one, corrupting the client chunk lifecycle).
			ChunkAccess ca = world.getChunk(payload.x(), payload.z(), ChunkStatus.FULL, false);
			if(ca instanceof LevelChunk ch)
				ChunkLockData.add(ch, lkb);
		});
	}

	private static void handleRemoveLockable(RemoveLockablePayload payload, IPayloadContext context)
	{
		context.enqueueWork(() -> LocksLevelServices.get(context.player().level()).remove(payload.id()));
	}

	private static void handleUpdateLockable(UpdateLockablePayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			Int2ObjectMap<Lockable> lkbs = LocksLevelServices.get(context.player().level()).getLoaded();
			Lockable lkb = lkbs.get(payload.id());
			if(lkb == lkbs.defaultReturnValue())
				return;
			lkb.removable = payload.removable();
			lkb.lock.setLocked(payload.locked());
		});
	}

	private static void handleUpdateLockableGeometry(UpdateLockableGeometryPayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			LockableHandler handler = LocksLevelServices.get(context.player().level());
			Int2ObjectMap<Lockable> lkbs = handler.getLoaded();
			Lockable lkb = lkbs.get(payload.id());
			if(lkb == lkbs.defaultReturnValue())
				return;
			// The client moves its own chunk storages exactly as the server did; it never loads anything.
			handler.updateGeometry(lkb, payload.binding());
		});
	}

	private static void handleTryPinResult(TryPinResultPayload payload, IPayloadContext context)
	{
		context.enqueueWork(() -> melonslise.locks.client.network.LocksClientPayloadHandler.onTryPinResult(payload));
	}

	private static void handleTryPin(TryPinPayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			Player player = context.player();
			if(!(player instanceof ServerPlayer sender))
				return;
			// The menu is the session: it carries the player it was opened for, so a payload arriving without one
			// open, or against someone else's menu, is dropped rather than acted on (§37).
			if(!(sender.containerMenu instanceof LockPickingContainer lpc) || lpc.player != sender || payload.containerId() != lpc.containerId)
			{
				Locks.LOGGER.debug("Dropping try_pin from {}: no lock-picking session open for this player", sender.getGameProfile().getName());
				return;
			}
			// The request names its menu and sequence; bounds, lock state, mode, reach, config and item
			// requirements are all re-decided here.
			if(payload.pin() < 0 || payload.pin() >= lpc.lockable.lock.getLength())
				return;
			lpc.tryPin(payload.pin(), payload.containerId(), payload.sequence());
		});
	}

	private static void handleOpenEquippedRing(OpenEquippedRingPayload payload, IPayloadContext context)
	{
		context.enqueueWork(() ->
		{
			if(context.player() instanceof ServerPlayer sender)
				melonslise.locks.common.container.KeyRingAccess.openEquipped(sender);
		});
	}
}
