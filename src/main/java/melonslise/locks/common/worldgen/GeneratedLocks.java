package melonslise.locks.common.worldgen;

import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.service.LockTargetResolver.Mode;
import melonslise.locks.common.service.LockTargetResolver.Resolution;
import melonslise.locks.common.service.LockTargetResolver.Target;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.ILockableProvider;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksThreadUtil;
import melonslise.locks.common.util.LootValueCalculator;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockGenerationPolicy.TargetKind;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import melonslise.locks.common.config.LocksConfig;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Builds automatically generated locks. One factory for natural generation and structure respawns, so both apply the
 * same categories, exclusions, chances, tiers and enchantment policy. Geometry comes from {@link LockTargetResolver};
 * the yes/no rules from {@link LockGenerationPolicy}; this class only gathers the world facts between them.
 *
 * <p>Thread-safety: everything here may run on a world-generation worker. It reads only the immutable
 * {@link GenerationConfig} and {@code EnchantmentPolicy} snapshots and the region it was handed; handler mutation and
 * packets are deferred to the server thread by {@link #registerDuringGeneration}.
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
	 * selection runs under the {@code generated_locks} acquisition source, so disabled or zero-weight enchantments
	 * are removed before the roll instead of being stripped afterwards.
	 */
	public static ItemStack enchant(ItemStack stack, RandomSource rng)
	{
		if(stack.isEmpty() || !EnchantmentPolicy.snapshot().isSourceEnabled(AcquisitionSource.GENERATED_LOCKS))
			return stack;
		double chance = LocksConfig.generation().settings().enchantChance();
		if(!LockGenerationPolicy.passes(chance, LockGenerationPolicy.consumesRoll(chance) ? rng.nextDouble() : 0d))
			return stack;
		int levels = 5 + rng.nextInt(30);
		return EnchantmentPolicy.withSource(AcquisitionSource.GENERATED_LOCKS, () -> EnchantmentHelper.enchantItem(rng, stack, levels, false));
	}

	/** A lock from a weighted pool, enchanted by {@link #enchant}, or empty for an empty pool. */
	public static ItemStack pickAndEnchant(LockPool<Item> pool, RandomSource rng)
	{
		if(pool.isEmpty())
			return ItemStack.EMPTY;
		Item item = pool.pick(rng.nextInt(pool.totalWeight()));
		return item == null ? ItemStack.EMPTY : enchant(new ItemStack(item), rng);
	}

	// ---- Attempts -------------------------------------------------------------------------------------------

	public static boolean dimensionExcluded(GenerationConfig config, ServerLevel level)
	{
		return config.dimensionDeny().matchesId(level.dimension().location().toString());
	}

	/**
	 * One chest or barrel candidate. {@code access} is where blocks are read (a generation region or the live level);
	 * {@code level} supplies the server, the loot valuation and the record id counter.
	 *
	 * @param hasExisting whether any lock record already overlaps a footprint
	 */
	public static Attempt tryContainer(BlockGetter access, ServerLevel level, BlockPos pos, RandomSource rng, GenerationConfig config, Mode mode,
		Predicate<Cuboid6i> hasExisting)
	{
		Resolution res = LockTargetResolver.resolve(access, pos, mode);
		if(!res.ok())
			return Attempt.reject(res.rejection(), null);
		Target target = res.target();
		TargetKind kind = target.kind().generationKind();
		if(kind == TargetKind.DOOR)
			return Attempt.reject(Rejection.UNSUPPORTED_TARGET, target);
		BlockState state = access.getBlockState(target.canonical());
		BlockEntity be = access.getBlockEntity(target.canonical());
		ResourceLocation table = be instanceof RandomizableContainerBlockEntity container ? container.lootTable : null;
		Rejection rejection = LockGenerationPolicy.containerEligibility(config.settings(), kind, dimensionExcluded(config, level),
			state.is(LocksBlockTags.GENERATION_BLACKLIST), table != null, table != null && config.lootTableDeny().matchesId(table.toString()));
		if(rejection != null)
			return Attempt.reject(rejection, target);
		if(hasExisting.test(target.bounds()))
			return Attempt.reject(Rejection.EXISTING_LOCK, target);
		double chance = LockGenerationPolicy.chance(config.settings(), kind);
		if(!LockGenerationPolicy.passes(chance, LockGenerationPolicy.consumesRoll(chance) ? rng.nextDouble() : 0d))
			return Attempt.reject(Rejection.CHANCE_FAILED, target);

		ItemStack stack;
		double value = table != null && config.lootScaled() ? LootValueCalculator.getLootValue(level.getServer(), table) : Double.NaN;
		if(!Double.isNaN(value))
		{
			// The loot table itself is only valued, never unpacked or replaced.
			Item tier = config.tiers().tierFor(value);
			if(tier == null)
				return Attempt.reject(Rejection.BELOW_VALUE_THRESHOLD, target);
			stack = enchant(new ItemStack(tier), rng);
		}
		else
			// No table to value (a no-loot barrel), loot scaling off, or valuation unavailable: the weighted pool.
			stack = pickAndEnchant(config.randomPool(), rng);
		if(stack.isEmpty())
			return Attempt.reject(Rejection.EMPTY_POOL, target);
		return new Attempt(new Lockable(target.bounds(), Lock.from(stack), target.transform(), stack, level, LockOrigin.WORLDGEN), null, target);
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
		ItemStack stack = pickAndEnchant(config.doorPool(), rng);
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
		Locks.LOGGER.debug("Generated a {} lock on the {} at {} (record #{}, {} enchantment(s))", ForgeRegistries.ITEMS.getKey(lkb.stack.getItem()),
			attempt.target().kind().id, attempt.target().canonical(), lkb.id, EnchantmentHelper.getEnchantments(lkb.stack).size());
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
	 * Whether a lock record already overlaps {@code bounds} in a generation region: records queued on proto chunks,
	 * and records in already-finished neighbours. Neighbouring chunks therefore never attach a second lock to a target
	 * one of them already locked.
	 */
	public static boolean hasLockDuringGeneration(WorldGenLevel world, Cuboid6i bounds)
	{
		return !bounds.getContainedChunks((x, z) ->
		{
			ChunkAccess access = world.getChunk(x, z);
			List<Lockable> existing;
			if(access instanceof ImposterProtoChunk imposter)
			{
				ILockableStorage st = imposter.getWrapped().getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
				existing = st == null ? List.of() : st.snapshot();
			}
			else if(access instanceof ILockableProvider provider)
			{
				List<Lockable> pending = provider.getLockables();
				synchronized(pending)
				{
					existing = List.copyOf(pending);
				}
			}
			else if(access instanceof LevelChunk live)
			{
				// A feature run on an already-live chunk (e.g. /place feature): its records are in chunk storage.
				ILockableStorage st = live.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
				existing = st == null ? List.of() : st.snapshot();
			}
			else
				existing = List.of();
			for(Lockable lkb : existing)
				if(lkb.bb.intersects(bounds))
					return true;
			return false;
		});
	}

	/**
	 * Hands a generated lockable to every chunk it occupies. A chunk still being generated queues it on its pending
	 * list, which becomes chunk storage when the chunk is promoted (and is saved with the proto chunk if the server
	 * stops first). A neighbour that already finished generating gets it written straight into its storage and
	 * registered with the world handler on the server thread, since its pending list will never drain again.
	 */
	public static void registerDuringGeneration(WorldGenLevel world, Lockable lkb)
	{
		lkb.bb.getContainedChunks((x, z) ->
		{
			ChunkAccess access = world.getChunk(x, z);
			if(access instanceof ImposterProtoChunk imposter)
			{
				LevelChunk wrapped = imposter.getWrapped();
				ILockableStorage st = wrapped.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
				if(st != null)
				{
					st.add(lkb);
					ServerLevel sl = world.getLevel();
					ILockableHandler handler = sl.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
					if(handler != null)
						LocksThreadUtil.runOnServerThread(sl.getServer(), () ->
						{
							// Re-validated when the deferred task runs: the neighbour may have unloaded meanwhile, in
							// which case its saved storage already holds the record and the next load registers it.
							if(sl.hasChunk(x, z))
								handler.registerChunkStorage(wrapped, st, false);
						});
				}
			}
			else if(access instanceof ILockableProvider provider)
				provider.getLockables().add(lkb);
			else if(access instanceof LevelChunk live)
			{
				// Already a live chunk (a feature placed with /place feature): store it and register it like a chunk
				// load, syncing to players who can already see the chunk.
				ILockableStorage st = live.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
				ServerLevel sl = world.getLevel();
				ILockableHandler handler = sl.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
				if(st != null && handler != null)
				{
					st.add(lkb);
					LocksThreadUtil.runOnServerThread(sl.getServer(), () ->
					{
						if(sl.hasChunk(x, z))
							handler.registerChunkStorage(live, st, true);
					});
				}
			}
			return false;
		});
	}
}
