package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.capability.PendingGeneratedLocks;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.util.LootValueCalculator;
import melonslise.locks.common.worldgen.GeneratedLocks;
import melonslise.locks.common.worldgen.GenerationConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import melonslise.locks.common.worldgen.LockGenerationPolicy.PassDeduplicator;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.locks.GeneratedContainerClassifier.Classification;
import melonslise.locks.common.worldgen.locks.GeneratedLockPolicy.Decision;
import melonslise.locks.common.worldgen.locks.GeneratedLockPolicy.ValueSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The one service that turns a generated container into a lock: {@code classify -> evaluate -> select -> commit}, for
 * every automatic pass.
 *
 * <ul>
 * <li><b>World-generation feature</b> ({@code locks:lock_chests}): runs while the chunk generates and hands the lock to
 * the chunk through the existing proto-chunk staging, exactly as before.</li>
 * <li><b>New-chunk finalization</b>: once a freshly generated chunk is complete ({@code ChunkEvent.Load} with
 * {@code isNewChunk()}), its block-entity positions are checked once, on the server thread. This catches containers the
 * feature could not see: loot chests other mods' features place into a chunk after its own feature pass, and block
 * entities that were still pending NBT. Chunks loaded from disk are never scanned, except to resume a finalization that
 * was persisted before the chunk unloaded.</li>
 * <li><b>Structure replacement</b> (Respawning Structures) and <b>explicit integration</b> ({@link LocksGeneratedContainers}):
 * named regions of loaded chunks.</li>
 * </ul>
 *
 * <p>Idempotence: every pass checks existing locks and waiting decisions first, a double chest dedupes to its owning
 * half, and chance and tier come from {@link GenerationRolls}, so a container decided by one pass gets the same decision
 * from the next. Concurrency: the feature never leaves its worker thread's region; everything else runs on the server
 * thread, reads chunks only through the non-blocking {@code getChunkNow}, and commits through the lock handler, which
 * enforces 'Max Lockable Volume', persistence and client sync. Nothing here loads or generates a chunk.
 */
public final class GeneratedLockCoordinator
{
	// The new-chunk pass trusts stored items only this soon after the chunk became complete; later a player may have
	// opened a chest, which also clears its loot table.
	private static final long TRUST_WINDOW_TICKS = 20L;
	private static final long TICK_BUDGET_NANOS = 4_000_000L;

	private static final ConcurrentLinkedQueue<Task> QUEUE = new ConcurrentLinkedQueue<>();
	// Loaded chunks whose pending capability holds waiting decisions, per dimension.
	private static final Map<ResourceKey<Level>, Set<Long>> WAITING = new ConcurrentHashMap<>();

	private GeneratedLockCoordinator() {}

	// ---- Evaluation ---------------------------------------------------------------------------------------------

	/**
	 * One container decision, with no side effects. {@code lock} is set when it should get one; otherwise
	 * {@code rejection} says why not and {@code detail} explains it for operators.
	 */
	public record Evaluation(@Nullable ContainerCandidate candidate, @Nullable Rejection rejection, String detail, @Nullable LootEstimate estimate,
		@Nullable Item lock, boolean discovered)
	{
		public boolean locks()
		{
			return this.lock != null;
		}
	}

	/** The same canonical container was already decided earlier in this pass. Not counted, not logged. */
	static final Evaluation DUPLICATE = new Evaluation(null, null, "duplicate", null, null, false);

