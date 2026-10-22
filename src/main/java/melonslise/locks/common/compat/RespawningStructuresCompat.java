package melonslise.locks.common.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.service.LockMutationService;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.worldgen.GenerationConfig;
import melonslise.locks.common.worldgen.GeneratedLocks;
import melonslise.locks.common.worldgen.LockDoorsFeature;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraftforge.fml.ModList;
import melonslise.locks.common.util.LockOrigin;

/**
 * Soft compatibility with the "Respawning Structures" mod (someaddons/respawningstructures).
 *
 * <p>That mod periodically regenerates structures by re-placing their pieces ({@code StructureStart.placeInChunk}),
 * which restores blocks and loot but never re-runs biome decoration — so the lock generation features never fire
 * again. We register on its public {@code StructureRespawnEvents.AFTER_RESPAWN_EVENT} callback (fired on the server
 * thread once the structure's blocks, containers and loot are placed) and apply the same generation rules as natural
 * world generation, through the shared policy and services.
 *
 * <p>Cleanup is provenance-aware and limited to records whose whole volume lies inside the structure's actual piece
 * boxes, all of whose chunks are loaded:
 * <ul>
 * <li>an automatically created record (world generation or structure template) on a target that is still the same
 * target is reset through {@link LockMutationService}: locked again with a fresh combination, keeping its record and
 * key credential. If its target was replaced by something incompatible, only that record is removed — without
 * dropping an item — and the new target goes through normal generation;</li>
 * <li>a record of unknown origin (saved before 1.8.0) on a still-compatible target is only locked again, keeping its
 * combination and credential. It is never removed: a missing origin is not proof it was generated;</li>
 * <li>player and command records are never touched, and their targets are never given a second lock;</li>
 * <li>records reaching outside the regenerated footprint are left alone.</li>
 * </ul>
 * Targets without any record then go through the normal generation rules (categories, exclusions, chance, tiers),
 * so repeated callbacks never accumulate locks. Nothing is removed and only then found to be ungeneratable.
 *
 * <p>Wired in via reflection so the dependency stays soft (no build change, no hard class references). The callback
 * shape — a {@code List<Consumer<AfterRespawnEvent>>} whose event exposes public {@code level} and
 * {@code structureData} fields, and {@code StructureData#getStructureStart()} — was checked against the mod's
 * forge1.20.1 source (version 4.4). If the API changes, init() logs a warning and the integration stays off.
 */
public final class RespawningStructuresCompat
{
	private static Field afterRespawnLevelField;
	private static Field afterRespawnStructureDataField;
	private static Method getStructureStartMethod;

	private RespawningStructuresCompat() {}

	@SuppressWarnings({"unchecked", "rawtypes"})
	public static void init()
	{
		if(!ModList.get().isLoaded("respawningstructures"))
			return;
		try
		{
			Class<?> eventsClass = Class.forName("com.respawningstructures.event.StructureRespawnEvents");
			List afterRespawnList = (List) eventsClass.getField("AFTER_RESPAWN_EVENT").get(null);

			Class<?> afterRespawnEventClass = Class.forName("com.respawningstructures.event.StructureRespawnEvents$AfterRespawnEvent");
			afterRespawnLevelField = afterRespawnEventClass.getField("level");
			afterRespawnStructureDataField = afterRespawnEventClass.getField("structureData");
			getStructureStartMethod = Class.forName("com.respawningstructures.structure.StructureData").getMethod("getStructureStart");

			afterRespawnList.add((Consumer<Object>) RespawningStructuresCompat::onAfterRespawn);
			Locks.LOGGER.info("Respawning Structures detected — respawned structures will be re-locked with the world-generation rules");
		}
		catch(Throwable t)
		{
			Locks.LOGGER.warn("Respawning Structures is installed but its compat hook could not be set up (API mismatch?). Respawned structures will not be re-locked.", t);
		}
	}

	// Called by Respawning Structures (via the registered Consumer) on the server thread, after a structure respawns.
	private static void onAfterRespawn(Object event)
	{
		try
		{
			ServerLevel level = (ServerLevel) afterRespawnLevelField.get(event);
			Object structureData = afterRespawnStructureDataField.get(event);
			StructureStart start = (StructureStart) getStructureStartMethod.invoke(structureData);
			if(start == null || !start.isValid())
				return;
			relock(level, start);
		}
		catch(Throwable t)
		{
			Locks.LOGGER.warn("Failed to re-lock a structure after it respawned", t);
		}
	}

