package melonslise.locks.common.compat.door;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

/**
 * The authorization rule every door operation goes through, kept free of Minecraft types so it is unit-tested on its
 * own. It reuses the lock's existing semantics and adds no second ownership system:
 * <ul>
 * <li>an open lock never blocks anything;</li>
 * <li>a closed lock vetoes opening any of the blocks it protects, and any change to the door's structure;</li>
 * <li>closing is always allowed under a lock (the caller still validates destinations);</li>
 * <li>a <em>verified</em> player interaction may open the player's own Awareness lock without unlocking it. Every other
 * lock in the same operation still applies, and actorless requests (redstone, sensors, scheduled ticks, mobs) never get
 * Awareness rights, whoever built or powered the mechanism.</li>
 * </ul>
 * Every affected lock is evaluated; one unlocked or owner-authorized record never hides another locked one.
 */
public final class DoorAuthorization
{
	private DoorAuthorization() {}

	public enum Request
	{
		OPEN,
		CLOSE,
		/** A change to the door's structure or configuration, such as adding panels or switching an opening mode. */
		MODIFY
	}

	/**
	 * What the policy needs to know about one lock record.
	 *
	 * @param recordId       the placed record's identity ({@code Lockable.id}), used to deduplicate
	 * @param locked         whether the lock is shut
	 * @param awarenessOwner the owner of an effective Awareness enchantment on the lock, or null when it has none
	 */
	public record LockFact(int recordId, boolean locked, @Nullable UUID awarenessOwner) {}

	/**
	 * Who is asking. {@code verified} is true only for a player interaction the server has checked itself (live
	 * dimension, loaded target, interaction reach); a remembered or client-supplied player is not verified.
	 */
	public record Actor(@Nullable UUID player, boolean verified)
	{
		public static final Actor AUTOMATION = new Actor(null, false);

		public static Actor verifiedPlayer(UUID player)
		{
			return new Actor(player, true);
		}

		boolean mayUseAwareness(@Nullable UUID owner)
		{
			return this.verified && this.player != null && owner != null && owner.equals(this.player);
		}
	}

	/** @param deniedBy the record id of the first denying lock in record-id order, or -1 when allowed */
	public record Decision(boolean allowed, int deniedBy)
	{
		static final Decision ALLOW = new Decision(true, -1);
	}

	public static Decision decide(Request request, Collection<LockFact> locks, Actor actor)
	{
		if(request == Request.CLOSE)
			return Decision.ALLOW;
		// Deduplicate by record identity (the same record can be reached from several blocks of one door) and order
		// by id, so the denying record reported is deterministic.
		Map<Integer, LockFact> unique = new LinkedHashMap<>();
		for(LockFact fact : locks)
			unique.merge(fact.recordId(), fact, (a, b) -> a.locked() || !b.locked() ? a : b);
		List<LockFact> ordered = unique.values().stream().sorted(Comparator.comparingInt(LockFact::recordId)).toList();
		for(LockFact fact : ordered)
		{
			if(!fact.locked())
				continue;
			if(request == Request.OPEN && actor.mayUseAwareness(fact.awarenessOwner()))
				continue;
			return new Decision(false, fact.recordId());
		}
		return Decision.ALLOW;
	}
}
