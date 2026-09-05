package melonslise.locks.common.event;

import melonslise.locks.Locks;
import melonslise.locks.common.network.LocksSync;
import melonslise.locks.common.network.toclient.AddLockableToChunkPayload;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.util.Lockable;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;

/*
 * Sends a chunk's locks to a player the moment the server sends them the chunk itself. Replaces ChunkMapMixin, whose
 * target (ChunkMap#playerLoadedChunk) no longer exists in 1.21.1.
 *
 * ChunkWatchEvent.Sent is a game-bus event; @EventBusSubscriber routes it there on its own. Phase 6 may fold this
 * class into LocksGameEvents.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksChunkSyncEvents
{
	private LocksChunkSyncEvents() {}

	@SubscribeEvent
	public static void onChunkSent(ChunkWatchEvent.Sent event)
	{
		ChunkLockData storage = ChunkLockData.getExisting(event.getChunk());
		if(storage == null)
			return;
		// Snapshot (taken under the storage monitor) so iteration can't throw ConcurrentModificationException if the
		// handler/storage is mutated on another path while this player is being synced.
		for(Lockable lkb : storage.snapshot())
			LocksSync.sendTo(event.getPlayer(), new AddLockableToChunkPayload(lkb, event.getChunk()));
	}
}