	private static void relock(ServerLevel level, StructureStart start) throws LockMutationService.MutationException
	{
		ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
		if(handler == null)
			return;
		List<BoundingBox> pieces = new ArrayList<>();
		for(StructurePiece piece : start.getPieces())
			pieces.add(piece.getBoundingBox());
		if(pieces.isEmpty())
			return;
		BoundingBox overall = start.getBoundingBox();
		List<LevelChunk> chunks = new ArrayList<>();
		for(int cx = SectionPos.blockToSectionCoord(overall.minX()); cx <= SectionPos.blockToSectionCoord(overall.maxX()); ++cx)
			for(int cz = SectionPos.blockToSectionCoord(overall.minZ()); cz <= SectionPos.blockToSectionCoord(overall.maxZ()); ++cz)
			{
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if(chunk != null)
					chunks.add(chunk);
			}

		// 1. Existing records inside the regenerated footprint.
		List<Lockable> reroll = new ArrayList<>(), keep = new ArrayList<>();
		IntSet seen = new IntOpenHashSet();
		int removed = 0;
		for(LevelChunk chunk : chunks)
		{
			ILockableStorage storage = chunk.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
			if(storage == null)
				continue;
			handler.registerChunkStorage(chunk, storage, false);
			for(Lockable lkb : storage.snapshot())
			{
				if(!seen.add(lkb.id) || !insidePieces(lkb.bb, pieces) || !allChunksLoaded(level, lkb.bb))
					continue;
				LockTargetResolver.Resolution res = LockTargetResolver.resolve(level, new BlockPos(lkb.bb.x1, lkb.bb.y1, lkb.bb.z1), LockTargetResolver.Mode.STRICT);
				boolean compatible = res.ok() && res.target().bounds().equals(lkb.bb);
				if(lkb.origin.isAutomatic())
				{
					if(compatible)
						reroll.add(lkb);
					else if(handler.remove(lkb.id))
						++removed;
				}
				else if(lkb.origin == LockOrigin.LEGACY_UNKNOWN && compatible)
					keep.add(lkb);
			}
		}
		// 2. Reset what stays, through the same path as /locks relock.
		int reset = LockMutationService.relock(level, reroll, true, null).processed() + LockMutationService.relock(level, keep, false, null).processed();

		// 3. Generate for targets that have no record, with the normal generation rules.
		GenerationConfig config = LocksConfig.generation();
		RandomSource rng = level.getRandom();
		LockGenerationPolicy.PassDeduplicator dedup = new LockGenerationPolicy.PassDeduplicator();
		int created = 0;
		if(config.anyContainers())
			for(LevelChunk chunk : chunks)
				for(BlockPos pos : new ArrayList<>(chunk.getBlockEntitiesPos()))
				{
					if(!insidePieces(pos, pieces))
						continue;
					GeneratedLocks.Attempt attempt = GeneratedLocks.tryContainer(level, level, pos, rng, config, LockTargetResolver.Mode.STRICT,
						bounds -> hasLock(level, bounds));
					if(attempt.lockable() == null)
					{
						GeneratedLocks.logRejection("respawned container", pos, attempt.rejection());
						continue;
					}
					BlockPos canonical = attempt.target().canonical();
					if(dedup.first(canonical.getX(), canonical.getY(), canonical.getZ()) && handler.add(attempt.lockable()))
					{
						GeneratedLocks.logGenerated(attempt);
						++created;
					}
				}
		if(config.settings().doors())
			created += generateDoors(level, handler, start, chunks, pieces, config, rng, dedup);

		if(Locks.LOGGER.isDebugEnabled())
			Locks.LOGGER.debug("Re-locked respawned structure at {}: {} reset, {} replaced, {} created", start.getChunkPos(), reset, removed, created);
	}

	private static int generateDoors(ServerLevel level, ILockableHandler handler, StructureStart start, List<LevelChunk> chunks, List<BoundingBox> pieces,
		GenerationConfig config, RandomSource rng, LockGenerationPolicy.PassDeduplicator dedup)
	{
		LockDoorsFeature.PieceBoxes boxes = new LockDoorsFeature.PieceBoxes();
		boxes.add(start, level.registryAccess().registryOrThrow(Registries.STRUCTURE), config, null);
		int created = 0;
		for(LevelChunk chunk : chunks)
		{
			LevelChunkSection[] sections = chunk.getSections();
			for(int index = 0; index < sections.length; ++index)
			{
				LevelChunkSection section = sections[index];
				if(section.hasOnlyAir() || !section.maybeHas(LockDoorsFeature::isLowerDoor))
					continue;
				int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
				for(int y = 0; y < 16; ++y)
					for(int z = 0; z < 16; ++z)
						for(int x = 0; x < 16; ++x)
						{
							if(!LockDoorsFeature.isLowerDoor(section.getBlockState(x, y, z)))
								continue;
							BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + x, minY + y, chunk.getPos().getMinBlockZ() + z);
							if(!insidePieces(pos, pieces) || !dedup.first(pos.getX(), pos.getY(), pos.getZ()))
								continue;
							GeneratedLocks.Attempt attempt = GeneratedLocks.tryDoor(level, level, pos, rng, config, LockTargetResolver.Mode.STRICT,
								boxes.inAllowed(pos), boxes.inDenied(pos), bounds -> hasLock(level, bounds));
							if(attempt.lockable() == null)
							{
								GeneratedLocks.logRejection("respawned door", pos, attempt.rejection());
								continue;
							}
							if(!handler.add(attempt.lockable()))
								continue;
							LocksUtil.closeDoors(level, attempt.lockable().bb, null);
							GeneratedLocks.logGenerated(attempt);
							++created;
						}
			}
		}
		return created;
	}

	private static boolean hasLock(ServerLevel level, Cuboid6i bounds)
	{
		for(BlockPos pos : bounds.getContainedPos())
			if(LocksUtil.intersecting(level, pos).findAny().isPresent())
				return true;
		return false;
	}

	private static boolean allChunksLoaded(ServerLevel level, Cuboid6i bb)
	{
		return bb.getContainedChunks((x, z) -> level.getChunkSource().getChunkNow(x, z) == null);
	}

	private static boolean insidePieces(BlockPos pos, List<BoundingBox> pieces)
	{
		for(BoundingBox box : pieces)
			if(box.isInside(pos))
				return true;
		return false;
	}

	// Every protected block must lie in some piece box: a record that reaches outside the regenerated footprint is
	// left alone, since there is no evidence that the part outside was replaced.
	private static boolean insidePieces(Cuboid6i bb, List<BoundingBox> pieces)
	{
		for(BlockPos pos : bb.getContainedPos())
			if(!insidePieces(pos, pieces))
				return false;
		return true;
	}
}
