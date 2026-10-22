package melonslise.locks.common.worldgen;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;

import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.service.LockTargetResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Locks generated doors ({@code locks:lock_doors}), once per chunk at {@code top_layer_modification}. Off by default.
 *
 * <p>Doors have no block entity, so the container block-entity stream can never see them. Instead this inspects the
 * chunk's own sections once, at the same late step as containers, when every structure piece of the chunk has been
 * placed (pieces only ever write inside the chunk being decorated) and both halves of each door exist — a door's two
 * halves share a column, so they are always in the same chunk. The work is bounded:
 * <ul>
 * <li>with door generation off, or in an excluded dimension, nothing is read at all;</li>
 * <li>with structure-only eligibility (the default), a chunk that no qualifying structure piece touches is skipped
 * before any section is read, and only sections overlapping a qualifying piece's bounding box are scanned. Membership
 * uses the actual piece boxes, never a structure's overall bounding box, so terrain doors between buildings stay out;</li>
 * <li>a section whose palette cannot contain a lower door half is skipped without iterating its blocks.</li>
 * </ul>
 * Each leaf is discovered once, from its lower half, and rolled once per pass.
 */
public class LockDoorsFeature extends Feature<NoneFeatureConfiguration>
{
	public LockDoorsFeature(Codec<NoneFeatureConfiguration> codec)
	{
		super(codec);
	}

	public static boolean isLowerDoor(BlockState state)
	{
		return state.getBlock() instanceof DoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
	}

	@Override
	public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context)
	{
		GenerationConfig config = LocksConfig.generation();
		if(!config.settings().doors())
			return false;
		WorldGenLevel world = context.level();
		ServerLevel level = world.getLevel();
		if(GeneratedLocks.dimensionExcluded(config, level))
			return false;
		ChunkAccess chunk = world.getChunk(context.origin());
		ChunkPos chunkPos = chunk.getPos();
		StructureManager structures = world instanceof WorldGenRegion region ? level.structureManager().forWorldGenRegion(region) : level.structureManager();
		PieceBoxes boxes = PieceBoxes.collect(structures, world.registryAccess().registryOrThrow(Registries.STRUCTURE), config, chunkPos);
		boolean structureOnly = config.settings().doorStructureOnly();
		if(structureOnly && boxes.allowed.isEmpty())
			return false;

		RandomSource rng = context.random();
		LockGenerationPolicy.PassDeduplicator seen = new LockGenerationPolicy.PassDeduplicator();
		boolean placed = false;
		LevelChunkSection[] sections = chunk.getSections();
		for(int index = 0; index < sections.length; ++index)
		{
			LevelChunkSection section = sections[index];
			if(section.hasOnlyAir() || !section.maybeHas(LockDoorsFeature::isLowerDoor))
				continue;
			int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
			if(structureOnly && !boxes.allowedOverlapsY(minY, minY + 15))
				continue;
			for(int y = 0; y < 16; ++y)
				for(int z = 0; z < 16; ++z)
					for(int x = 0; x < 16; ++x)
					{
						if(!isLowerDoor(section.getBlockState(x, y, z)))
							continue;
						BlockPos pos = new BlockPos(chunkPos.getMinBlockX() + x, minY + y, chunkPos.getMinBlockZ() + z);
						if(!seen.first(pos.getX(), pos.getY(), pos.getZ()))
							continue;
						GeneratedLocks.Attempt attempt = GeneratedLocks.tryDoor(world, level, pos, rng, config, LockTargetResolver.Mode.GENERATION,
							boxes.inAllowed(pos), boxes.inDenied(pos), bounds -> GeneratedLocks.hasLockDuringGeneration(world, bounds));
						if(attempt.lockable() == null)
						{
							GeneratedLocks.logRejection("door", pos, attempt.rejection());
							continue;
						}
						// Locked implies closed, before anyone can interact: close it in the region, then hand it over.
						GeneratedLocks.closeGeneratedDoor(world, attempt.lockable().bb);
						GeneratedLocks.registerDuringGeneration(world, attempt.lockable());
						GeneratedLocks.logGenerated(attempt);
						placed = true;
					}
		}
		return placed;
	}

	/** The bounding boxes of structure pieces touching one chunk, split by whether their structure may lock doors. */
	public static final class PieceBoxes
	{
		final List<BoundingBox> allowed = new ArrayList<>();
		final List<BoundingBox> denied = new ArrayList<>();

		public static PieceBoxes collect(StructureManager structures, Registry<Structure> registry, GenerationConfig config, ChunkPos chunkPos)
		{
			PieceBoxes boxes = new PieceBoxes();
			for(StructureStart start : structures.startsForStructure(chunkPos, structure -> true))
				boxes.add(start, registry, config, chunkPos);
			return boxes;
		}

		public void add(StructureStart start, Registry<Structure> registry, GenerationConfig config, ChunkPos chunkPos)
		{
			Structure structure = start.getStructure();
			boolean denied = matches(config.doorStructureDeny(), registry, structure);
			boolean allowlisted = !config.doorStructureAllow().isEmpty() && matches(config.doorStructureAllow(), registry, structure);
			boolean allowed = LockGenerationPolicy.structureAllowed(denied, config.doorStructureAllow().isEmpty(), allowlisted);
			for(StructurePiece piece : start.getPieces())
			{
				BoundingBox box = piece.getBoundingBox();
				if(chunkPos != null && !box.intersects(chunkPos.getMinBlockX(), chunkPos.getMinBlockZ(), chunkPos.getMaxBlockX(), chunkPos.getMaxBlockZ()))
					continue;
				if(denied)
					this.denied.add(box);
				else if(allowed)
					this.allowed.add(box);
			}
		}

		public boolean inAllowed(BlockPos pos)
		{
			for(BoundingBox box : this.allowed)
				if(box.isInside(pos))
					return true;
			return false;
		}

		public boolean inDenied(BlockPos pos)
		{
			for(BoundingBox box : this.denied)
				if(box.isInside(pos))
					return true;
			return false;
		}

		boolean allowedOverlapsY(int minY, int maxY)
		{
			for(BoundingBox box : this.allowed)
				if(box.maxY() >= minY && box.minY() <= maxY)
					return true;
			return false;
		}

		private static boolean matches(IdMatcher matcher, Registry<Structure> registry, Structure structure)
		{
			if(matcher.isEmpty())
				return false;
			ResourceLocation id = registry.getKey(structure);
			if(id != null && matcher.matchesId(id.toString()))
				return true;
			for(String tag : matcher.tags())
			{
				ResourceLocation tagId = ResourceLocation.tryParse(tag);
				if(tagId != null && registry.wrapAsHolder(structure).is(TagKey.create(Registries.STRUCTURE, tagId)))
					return true;
			}
			return false;
		}
	}
}
