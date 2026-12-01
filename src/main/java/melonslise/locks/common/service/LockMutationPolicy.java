package melonslise.locks.common.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;

/**
 * The counting rules behind every {@code /locks} result, over plain values so they can be reasoned about and
 * unit-tested without a running game. {@link LockMutationService} gathers what actually happened to each record and
 * asks here what it means; the command layer only formats the answer.
 *
 * <p>State-changing commands return how many distinct records are now in the requested state, counting records that
 * already were: retrying a reset returns the same number, and "already locked" never looks like a failure. How many
 * records actually changed (or were created) is reported in the feedback. A command with nothing to act on fails instead
 * of inventing a count. Queries return plain counts, where 0 is an ordinary answer, never an error.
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

	/** Whether the record ended in the state the operation asked for. This is what the command's result counts. */
	public static boolean reached(Operation op, Outcome outcome)
	{
		return op == Operation.UNLOCK ? !outcome.isLocked() : outcome.isLocked();
	}

	public static int matched(Operation op, Collection<Outcome> outcomes)
	{
		int total = 0;
		for(Outcome outcome : outcomes)
			if(reached(op, outcome))
				++total;
		return total;
	}

	/**
	 * Whether one record actually changed, for feedback.
	 * <ul>
	 * <li>{@code relock} (keep): a lock that was open, or a locked lock whose door stood open. An already-locked,
	 * already-closed record changed nothing, even though its picking sessions were still invalidated.</li>
	 * <li>{@code relock reroll}: every record successfully reset, because the combination changed — except on a one-pin
	 * lock, which has a single valid permutation and still counts as a processed reset.</li>
	 * <li>{@code unlock}: records that were locked.</li>
	 * </ul>
	 */
	public static boolean changed(Operation op, Outcome outcome)
	{
		return switch(op)
		{
			case RELOCK_KEEP -> (!outcome.wasLocked() && outcome.isLocked()) || outcome.doorsClosed() > 0;
			case RELOCK_REROLL -> outcome.isLocked();
			case UNLOCK -> outcome.wasLocked() && !outcome.isLocked();
		};
	}

	public static int changed(Operation op, Collection<Outcome> outcomes)
	{
		int total = 0;
		for(Outcome outcome : outcomes)
			if(changed(op, outcome))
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
		/** Records that are locked. The default predicate. */
		LOCKED,
		/** Records that are unlocked. */
		UNLOCKED,
		/** Every record, whatever its state. */
		PRESENT,
		/** 1 when any record is there, else 0 (kept from 1.8.0). */
		EXISTS,
		/** Alias of {@link #PRESENT} (kept from 1.8.0). */
		COUNT
	}

	/** The integer answer to a query, given the lock state of every distinct record it covers. */
	public static int query(Query query, Collection<Boolean> lockedStates)
	{
		int locked = 0;
		for(Boolean state : lockedStates)
			if(Boolean.TRUE.equals(state))
				++locked;
		return switch(query)
		{
			case LOCKED -> locked;
			case UNLOCKED -> lockedStates.size() - locked;
			case PRESENT, COUNT -> lockedStates.size();
			case EXISTS -> lockedStates.isEmpty() ? 0 : 1;
		};
	}

	/** Whether {@code ensure} has to create a lock: only when no record touches the target at all. */
	public static boolean ensureCreates(int coveringRecords)
	{
		return coveringRecords == 0;
	}

	public enum EnsureVerdict
	{
		/** Nothing protects the target: create exactly one lock of the requested type. */
		CREATE,
		/** Every record on the target is of the requested type: keep them, lock them again. */
		REUSE,
		/** A record of another type is there: report it, change nothing, never replace or "upgrade" it. */
		CONFLICT
	}

	/** What {@code ensure} does, given the lock item of every record already on the target and the requested one. */
	public static EnsureVerdict ensure(Collection<String> existingItems, String requestedItem)
	{
		if(existingItems.isEmpty())
			return EnsureVerdict.CREATE;
		for(String item : existingItems)
			if(!Objects.equals(item, requestedItem))
				return EnsureVerdict.CONFLICT;
		return EnsureVerdict.REUSE;
	}
}
