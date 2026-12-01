package melonslise.locks.common.key;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;

/**
 * What one key gesture does to the locks at a target, decided before anything changes. Pure, so it is unit-tested.
 *
 * <p>The gesture presents a set of credentials (one key, a key ring's keys, worn rings) or the Master Key's explicit
 * universal authority. The <em>authorized</em> records are the distinct records it matches. If any of them is locked,
 * every authorized record is unlocked; otherwise every authorized record is locked. Records are never toggled one by one,
 * so overlapping records in mixed states always converge on one state, a record seen twice (through two chunk indexes, or
 * matched by two equal keys) changes once, and the result never depends on iteration order. Records the gesture does not
 * match are never touched and keep denying access if they are locked.
 */
public final class KeyUseDecision
{
	private KeyUseDecision() {}

	/** One lock record at the target, as the decision needs it. */
	public record RecordFact(int recordId, boolean locked, Credential credential) {}

	/** What a gesture presents. */
	public record Actor(boolean universal, Set<Credential> credentials)
	{
		public static Actor master()
		{
			return new Actor(true, Set.of());
		}

		public static Actor of(Collection<Credential> credentials)
		{
			return new Actor(false, Set.copyOf(credentials));
		}

		public boolean opens(Credential credential)
		{
			return this.universal || (credential != null && this.credentials.contains(credential));
		}
	}

	/**
	 * @param authorized   distinct record ids the gesture acts on, ascending; empty when it matches nothing
	 * @param unlock       the state the authorized records are set to: true = unlocked, false = locked
	 * @param stillBlocked whether a record the gesture does not match is locked, so the target stays shut afterwards
	 */
	public record Outcome(List<Integer> authorized, boolean unlock, boolean stillBlocked)
	{
		public boolean acts()
		{
			return !this.authorized.isEmpty();
		}
	}

	public static Outcome decide(Collection<RecordFact> records, Actor actor)
	{
		List<RecordFact> distinct = distinct(records);
		List<Integer> authorized = new ArrayList<>();
		boolean anyAuthorizedLocked = false, unmatchedLocked = false;
		for(RecordFact fact : distinct)
		{
			if(actor.opens(fact.credential()))
			{
				authorized.add(fact.recordId());
				anyAuthorizedLocked |= fact.locked();
			}
			else if(fact.locked())
				unmatchedLocked = true;
		}
		return new Outcome(List.copyOf(authorized), anyAuthorizedLocked, unmatchedLocked);
	}

	/** One fact per record id (the first seen), ordered by record id so every caller sees the same order. */
	public static List<RecordFact> distinct(Collection<RecordFact> records)
	{
		IntSet seen = new IntOpenHashSet();
		List<RecordFact> out = new ArrayList<>(records.size());
		for(RecordFact fact : records)
			if(seen.add(fact.recordId()))
				out.add(fact);
		out.sort(Comparator.comparingInt(RecordFact::recordId));
		return out;
	}
}
