package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

import melonslise.locks.common.service.LockTargetResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * How generated-container discovery reads the world. Block entities are read as they are, never created and never
 * promoted from pending NBT, so classification is a pure read that cannot unpack loot or change a chunk. Pending
 * block-entity NBT is offered separately: a structure placed in a chunk that was saved and reloaded mid-generation, or a
 * chunk that has not ticked yet, can still hold its containers that way.
 */
public interface ContainerView
{
	/** The block view used for footprint and partner checks. */
	BlockGetter geometry();

	BlockState state(BlockPos pos);

	@Nullable
	BlockEntity liveBlockEntity(BlockPos pos);

	@Nullable
	CompoundTag pendingBlockEntity(BlockPos pos);

	/** Whether container data at this position can be read now. */
	boolean isReadable(BlockPos pos);

	/**
	 * A chunk that is still generating, through its {@link WorldGenLevel} region. Block entities are only read from
	 * chunks that are still proto chunks: a neighbour that is already a full chunk belongs to the server thread.
	 */
	static ContainerView worldgen(WorldGenLevel level)
	{
		return new ContainerView()
		{
			@Override
			public BlockGetter geometry()
			{
				return level;
			}

			@Override
			public BlockState state(BlockPos pos)
			{
				return level.getBlockState(pos);
			}

			@Override
			public BlockEntity liveBlockEntity(BlockPos pos)
			{
				ChunkAccess chunk = level.getChunk(pos);
				if(chunk instanceof ImposterProtoChunk)
					return null;
				// A live chunk only appears here for '/place feature', which runs on the server thread.
				return chunk instanceof LevelChunk live ? live.getBlockEntities().get(pos) : chunk.getBlockEntity(pos);
			}

			@Override
			public CompoundTag pendingBlockEntity(BlockPos pos)
			{
				ChunkAccess chunk = level.getChunk(pos);
				return chunk instanceof ImposterProtoChunk ? null : chunk.getBlockEntityNbt(pos);
			}

			@Override
			public boolean isReadable(BlockPos pos)
			{
				return !(level.getChunk(pos) instanceof ImposterProtoChunk);
			}
		};
	}

	/**
	 * Full, loaded chunks of a server level, for the server thread only. Every lookup goes through the non-blocking
	 * {@code getChunkNow}, so a chunk that is not loaded reads as air and is never loaded or generated. It is also a
	 * {@link LockTargetResolver.ChunkGate}, so a double chest whose far half is unloaded is reported as such rather than
	 * as broken geometry.
	 */
	static Loaded loaded(ServerLevel level)
	{
		return new Loaded(level);
	}

	final class Loaded implements ContainerView, BlockGetter, LockTargetResolver.ChunkGate
	{
		private final ServerLevel level;

		private Loaded(ServerLevel level)
		{
			this.level = level;
		}

		@Nullable
		public LevelChunk chunk(int chunkX, int chunkZ)
		{
			return this.level.getChunkSource().getChunkNow(chunkX, chunkZ);
		}

		@Nullable
		private LevelChunk chunkAt(BlockPos pos)
		{
			return this.chunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
		}

		@Override
		public BlockGetter geometry()
		{
			return this;
		}

		@Override
		public BlockState state(BlockPos pos)
		{
			return this.getBlockState(pos);
		}

		@Override
		public BlockEntity liveBlockEntity(BlockPos pos)
		{
			LevelChunk chunk = this.chunkAt(pos);
			if(chunk == null)
				return null;
			BlockEntity be = chunk.getBlockEntities().get(pos);
			return be == null || be.isRemoved() ? null : be;
		}

		@Override
		public CompoundTag pendingBlockEntity(BlockPos pos)
		{
			LevelChunk chunk = this.chunkAt(pos);
			return chunk == null ? null : chunk.getBlockEntityNbt(pos);
		}

		@Override
		public boolean isReadable(BlockPos pos)
		{
			return this.chunkAt(pos) != null;
		}

		@Override
		public boolean isChunkReady(int chunkX, int chunkZ)
		{
			return this.chunk(chunkX, chunkZ) != null;
		}

		@Override
		public BlockEntity getBlockEntity(BlockPos pos)
		{
			return this.liveBlockEntity(pos);
		}

		@Override
		public BlockState getBlockState(BlockPos pos)
		{
			if(this.level.isOutsideBuildHeight(pos))
				return Blocks.VOID_AIR.defaultBlockState();
			LevelChunk chunk = this.chunkAt(pos);
			return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
		}

		@Override
		public FluidState getFluidState(BlockPos pos)
		{
			LevelChunk chunk = this.chunkAt(pos);
			return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
		}

		@Override
		public int getHeight()
		{
			return this.level.getHeight();
		}

		@Override
		public int getMinBuildHeight()
		{
			return this.level.getMinBuildHeight();
		}
	}
}