	/**
	 * Classifies, checks existing locks, rolls the chance, values the loot and selects a tier, in that order. Reads the
	 * world through {@code view} only and changes nothing.
	 *
	 * @param epoch            {@link GenerationRolls} epoch: 0 for freshly generated chunks, the game time otherwise
	 * @param trustStoredItems whether items stored without a loot table may count as generated treasure
	 * @param hasExisting      whether a lock or a waiting decision already covers part of a footprint
	 * @param dedup            per-pass canonical deduplication, or null
	 */
	public static Evaluation evaluate(ContainerView view, ServerLevel level, BlockPos pos, GenerationOrigin origin, GenerationConfig config, long epoch,
		boolean trustStoredItems, Predicate<Cuboid6i> hasExisting, @Nullable PassDeduplicator dedup)
	{
		Classification classification = GeneratedContainerClassifier.classify(view, level, pos, origin, config, trustStoredItems);
		ContainerCandidate candidate = classification.candidate();
		if(candidate == null)
			return new Evaluation(null, classification.rejection(), classification.detail(), null, null, classification.discovered());
		BlockPos anchor = candidate.anchor();
		if(dedup != null && !dedup.first(anchor.getX(), anchor.getY(), anchor.getZ()))
			return DUPLICATE;
		if(hasExisting.test(candidate.footprint()))
			return new Evaluation(candidate, Rejection.EXISTING_LOCK, "a lock, or a decision waiting for a neighbouring chunk, already covers this container",
				null, null, true);

		RandomSource rolls = GenerationRolls.forCandidate(level.getSeed(), level.dimension().location().toString(), anchor.asLong(), epoch);
		double chance = LockGenerationPolicy.chance(config.settings(), candidate.kind());
		if(!LockGenerationPolicy.passes(chance, LockGenerationPolicy.consumesRoll(chance) ? rolls.nextDouble() : 0d))
			return new Evaluation(candidate, Rejection.CHANCE_FAILED, "the roll missed the generation chance of " + chance, null, null, true);

		ValueSource source;
		LootEstimate estimate = null;
		if(candidate.lootTable() != null)
		{
			source = ValueSource.LOOT_TABLE;
			if(config.lootScaled())
			{
				estimate = LootValueCalculator.estimate(candidate.lootTable());
				// A table the server does not have fills the container with nothing, so it is not treasure.
				if(estimate.basis() == LootEstimate.Basis.MISSING_TABLE)
					return new Evaluation(candidate, Rejection.NO_GENERATED_LOOT, "loot table " + candidate.lootTable()
						+ " is not loaded on this server, so the container would open empty", estimate, null, true);
			}
		}
		else if(candidate.prefilled())
		{
			source = ValueSource.CONTENTS;
			if(config.lootScaled())
				estimate = LootValueCalculator.valueContents(candidate.contents().items());
		}
		else
			source = ValueSource.NONE;
		Decision<Item> decision = GeneratedLockPolicy.select(config.lootScaled(), source, estimate, config.tiers(), config.randomPool(),
			config.containers().unknownPolicy(), config.unknownTier(), rolls);
		return new Evaluation(candidate, decision.rejection(), decision.basis(), estimate, decision.lock(), true);
	}

	// ---- World-generation feature -------------------------------------------------------------------------------

	/** {@code locks:lock_chests}: one position offered by {@code locks:chest}. Runs on a world-generation thread. */
	public static boolean placeFeature(WorldGenLevel world, BlockPos pos, RandomSource random)
	{
		GenerationConfig config = LocksConfig.generation();
		ServerLevel level = world.getLevel();
		Evaluation evaluation = evaluate(ContainerView.worldgen(world), level, pos, GenerationOrigin.WORLDGEN_FEATURE, config, 0L, true,
			bounds -> GeneratedLocks.hasLockDuringGeneration(world, bounds), null);
		if(!evaluation.locks())
		{
			GeneratedLockDiagnostics.record(level, GenerationOrigin.WORLDGEN_FEATURE, pos, evaluation, null, false, false);
			return false;
		}
		ContainerCandidate candidate = evaluation.candidate();
		ItemStack stack = GeneratedLocks.enchant(new ItemStack(evaluation.lock()), random);
		Lockable lkb = new Lockable(candidate.footprint(), Lock.from(stack), candidate.transform(), stack, level, LockOrigin.WORLDGEN);
		GeneratedLocks.registerDuringGeneration(world, lkb);
		GeneratedLockDiagnostics.record(level, GenerationOrigin.WORLDGEN_FEATURE, pos, evaluation, null, false, false);
		return true;
	}

	// ---- Live passes --------------------------------------------------------------------------------------------

	public enum Outcome
	{
		COMMITTED,
		STAGED,
		SKIPPED,
		FAILED,
		DUPLICATE
	}

	/** Evaluates one position in a loaded chunk and commits or stages the lock. Server thread only. */
	static Outcome processLive(ServerLevel level, ContainerView.Loaded view, BlockPos pos, GenerationOrigin origin, long epoch, boolean trustStoredItems,
		PassDeduplicator dedup, GenerationConfig config)
	{
		Evaluation evaluation = evaluate(view, level, pos, origin, config, epoch, trustStoredItems, bounds -> hasLockOrWaiting(view, bounds), dedup);
		if(evaluation == DUPLICATE)
			return Outcome.DUPLICATE;
		if(!evaluation.locks())
		{
			GeneratedLockDiagnostics.record(level, origin, pos, evaluation, null, false, false);
			return Outcome.SKIPPED;
		}
		ContainerCandidate candidate = evaluation.candidate();
		boolean staged = !candidate.partnerVerified();
		Rejection failure = staged ? stage(level, view, candidate, evaluation.lock()) : commit(level, candidate, evaluation.lock());
		GeneratedLockDiagnostics.record(level, origin, pos, evaluation, failure, staged, false);
		return failure != null ? Outcome.FAILED : staged ? Outcome.STAGED : Outcome.COMMITTED;
	}

