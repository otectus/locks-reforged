package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.List;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The public integration API for other mods. Both calls are optional soft hooks: guard them with
 * {@code ModList.get().isLoaded("locks")}, and Locks Reforged never needs to know about the calling mod.
 *
 * <ul>
 * <li>{@link #registerPlacedRegion}: a mod that places a structure into chunks that already finished generating (so no
 * world-generation pass sees it) reports the region afterwards, and its loot containers are locked by the normal
 * generation rules.</li>
 * <li>{@link #registerAdapter}: teach generation a container type of your own.</li>
 * </ul>
 */
public final class LocksGeneratedContainers
{
	/** Largest region one call may cover, in chunk columns. */
	public static final int MAX_REGION_CHUNKS = LocksServerConfig.HARD_MAX_REGION_CHUNKS;

	private LocksGeneratedContainers() {}

	/**
	 * What one call did.
	 *
	 * @param unloadedChunks chunk columns of the region that were not loaded and were skipped
	 * @param deferred       the call came from another thread and was scheduled on the server thread; nothing ran yet
	 */
	public record RegionReport(int created, int staged, int skipped, int unloadedChunks, boolean deferred)
	{
		static final RegionReport NOTHING = new RegionReport(0, 0, 0, 0, false);
		static final RegionReport DEFERRED = new RegionReport(0, 0, 0, 0, true);
	}

	/**
	 * Locks the loot containers inside {@code box}, which the caller has just placed, under the normal generation rules:
	 * categories, exclusions, lockability, chance, loot valuation and existing locks. Only containers with an unresolved
	 * loot table qualify; stored items are never treated as treasure here, because the region's chunks already existed
	 * and may hold players' containers. Only loaded chunks are read; nothing is loaded or generated. Calling it twice
	 * for the same placement does not add a second lock. Call it on the server thread, after the structure's blocks and
	 * block-entity data are in place; a call from another thread is scheduled onto the server thread.
	 *
	 * @param reason a short label for diagnostics, e.g. your mod id
	 */
	public static RegionReport registerPlacedRegion(ServerLevel level, BoundingBox box, String reason)
	{
		if(!level.getServer().isSameThread())
		{
			level.getServer().execute(() -> registerPlacedRegion(level, box, reason));
			return RegionReport.DEFERRED;
		}
		int minCx = SectionPos.blockToSectionCoord(box.minX()), maxCx = SectionPos.blockToSectionCoord(box.maxX());
		int minCz = SectionPos.blockToSectionCoord(box.minZ()), maxCz = SectionPos.blockToSectionCoord(box.maxZ());
		long columns = ((long) maxCx - minCx + 1L) * ((long) maxCz - minCz + 1L);
		if(columns > MAX_REGION_CHUNKS)
		{
			Locks.LOGGER.warn("registerPlacedRegion from '{}' covers {} chunk columns, more than {}; ignored. Report smaller regions.", reason, columns, MAX_REGION_CHUNKS);
			return RegionReport.NOTHING;
		}
		List<LevelChunk> chunks = new ArrayList<>();
		int unloaded = 0;
		for(int cx = minCx; cx <= maxCx; ++cx)
			for(int cz = minCz; cz <= maxCz; ++cz)
			{
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if(chunk == null)
					++unloaded;
				else
					chunks.add(chunk);
			}
		GeneratedLockCoordinator.RegionResult result = GeneratedLockCoordinator.generateInRegion(level, chunks, box::isInside,
			GenerationOrigin.EXPLICIT_INTEGRATION, new LockGenerationPolicy.PassDeduplicator());
		if(Locks.LOGGER.isDebugEnabled())
			Locks.LOGGER.debug("registerPlacedRegion from '{}' at {}: {} created, {} waiting, {} skipped, {} unloaded chunk(s)", reason, box, result.created(),
				result.staged(), result.skipped(), unloaded);
		return new RegionReport(result.created(), result.staged(), result.skipped(), unloaded, false);
	}

	/**
	 * Adds an adapter for another mod's containers, asked after the built-in vanilla and Lootr adapters and before the
	 * generic modded ones. Register during mod setup. Adapters are governed by 'Enable Modded Container Adapters'.
	 *
	 * @return false when an adapter with the same id is already registered
	 */
	public static boolean registerAdapter(GeneratedContainerAdapter adapter)
	{
		return ContainerAdapters.register(adapter);
	}
}
