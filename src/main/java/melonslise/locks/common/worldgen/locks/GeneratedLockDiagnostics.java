package melonslise.locks.common.worldgen.locks;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Bounded counters for the generated-container passes, per dimension and pass, since the server started: what was
 * discovered, what was eligible, and the outcome of every decision by reason. Read by {@code /locks generation stats}
 * and, with 'Generation Diagnostics', written to the log. Nothing here scans the world; counts are only incremented by
 * the passes themselves. Thread-safe, since the world-generation feature runs on worker threads.
 */
public final class GeneratedLockDiagnostics
{
	public static final String DISCOVERED = "discovered", ELIGIBLE = "eligible", COMMITTED = "committed", STAGED = "staged", REPLAYED_PREFIX = "replayed_";

	private static final Map<Key, LongAdder> COUNTS = new ConcurrentHashMap<>();
	// SUMMARY interval, in server ticks (five minutes).
	private static final int SUMMARY_TICKS = 6000;
	private static volatile long lastSummaryTotal;
	private static int ticksSinceSummary;

	private GeneratedLockDiagnostics() {}

	public record Key(String dimension, GenerationOrigin origin, String outcome) {}

	/**
	 * Records one decision. Positions that are not containers generation handles are not counted at all.
	 *
	 * @param failure set when a chosen lock could not be committed or staged
	 * @param staged  whether the lock was staged to wait for a neighbouring chunk instead of being committed
	 * @param replay  a waiting decision being completed: counted as {@code replayed_<outcome>} only, since the container
	 *                was already counted as discovered when it was staged
	 */
	public static void record(ServerLevel level, GenerationOrigin origin, BlockPos pos, GeneratedLockCoordinator.Evaluation evaluation,
		@Nullable Rejection failure, boolean staged, boolean replay)
	{
		if(!evaluation.discovered())
			return;
		String dimension = level.dimension().location().toString();
		String outcome = failure != null ? failure.id : evaluation.lock() != null ? (staged ? STAGED : COMMITTED)
			: evaluation.rejection() != null ? evaluation.rejection().id : "skipped";
		if(replay)
			outcome = REPLAYED_PREFIX + outcome;
		else
		{
			increment(dimension, origin, DISCOVERED);
			if(evaluation.candidate() != null && evaluation.rejection() != Rejection.EXISTING_LOCK)
				increment(dimension, origin, ELIGIBLE);
		}
		increment(dimension, origin, outcome);
		if(LocksConfig.generation().containers().diagnostics() == DiagnosticsLevel.DEBUG)
		{
			ContainerCandidate candidate = evaluation.candidate();
			LootEstimate estimate = evaluation.estimate();
			Locks.LOGGER.info("[Locks generation] {} {} {} {}: {}, loot table {}, value {}: {}", origin.id, dimension, pos.toShortString(),
				candidate != null ? candidate.blockId() : "-", outcome, candidate == null || candidate.lootTable() == null ? "none" : candidate.lootTable(),
				estimate == null ? "not valued" : String.format(Locale.ROOT, "%.1f %s", estimate.expectedValue(), estimate.completeness().id()),
				evaluation.detail());
		}
	}

	private static void increment(String dimension, GenerationOrigin origin, String outcome)
	{
		COUNTS.computeIfAbsent(new Key(dimension, origin, outcome), k -> new LongAdder()).increment();
	}

	/** A copy of every counter, sorted for display. */
	public static Map<Key, Long> snapshot()
	{
		Map<Key, Long> copy = new TreeMap<>((a, b) ->
		{
			int c = a.dimension().compareTo(b.dimension());
			if(c == 0)
				c = a.origin().compareTo(b.origin());
			return c != 0 ? c : a.outcome().compareTo(b.outcome());
		});
		COUNTS.forEach((key, adder) -> copy.put(key, adder.sum()));
		return copy;
	}

	/** Server-thread tick: writes the SUMMARY line when something new happened in the last interval. */
	public static void tick()
	{
		if(++ticksSinceSummary < SUMMARY_TICKS)
			return;
		ticksSinceSummary = 0;
		if(LocksConfig.generation().containers().diagnostics() != DiagnosticsLevel.OFF)
			logSummary(false);
	}

	public static void onServerStopped()
	{
		if(LocksConfig.generation().containers().diagnostics() != DiagnosticsLevel.OFF)
			logSummary(true);
		COUNTS.clear();
		lastSummaryTotal = 0L;
		ticksSinceSummary = 0;
	}

	private static void logSummary(boolean always)
	{
		long total = 0L;
		Map<String, Map<String, Long>> byDimension = new TreeMap<>();
		for(Map.Entry<Key, Long> entry : snapshot().entrySet())
		{
			total += entry.getValue();
			byDimension.computeIfAbsent(entry.getKey().dimension(), d -> new TreeMap<>()).merge(entry.getKey().outcome(), entry.getValue(), Long::sum);
		}
		if(total == 0L || (!always && total == lastSummaryTotal))
			return;
		lastSummaryTotal = total;
		byDimension.forEach((dimension, outcomes) -> Locks.LOGGER.info("[Locks generation] {} since start: {}", dimension, outcomes));
	}
}
