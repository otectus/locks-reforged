package melonslise.locks.common.service;

import javax.annotation.Nullable;

import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Transform;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.locks.ChestGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Canonical lock geometry for the supported target kinds: one place that decides which blocks a lock on "this chest",
 * "this barrel" or "this door" protects, where its model sits, and which position owns it. Shared by world generation,
 * structure respawns, {@code /locks ensure} and {@code /locks info}, so all of them agree on what one target is.
 *
 * <p>Supported targets:
 * <ul>
 * <li><b>chests</b> — any block with the vanilla chest type/facing properties. A joined double chest is one target
 * covering both halves; a Lootr container is always a single target, because Lootr containers are independent;</li>
 * <li><b>barrels</b> — {@link BarrelBlock} and blocks in {@code #locks:barrel_targets}, one block, any of the six
 * facings. Both kinds must carry a loot-container block entity: a tag is never permission to cast an arbitrary one;</li>
 * <li><b>doors</b> — {@link DoorBlock} and its subclasses: one leaf, both halves, normalized to the lower half.
 * Multi-block door systems that bypass the vanilla door state need their own adapter and are not claimed here.</li>
 * </ul>
 */
public final class LockTargetResolver
{
	public enum Kind
	{
		SINGLE_CHEST("single_chest"),
		DOUBLE_CHEST("double_chest"),
		BARREL("barrel"),
		DOOR("door"),
		/** Any other lock record, e.g. a free-form manual lock. Never created by generation or ensure. */
		CUSTOM("custom");

		public final String id;

		Kind(String id)
		{
			this.id = id;
		}

		public LockGenerationPolicy.TargetKind generationKind()
		{
			return switch(this)
			{
				case BARREL -> LockGenerationPolicy.TargetKind.BARREL;
				case DOOR -> LockGenerationPolicy.TargetKind.DOOR;
				default -> LockGenerationPolicy.TargetKind.CHEST;
			};
		}
	}

	public enum Mode
	{
		/**
		 * Live, loaded world (commands, respawns, diagnostics). Every half must be present and must match, and either
		 * half resolves to the same whole target.
		 */
		STRICT,
		/**
		 * World generation. Only the owning half of a double chest generates it, so neighbouring chunks never roll the
		 * same chest twice; a partner in a chunk that has not been decorated yet is trusted, since its structure piece
		 * places it when that chunk decorates.
		 */
		GENERATION
	}

	/**
	 * @param canonical the owning position: the lower door half, the left chest half, or the block itself
	 * @param bounds    the complete protected volume
	 */
	public record Target(Kind kind, BlockPos canonical, Cuboid6i bounds, Transform transform) {}

	/**
	 * A block view that knows, without loading anything, whether a chunk can be read. Strict resolution asks it before
	 * reading a double chest's far half; a {@code LevelReader} is asked through {@code hasChunkAt} instead.
	 */
	public interface ChunkGate
	{
		boolean isChunkReady(int chunkX, int chunkZ);
	}

	public record Resolution(@Nullable Target target, @Nullable Rejection rejection)
	{
		static Resolution of(Target target)
		{
			return new Resolution(target, null);
		}

		static Resolution reject(Rejection rejection)
		{
			return new Resolution(null, rejection);
		}

		public boolean ok()
		{
			return this.target != null;
		}
	}

	private LockTargetResolver() {}

	public static Resolution resolve(BlockGetter access, BlockPos pos, Mode mode)
	{
		return resolve(access, pos, mode, true);
	}

	/**
	 * Geometry only: like {@link #resolve} but without checking that a barrel holds a loot-container block entity. For
	 * callers that have already validated the container itself, possibly from pending block-entity data that has no
	 * block entity object yet (the generated-container classifier).
	 */
	public static Resolution resolveGeometry(BlockGetter access, BlockPos pos, Mode mode)
	{
		return resolve(access, pos, mode, false);
	}

	private static Resolution resolve(BlockGetter access, BlockPos pos, Mode mode, boolean requireLootContainer)
	{
		BlockState state = access.getBlockState(pos);
		Block block = state.getBlock();
		if(block instanceof DoorBlock)
			return resolveDoor(access, pos, state);
		if(isBarrel(state))
			return resolveBarrel(access, pos, state, requireLootContainer);
		if(state.hasProperty(ChestBlock.TYPE) && state.hasProperty(ChestBlock.FACING))
			return resolveChest(access, pos, state, mode);
		return Resolution.reject(Rejection.UNSUPPORTED_TARGET);
	}

	public static boolean isBarrel(BlockState state)
	{
		return state.getBlock() instanceof BarrelBlock || state.is(LocksBlockTags.BARREL_TARGETS);
	}

	/**
	 * Whether a block is a Lootr container. Decided per target from the block's own registry namespace, never from
	 * whether Lootr is installed: in a Lootr pack an ordinary joined chest is still one joined chest.
	 */
	public static boolean isLootrTarget(BlockState state)
	{
		ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
		return key != null && "lootr".equals(key.getNamespace());
	}

	private static Resolution resolveBarrel(BlockGetter access, BlockPos pos, BlockState state, boolean requireLootContainer)
	{
		if(requireLootContainer && !(access.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity))
			return Resolution.reject(Rejection.UNSUPPORTED_TARGET);
		Direction facing = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING)
			: state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING)
			: Direction.NORTH;
		// fromDirection maps UP/DOWN to the ceiling/floor attachment, so a barrel opening upwards or downwards gets its
		// lock on that face instead of on an arbitrary side.
		return Resolution.of(new Target(Kind.BARREL, pos.immutable(), new Cuboid6i(pos, pos), Transform.fromDirection(facing, Direction.NORTH)));
	}

	private static Resolution resolveChest(BlockGetter access, BlockPos pos, BlockState state, Mode mode)
	{
		Transform tr = Transform.fromDirection(state.getValue(ChestBlock.FACING), Direction.NORTH);
		ChestType type = state.getValue(ChestBlock.TYPE);
		boolean lootr = isLootrTarget(state);
		if(type == ChestType.SINGLE || lootr)
			return Resolution.of(new Target(Kind.SINGLE_CHEST, pos.immutable(), new Cuboid6i(pos, pos), tr));
		if(mode == Mode.GENERATION && !LockGenerationPolicy.ownsChest(false, type == ChestType.LEFT, false))
			return Resolution.reject(Rejection.NON_CANONICAL_HALF);
		Direction facing = state.getValue(ChestBlock.FACING);
		BlockPos partner = ChestGeometry.partner(pos, facing, type);
		// Level#getBlockState loads missing chunks, so a live lookup must prove the partner's chunk is loaded first.
		if(mode == Mode.STRICT && !isChunkReady(access, partner))
			return Resolution.reject(Rejection.UNAVAILABLE_CHUNK);
		boolean verifiable = mode == Mode.STRICT || isDecoratedOrSameChunk(access, pos, partner);
		if(verifiable && !isMatchingPartner(state, access.getBlockState(partner)))
			return Resolution.reject(Rejection.UNSUPPORTED_GEOMETRY);
		return Resolution.of(new Target(Kind.DOUBLE_CHEST, ChestGeometry.canonical(pos, facing, type), ChestGeometry.footprint(pos, facing, type), tr));
	}

	private static boolean isChunkReady(BlockGetter access, BlockPos pos)
	{
		if(access instanceof ChunkGate gate)
			return gate.isChunkReady(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
		return !(access instanceof LevelReader reader) || reader.hasChunkAt(pos);
	}

	private static boolean isMatchingPartner(BlockState state, BlockState partner)
	{
		if(!partner.is(state.getBlock()) || !partner.hasProperty(ChestBlock.TYPE) || !partner.hasProperty(ChestBlock.FACING))
			return false;
		return ChestGeometry.matches(state.getValue(ChestBlock.TYPE), state.getValue(ChestBlock.FACING), partner.getValue(ChestBlock.TYPE), partner.getValue(ChestBlock.FACING));
	}

	// A partner in another chunk can only be checked once that chunk's structure pieces have been placed. Before that
	// its block is simply not there yet, which is not evidence of broken geometry.
	private static boolean isDecoratedOrSameChunk(BlockGetter access, BlockPos pos, BlockPos partner)
	{
		int cx = SectionPos.blockToSectionCoord(partner.getX()), cz = SectionPos.blockToSectionCoord(partner.getZ());
		if(cx == SectionPos.blockToSectionCoord(pos.getX()) && cz == SectionPos.blockToSectionCoord(pos.getZ()))
			return true;
		if(!(access instanceof LevelReader reader))
			return true;
		return reader.getChunk(cx, cz, ChunkStatus.FEATURES, false) != null;
	}

	private static Resolution resolveDoor(BlockGetter access, BlockPos pos, BlockState state)
	{
		boolean upper = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER;
		BlockPos lower = new BlockPos(pos.getX(), LockGenerationPolicy.doorLowerY(upper, pos.getY()), pos.getZ());
		BlockPos top = lower.above();
		BlockState lowerState = access.getBlockState(lower);
		BlockState topState = access.getBlockState(top);
		Block block = state.getBlock();
		if(!lowerState.is(block) || !topState.is(block)
			|| lowerState.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER || topState.getValue(DoorBlock.HALF) != DoubleBlockHalf.UPPER
			|| lowerState.getValue(DoorBlock.FACING) != topState.getValue(DoorBlock.FACING)
			|| lowerState.getValue(DoorBlock.HINGE) != topState.getValue(DoorBlock.HINGE))
			return Resolution.reject(Rejection.UNSUPPORTED_GEOMETRY);
		// The model sits on the door face that looks back toward where the door was placed from, normally the approach
		// side. Interaction does not depend on it: right-clicking either side of either half reaches the lock.
		Transform tr = Transform.fromDirection(lowerState.getValue(DoorBlock.FACING).getOpposite(), Direction.NORTH);
		return Resolution.of(new Target(Kind.DOOR, lower, new Cuboid6i(lower, top), tr));
	}

	/**
	 * Which supported kind an existing record protects: the kind whose canonical footprint at the record's position is
	 * exactly the record's bounds, otherwise {@link Kind#CUSTOM}. Only reads loaded blocks.
	 */
	public static Kind classify(BlockGetter access, Cuboid6i bounds)
	{
		BlockPos corner = new BlockPos(bounds.x1, bounds.y1, bounds.z1);
		Resolution res = resolve(access, corner, Mode.STRICT);
		return res.ok() && res.target().bounds().equals(bounds) ? res.target().kind() : Kind.CUSTOM;
	}
}
