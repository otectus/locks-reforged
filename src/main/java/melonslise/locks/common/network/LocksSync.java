package melonslise.locks.common.network;

import java.util.LinkedHashSet;
import java.util.Set;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/*
 * Server-side send helpers for the lock payloads. Nothing else in the mod touches PacketDistributor, so the
 * "who receives a lock update" rule lives in exactly one place (§101/§102).
 */
public final class LocksSync
{
	private LocksSync() {}

	/*
	 * Sends one payload to every player tracking any chunk the lockable's bounding box occupies. Replaces the
	 * Forge LocksPacketDistributors.TRACKING_AREA distributor (§35): the players are de-duplicated first, so a
	 * lock straddling four chunks still costs each watching player exactly one packet.
	 */
	public static void sendToTrackingArea(ServerLevel world, Cuboid6i bb, CustomPacketPayload payload)
	{
		Set<ServerPlayer> players = new LinkedHashSet<>();
		bb.getContainedChunks((x, z) ->
		{
			players.addAll(world.getChunkSource().chunkMap.getPlayers(new ChunkPos(x, z), false));
			return false;
		});
		for(ServerPlayer player : players)
			PacketDistributor.sendToPlayer(player, payload);
	}

	public static void sendToChunk(ServerLevel world, ChunkPos pos, CustomPacketPayload payload)
	{
		PacketDistributor.sendToPlayersTrackingChunk(world, pos, payload);
	}

	public static void sendTo(ServerPlayer player, CustomPacketPayload payload)
	{
		PacketDistributor.sendToPlayer(player, payload);
	}

	/*
	 * Drops the cached block capabilities of every position a lockable covers, so anything holding a
	 * BlockCapabilityCache over a locked container (hoppers, pipes) re-queries after the lock changes. Feeds the
	 * Phase 7 locked-container provider; harmless before it exists (Level#invalidateCapabilities is a no-op on
	 * the client). Volume is bounded by the max lockable volume, so this is a handful of positions at most.
	 */
	public static void invalidateCapabilities(Level world, Cuboid6i bb)
	{
		if(!(world instanceof ServerLevel serverWorld))
			return;
		for(BlockPos pos : bb.getContainedPos())
			serverWorld.invalidateCapabilities(pos);
	}
}
