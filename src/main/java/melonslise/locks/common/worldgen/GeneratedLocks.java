package melonslise.locks.common.worldgen;

import java.util.Optional;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.service.LockTargetResolver.Mode;
import melonslise.locks.common.service.LockTargetResolver.Resolution;
import melonslise.locks.common.service.LockTargetResolver.Target;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksThreadUtil;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockGenerationPolicy.TargetKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import melonslise.locks.common.config.LocksConfig;

/**
 * Shared generation helpers: generated door locks, the enchantment roll every generated lock gets, and handing locks
 * created during world generation to their chunks. Generated chest and barrel locks go through
 * {@link melonslise.locks.common.worldgen.locks.GeneratedLockCoordinator}, which uses these helpers. Geometry comes
 * from {@link LockTargetResolver}; the yes/no rules from {@link LockGenerationPolicy}.
 *
 * <p>Thread-safety: everything here may run on a world-generation worker. It reads only the immutable
 * {@link GenerationConfig} and {@code EnchantmentPolicy} snapshots, the frozen registries and the region it was handed;
 * handler mutation and packets are deferred to the server thread by {@link #registerDuringGeneration}.
 */
public final class GeneratedLocks
{
	/** An attempt's result: a lockable ready to register, or the reason there is none. */
	public record Attempt(@Nullable Lockable lockable, @Nullable Rejection rejection, @Nullable Target target)
	{
		static Attempt reject(Rejection rejection, @Nullable Target target)
		{
			return new Attempt(null, rejection, target);
		}
	}

	private GeneratedLocks() {}

	// ---- Lock stacks ----------------------------------------------------------------------------------------

	/**
	 * Enchants a freshly generated lock stack: the existing 'Generation Enchant Chance' is rolled once per lock, then
	 * selection from {@code #locks:generated} runs under the {@code generated_locks} acquisition source, so disabled or
	 * zero-weight enchantments are removed before the roll instead of being stripped afterwards.
	 */
	public static ItemStack enchant(ItemStack stack, RandomSource rng, RegistryAccess registries)
	{
		if(stack.isEmpty() || !EnchantmentPolicy.snapshot().isSourceEnabled(AcquisitionSource.GENERATED_LOCKS))
			return stack;
		double chance = LocksConfig.generation().settings().enchantChance();
		if(!LockGenerationPolicy.passes(chance, LockGenerationPolicy.consumesRoll(chance) ? rng.nextDouble() : 0d))
			return stack;
		Optional<HolderSet.Named<Enchantment>> pool = registries.registryOrThrow(Registries.ENCHANTMENT).getTag(LocksConfig.GENERATED);
		if(pool.isEmpty())
			return stack;
		int levels = 5 + rng.nextInt(30);
		return EnchantmentPolicy.withSource(AcquisitionSource.GENERATED_LOCKS, () -> EnchantmentHelper.enchantItem(rng, stack, levels, registries, pool));
	}

	/** A lock from a weighted pool, enchanted by {@link #enchant}, or empty for an empty pool. */
	public static ItemStack pickAndEnchant(LockPool<Item> pool, RandomSource rng, RegistryAccess registries)
	{
		if(pool.isEmpty())
			return ItemStack.EMPTY;
		Item item = pool.pick(rng.nextInt(pool.totalWeight()));
		return item == null ? ItemStack.EMPTY : enchant(new ItemStack(item), rng, registries);
	}

	// ---- Attempts -------------------------------------------------------------------------------------------

	public static boolean dimensionExcluded(GenerationConfig config, ServerLevel level)
	{
		return config.dimensionDeny().matchesId(level.dimension().location().toString());
	}

	/**
	 * One door leaf candidate, given the facts about structure membership the caller established from actual piece
	 * bounds. Doors use their own weighted pool: there is no loot to value, and nearby containers are never searched.
	 */
	public static Attempt tryDoor(BlockGetter access, ServerLevel level, BlockPos pos, RandomSource rng, GenerationConfig config, Mode mode,
		boolean insideAllowedPiece, boolean insideDeniedPiece, Predicate<Cuboid6i> hasExisting)
	{
		Resolution res = LockTargetResolver.resolve(access, pos, mode);
		if(!res.ok())
			return Attempt.reject(res.rejection(), null);
		Target target = res.target();
		if(target.kind() != LockTargetResolver.Kind.DOOR)
			return Attempt.reject(Rejection.UNSUPPORTED_TARGET, target);
		Rejection rejection = LockGenerationPolicy.doorEligibility(config.settings(), dimensionExcluded(config, level),
			access.getBlockState(target.canonical()).is(LocksBlockTags.GENERATION_BLACKLIST), insideAllowedPiece, insideDeniedPiece);
		if(rejection != null)
			return Attempt.reject(rejection, target);
		if(hasExisting.test(target.bounds()))
			return Attempt.reject(Rejection.EXISTING_LOCK, target);
		double chance = LockGenerationPolicy.chance(config.settings(), TargetKind.DOOR);
		if(!LockGenerationPolicy.passes(chance, LockGenerationPolicy.consumesRoll(chance) ? rng.nextDouble() : 0d))
			return Attempt.reject(Rejection.CHANCE_FAILED, target);
		ItemStack stack = pickAndEnchant(config.doorPool(), rng, level.registryAccess());
		if(stack.isEmpty())
			return Attempt.reject(Rejection.EMPTY_POOL, target);
		return new Attempt(new Lockable(target.bounds(), Lock.from(stack), target.transform(), stack, level, LockOrigin.WORLDGEN), null, target);
	}