	/** The result of one region pass. */
	public record RegionResult(int created, int staged, int skipped)
	{
		public static final RegionResult NONE = new RegionResult(0, 0, 0);
	}

	/**
	 * Generates for the block entities of loaded chunks that lie inside a region: a structure that was just replaced or
	 * placed into chunks that already existed. Stored items are never trusted here, since those chunks may hold players'
	 * containers; each call is a new roll (epoch = game time) but repeated calls in one tick agree. Server thread only.
	 */
	public static RegionResult generateInRegion(ServerLevel level, Collection<LevelChunk> chunks, Predicate<BlockPos> inside, GenerationOrigin origin,
		PassDeduplicator dedup)
	{
		GenerationConfig config = LocksConfig.generation();
		if(!config.anyContainers())
			return RegionResult.NONE;
		ContainerView.Loaded view = ContainerView.loaded(level);
		long epoch = level.getGameTime();
		int created = 0, staged = 0, skipped = 0;
		for(LevelChunk chunk : chunks)
			for(BlockPos pos : new ArrayList<>(chunk.getBlockEntitiesPos()))
			{
				if(!inside.test(pos))
					continue;
				switch(processLive(level, view, pos, origin, epoch, false, dedup, config))
				{
					case COMMITTED -> ++created;
					case STAGED -> ++staged;
					case SKIPPED, FAILED -> ++skipped;
					default -> {}
				}
			}
		return new RegionResult(created, staged, skipped);
	}

	/** Commits a lock through the handler: overlap, volume and loaded-chunk checks, persistence and client sync. */
	@Nullable
	static Rejection commit(ServerLevel level, ContainerCandidate candidate, Item lockItem)
	{
		ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
		if(handler == null)
			return Rejection.COMMIT_REJECTED;
		ItemStack stack = GeneratedLocks.enchant(new ItemStack(lockItem), level.getRandom());
		Lockable lkb = new Lockable(candidate.footprint(), Lock.from(stack), candidate.transform(), stack, level, LockOrigin.WORLDGEN);
		if(!handler.add(lkb))
			return Rejection.COMMIT_REJECTED;
		// Every chunk of the footprint was just proven loaded, so these block lookups never load or wait for a chunk.
		LocksUtil.revokeCachedHandlers(level, lkb.bb);
		clearWaiting(level, lkb.bb);
		return null;
	}

	/** Records a decision that has to wait for the far half's chunk, on the owning half's chunk. */
	@Nullable
	static Rejection stage(ServerLevel level, ContainerView.Loaded view, ContainerCandidate candidate, Item lockItem)
	{
		ChunkPos chunkPos = new ChunkPos(candidate.anchor());
		LevelChunk chunk = view.chunk(chunkPos.x, chunkPos.z);
		PendingGeneratedLocks pending = chunk == null ? null : chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
		ResourceLocation item = ForgeRegistries.ITEMS.getKey(lockItem);
		if(pending == null || item == null)
			return Rejection.PERSISTENCE_FAILED;
		if(!pending.add(new PendingGeneratedLock(candidate.anchor(), candidate.footprint(), candidate.origin(), candidate.lootTable(), item.toString(),
			level.getGameTime())))
			return Rejection.PERSISTENCE_FAILED;
		chunk.setUnsaved(true);
		waiting(level).add(chunkPos.toLong());
		return null;
	}

	/** Whether a lock or a waiting decision covers part of {@code bounds}, in the chunks that are loaded. */
	public static boolean hasLockOrWaiting(ContainerView.Loaded view, Cuboid6i bounds)
	{
		return !bounds.getContainedChunks((x, z) ->
		{
			LevelChunk chunk = view.chunk(x, z);
			if(chunk == null)
				return false;
			ILockableStorage storage = chunk.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
			if(storage != null)
				for(Lockable lkb : storage.snapshot())
					if(lkb.overlaps(bounds, null))
						return true;
			PendingGeneratedLocks pending = chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
			if(pending != null)
				for(PendingGeneratedLock record : pending.snapshot())
					if(record.footprint().intersects(bounds))
						return true;
			return false;
		});
	}

