package melonslise.locks.common.worldgen;

import com.mojang.serialization.Codec;

import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.LocksThreadUtil;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public class LockChestsFeature extends Feature<NoneFeatureConfiguration>
{
	public LockChestsFeature(Codec<NoneFeatureConfiguration> codec)
	{
		super(codec);
	}

	@Override
	public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context)
	{
		WorldGenLevel world = context.level();
		RandomSource rng = context.random();
		BlockPos pos = context.origin();

		Lockable lkb = LocksUtil.createChestLockable(world, world.getLevel(), pos, rng);
		if (lkb == null)
			return false;

		lkb.bb.getContainedChunks((x, z) ->
		{
			// The WorldGenRegion hands back the neighbouring chunk it already holds (ProtoChunk, ImposterProtoChunk
			// or LevelChunk) without a blocking load, so this stays inside the feature's own write radius (§65).
			//
			// Writing into the chunk's locks:lockable_storage attachment is now enough for every one of those
			// cases: LevelChunk's promotion constructor copies a ProtoChunk's attachments across, and either way
			// ChunkEvent.Load registers the result into the level index on the main thread. That replaces the
			// 1.20.1 ILockableProvider queue plus its ImposterProtoChunk special case, both of which existed only
			// because the capability did not survive promotion.
			//
			// ChunkLockData's map is synchronized and the static helper also marks the chunk unsaved, so this is
			// safe from a worldgen worker thread.
			ChunkAccess access = world.getChunk(x, z);
			ChunkLockData.add(access, lkb);
			// An already-full neighbour will not fire ChunkEvent.Load again after this feature. Its
			// attachment delegates correctly, but its loaded index and watchers still need registration.
			LevelChunk full = access instanceof ImposterProtoChunk imposter ? imposter.getWrapped()
				: access instanceof LevelChunk chunk ? chunk : null;
			if(full != null)
				LocksThreadUtil.runOnServerThread(world.getLevel().getServer(), () ->
					LocksLevelServices.get(world.getLevel()).registerChunkStorage(full, ChunkLockData.get(full), true));
			return false;
		});
		return true;
	}
}