	public static void logRejection(String what, BlockPos pos, @Nullable Rejection rejection)
	{
		if(rejection != null && Locks.LOGGER.isDebugEnabled())
			Locks.LOGGER.debug("Lock generation skipped {} at {}: {}", what, pos, rejection.id);
	}

	/** Debug-level record of an accepted generated lock: tier and target only, never the credential or combination. */
	public static void logGenerated(Attempt attempt)
	{
		if(attempt.lockable() == null || attempt.target() == null || !Locks.LOGGER.isDebugEnabled())
			return;
		Lockable lkb = attempt.lockable();
		Locks.LOGGER.debug("Generated a {} lock on the {} at {} (record #{}, {} enchantment(s))", BuiltInRegistries.ITEM.getKey(lkb.stack.getItem()),
			attempt.target().kind().id, attempt.target().canonical(), lkb.id, lkb.stack.getEnchantments().size());
	}

	// ---- Generation-time world access -----------------------------------------------------------------------

	/**
	 * Closes a door leaf that generation is about to lock, directly in the generation region (no sound, no game event:
	 * nobody is there). Also clears POWERED, which a locked door must not claim while redstone cannot reach it.
	 */
	public static void closeGeneratedDoor(LevelAccessor access, Cuboid6i bounds)
	{
		for(BlockPos pos : bounds.getContainedPos())
		{
			BlockState state = access.getBlockState(pos);
			if(state.getBlock() instanceof DoorBlock && (state.getValue(DoorBlock.OPEN) || state.getValue(DoorBlock.POWERED)))
				access.setBlock(pos.immutable(), state.setValue(DoorBlock.OPEN, false).setValue(DoorBlock.POWERED, false), Block.UPDATE_CLIENTS);
		}
	}

	/**
	 * Whether a lock record already overlaps {@code bounds} in a generation region: records already handed to chunks
	 * that are still generating, and records in already-finished neighbours. Neighbouring chunks therefore never attach a
	 * second lock to a target one of them already locked. Every kind of chunk a region hands back (proto chunk, imposter
	 * of a finished chunk, or a live chunk for '/place feature') keeps its records in the same attachment.
	 */
	public static boolean hasLockDuringGeneration(WorldGenLevel world, Cuboid6i bounds)
	{
		return !bounds.getContainedChunks((x, z) ->
		{
			ChunkLockData storage = ChunkLockData.getExisting(world.getChunk(x, z));
			if(storage != null)
				for(Lockable lkb : storage.snapshot())
					if(lkb.overlaps(bounds, null))
						return true;
			return false;
		});
	}

	/**
	 * Hands a generated lockable to every chunk it occupies, through the chunk's lock-storage attachment. A chunk still
	 * being generated keeps it there (saved with the proto chunk if the server stops first, and copied to the full chunk
	 * on promotion, where ChunkEvent.Load registers it). A neighbour that already finished generating will not fire that
	 * event again, so it is registered with the world handler on the server thread, syncing to players who can already
	 * see it.
	 */
	public static void registerDuringGeneration(WorldGenLevel world, Lockable lkb)
	{
		lkb.bb.getContainedChunks((x, z) ->
		{
			// The region hands back the chunk it already holds without a blocking load, so this stays inside the
			// feature's own write radius. ChunkLockData's map is synchronized and the static helper also marks the chunk
			// unsaved, so this is safe from a world-generation worker thread.
			ChunkAccess access = world.getChunk(x, z);
			ChunkLockData.add(access, lkb);
			LevelChunk full = access instanceof ImposterProtoChunk imposter ? imposter.getWrapped()
				: access instanceof LevelChunk chunk ? chunk : null;
			if(full != null)
			{
				ServerLevel sl = world.getLevel();
				LocksThreadUtil.runOnServerThread(sl.getServer(), () ->
				{
					// Re-validated when the deferred task runs: the neighbour may have unloaded meanwhile, in which case
					// its saved storage already holds the record and the next load registers it.
					if(sl.hasChunk(x, z))
						LocksLevelServices.get(sl).registerChunkStorage(full, ChunkLockData.get(full), true);
				});
			}
			return false;
		});
	}
}