	// A committed lock supersedes any decision that was waiting for the same container.
	private static void clearWaiting(ServerLevel level, Cuboid6i bounds)
	{
		bounds.getContainedChunks((x, z) ->
		{
			LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
			PendingGeneratedLocks pending = chunk == null ? null : chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
			if(pending != null)
				for(PendingGeneratedLock record : pending.snapshot())
					if(record.footprint().intersects(bounds) && pending.remove(record))
						chunk.setUnsaved(true);
			return false;
		});
	}

	// ---- New-chunk finalization and replay ----------------------------------------------------------------------

	private record Task(ServerLevel level, LevelChunk chunk, boolean scan, boolean resumed, long queuedAt) {}

	/**
	 * {@code ChunkEvent.Load}, after the chunk's lock storage was handed to the handler. Only marks and queues; the work
	 * runs later on the server thread, after other mods' load handlers, so nothing heavy happens inside a re-entrant
	 * chunk-load callback. May be called off the server thread by async chunk mods.
	 *
	 * @param newChunk {@code ChunkEvent.Load#isNewChunk()}: generated now rather than read back from disk
	 */
	public static void onChunkLoad(ServerLevel level, LevelChunk chunk, boolean newChunk)
	{
		PendingGeneratedLocks pending = chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
		if(pending == null)
			return;
		boolean resumed = !newChunk && pending.isFinalizationPending();
		if(newChunk)
		{
			// Saved with the chunk, so a chunk that unloads before the pass runs resumes it on its next load.
			pending.markFinalizationPending();
			chunk.setUnsaved(true);
		}
		else if(!resumed && pending.isEmpty() && waiting(level).isEmpty())
			return; // an ordinary reload with nothing waiting anywhere in this dimension
		QUEUE.add(new Task(level, chunk, newChunk || resumed, resumed, level.getGameTime()));
	}

	public static void onChunkUnload(Level level, ChunkPos pos)
	{
		Set<Long> waiting = WAITING.get(level.dimension());
		if(waiting != null)
			waiting.remove(pos.toLong());
	}

	public static int queued()
	{
		return QUEUE.size();
	}

	public static void clear()
	{
		QUEUE.clear();
		WAITING.clear();
	}

	/** Server tick: works through queued chunks for at most a few milliseconds, then resumes next tick. */
	public static void tick(MinecraftServer server)
	{
		long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
		boolean first = true;
		while(!QUEUE.isEmpty() && (first || System.nanoTime() < deadline))
		{
			first = false;
			Task task = QUEUE.poll();
			if(task == null)
				break;
			try
			{
				process(task);
			}
			catch(RuntimeException e)
			{
				Locks.LOGGER.error("Generated-lock pass failed for chunk {} in {}", task.chunk().getPos(), task.level().dimension().location(), e);
			}
		}
	}

	private static void process(Task task)
	{
		ServerLevel level = task.level();
		LevelChunk chunk = task.chunk();
		ChunkPos pos = chunk.getPos();
		// Unloaded since (a pending finalization is saved with it and resumes on its next load), or replaced by a newer
		// load that queued its own task.
		if(level.getChunkSource().getChunkNow(pos.x, pos.z) != chunk)
			return;
		PendingGeneratedLocks pending = chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
		ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
		ILockableStorage storage = chunk.getCapability(LocksCapabilities.LOCKABLE_STORAGE).orElse(null);
		if(pending == null || handler == null || storage == null)
			return;
		// Idempotent; guarantees the locks the chunk already carries, including ones staged by the feature, are indexed
		// before anything is checked against them.
		handler.registerChunkStorage(chunk, storage, false);
		if(task.scan() && pending.isFinalizationPending())
			finalizeChunk(level, chunk, pending, task);
		replayAround(level, chunk, pending);
	}

	private static void finalizeChunk(ServerLevel level, LevelChunk chunk, PendingGeneratedLocks pending, Task task)
	{
		GenerationConfig config = LocksConfig.generation();
		if(config.anyContainers() && !GeneratedLocks.dimensionExcluded(config, level))
		{
			ContainerView.Loaded view = ContainerView.loaded(level);
			boolean trust = !task.resumed() && level.getGameTime() - task.queuedAt() <= TRUST_WINDOW_TICKS;
			PassDeduplicator dedup = new PassDeduplicator();
			for(BlockPos pos : new ArrayList<>(chunk.getBlockEntitiesPos()))
				processLive(level, view, pos, GenerationOrigin.NEW_CHUNK_FINALIZATION, 0L, trust, dedup, config);
		}
		pending.clearFinalizationPending();
		chunk.setUnsaved(true);
	}

