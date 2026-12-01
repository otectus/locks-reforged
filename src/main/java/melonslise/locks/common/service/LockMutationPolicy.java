package melonslise.locks.common.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.ToIntFunction;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;

/**
 * The counting rules behind every {@code /locks} result, over plain values so they can be reasoned about and
 * unit-tested without a running game. {@link LockMutationService} gathers what actually happened to each record and
 * asks here what it means; the command layer only formats the answer.
 *
 * <p>A zero is an ordinary answer ("nothing needed to change", "no lock here"), never an error. Errors — bad
 * arguments, unloaded chunks, exceeded budgets, invalid records — are thrown before anything is mutated.
 */
public final class LockMutationPolicy
{
	public enum Operation
	{
		/** Lock again, keeping the combination. */
		RELOCK_KEEP,
		/** Lock again and replace the server-side combination. */
		RELOCK_REROLL,
		UNLOCK
	}

	/**
	 * What happened to one distinct record.
	 *
	 * @param wasLocked   lock state before the operation
	 * @param isLocked    lock state after it
	 * @param doorsClosed open door halves the operation physically closed
	 */
	public record Outcome(boolean wasLocked, boolean isLocked, int doorsClosed) {}

	private LockMutationPolicy() {}

	/**
	 * Whether one record counts toward the command's integer result.
	 * <ul>
	 * <li>{@code relock} (keep) counts records whose persistent state or door state changed: a lock that was open, or
	 * a locked lock whose door stood open. An already-locked, already-closed record is a redundant no-op and counts 0,
	 * even though its picking sessions were still invalidated.</li>
	 * <li>{@code relock reroll} counts every record successfully reset, because the combination always changed —
	 * except on a one-pin lock, which has a single valid permutation and still counts as a processed reset.</li>
	 * <li>{@code unlock} counts records that were locked.</li>
	 * </ul>
	 */
	public static boolean counts(Operation op, Outcome outcome)
	{
		return switch(op)
		{
			case RELOCK_KEEP -> (!outcome.wasLocked() && outcome.isLocked()) || outcome.doorsClosed() > 0;
			case RELOCK_REROLL -> outcome.isLocked();
			case UNLOCK -> outcome.wasLocked() && !outcome.isLocked();
		};
	}

	public static int total(Operation op, Collection<Outcome> outcomes)
	{
		int total = 0;
		for(Outcome outcome : outcomes)
			if(counts(op, outcome))
				++total;
		return total;
	}

	/**
	 * Keeps the first element for each distinct placed-record id, in order. Records are chunk-referenced, so a lock
	 * spanning two chunks is seen once per chunk; it must still be one target. Identity is the record id, never the
	 * key credential: two different locks paired to the same key are two targets.
	 */
	public static <T> List<T> distinctByRecord(Collection<T> records, ToIntFunction<T> recordId)
	{
		IntSet seen = new IntOpenHashSet();
		List<T> out = new ArrayList<>(records.size());
		for(T record : records)
			if(seen.add(recordId.applyAsInt(record)))
				out.add(record);
		return out;
	}

	public enum Query
	{
		EXISTS,
		LOCKED,
		UNLOCKED,
		COUNT
	}

	/**
	 * The integer answer to {@code /locks query}, given the lock state of every distinct record covering the position.
	 * Absence is not an unlocked lock: {@code unlocked} needs at least one record and every one of them open.
	 */
	public static int query(Query query, Collection<Boolean> lockedStates)
	{
		return switch(query)
		{
			case EXISTS -> lockedStates.isEmpty() ? 0 : 1;
			case LOCKED -> lockedStates.contains(Boolean.TRUE) ? 1 : 0;
			case UNLOCKED -> !lockedStates.isEmpty() && !lockedStates.contains(Boolean.TRUE) ? 1 : 0;
			case COUNT -> lockedStates.size();
		};
	}

	/** Whether {@code ensure} has to create a lock: only when no record covers the target at all. */
	public static boolean ensureCreates(int coveringRecords)
	{
		return coveringRecords == 0;
	}
}