	// Waiting decisions are replayed when the last chunk of their footprint loads: the chunk holding them, or one of its
	// neighbours.
	private static void replayAround(ServerLevel level, LevelChunk chunk, PendingGeneratedLocks own)
	{
		Set<Long> waiting = waiting(level);
		ChunkPos center = chunk.getPos();
		if(!own.isEmpty())
		{
			waiting.add(center.toLong());
			replay(level, chunk, own);
		}
		else
			waiting.remove(center.toLong());
		for(int dx = -1; dx <= 1; ++dx)
			for(int dz = -1; dz <= 1; ++dz)
			{
				long key = ChunkPos.asLong(center.x + dx, center.z + dz);
				if((dx == 0 && dz == 0) || !waiting.contains(key))
					continue;
				LevelChunk neighbour = level.getChunkSource().getChunkNow(center.x + dx, center.z + dz);
				PendingGeneratedLocks pending = neighbour == null ? null : neighbour.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
				if(pending == null || pending.isEmpty())
					waiting.remove(key);
				else
					replay(level, neighbour, pending);
			}
	}

	private static void replay(ServerLevel level, LevelChunk holder, PendingGeneratedLocks pending)
	{
		ContainerView.Loaded view = ContainerView.loaded(level);
		GenerationConfig config = LocksConfig.generation();
		for(PendingGeneratedLock record : pending.snapshot())
		{
			if(!record.footprint().getContainedChunks((x, z) -> view.chunk(x, z) == null))
				continue; // still waiting for a chunk
			pending.remove(record);
			holder.setUnsaved(true);
			Evaluation result = resume(level, view, record, config);
			GeneratedLockDiagnostics.record(level, record.origin(), record.anchor(), result, result.locks() ? result.rejection() : null, false, true);
		}
		if(pending.isEmpty())
			waiting(level).remove(holder.getPos().toLong());
	}

	// Revalidates a waiting decision against the world as it is now, then commits the lock that was already chosen.
	// Nothing is rerolled, and a container that was removed, replaced, opened or looted meanwhile gets no lock.
	private static Evaluation resume(ServerLevel level, ContainerView.Loaded view, PendingGeneratedLock record, GenerationConfig config)
	{
		if(!config.anyContainers())
			return new Evaluation(null, Rejection.DISABLED_CATEGORY, "generated container locks were switched off while this decision waited", null, null, true);
		boolean trust = record.lootTable() == null && record.origin().freshChunk;
		Classification classification = GeneratedContainerClassifier.classify(view, level, record.anchor(), record.origin(), config, trust);
		ContainerCandidate candidate = classification.candidate();
		if(candidate == null)
			return new Evaluation(null, classification.rejection(), "no longer eligible: " + classification.detail(), null, null, true);
		if(!candidate.partnerVerified() || !candidate.anchor().equals(record.anchor()) || !candidate.footprint().equals(record.footprint()))
			return new Evaluation(candidate, Rejection.UNSUPPORTED_GEOMETRY, "the container changed shape while the decision waited", null, null, true);
		if(!Objects.equals(candidate.lootTable(), record.lootTable()))
			return new Evaluation(candidate, Rejection.NO_LOOT_TABLE, "the container was opened or its loot changed while the decision waited", null, null, true);
		if(hasLockOrWaiting(view, candidate.footprint()))
			return new Evaluation(candidate, Rejection.EXISTING_LOCK, "another pass already locked this container", null, null, true);
		Item item = lockItem(record.lockItem());
		if(item == null)
			return new Evaluation(candidate, Rejection.LOCK_TIER_UNAVAILABLE, record.lockItem() + " is no longer a registered lock item", null, null, true);
		Rejection failure = commit(level, candidate, item);
		return new Evaluation(candidate, failure, failure == null ? "committed the decision that waited for a neighbouring chunk" : "the lock handler refused the lock",
			null, item, true);
	}

	@Nullable
	private static Item lockItem(String id)
	{
		ResourceLocation key = ResourceLocation.tryParse(id);
		Item item = key == null || !ForgeRegistries.ITEMS.containsKey(key) ? null : ForgeRegistries.ITEMS.getValue(key);
		return item instanceof LockItem ? item : null;
	}

	private static Set<Long> waiting(Level level)
	{
		return WAITING.computeIfAbsent(level.dimension(), d -> ConcurrentHashMap.newKeySet());
	}

	/** For diagnostics: the waiting decisions on one loaded chunk, or none. */
	public static Collection<PendingGeneratedLock> waitingIn(LevelChunk chunk)
	{
		PendingGeneratedLocks pending = chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
		return pending == null ? List.of() : pending.snapshot();
	}
}
