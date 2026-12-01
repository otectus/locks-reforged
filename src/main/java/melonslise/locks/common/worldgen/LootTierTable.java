package melonslise.locks.common.worldgen;

import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Loot-scaled tier selection: the highest lock tier whose minimum loot value a container's estimated loot reaches.
 * Pure and generic like {@link LockPool}. A value below every threshold yields no lock at all — that is the existing
 * "poor chests stay unlocked" rule, reported as {@code below_value_threshold}.
 */
public final class LootTierTable<T>
{
	private final NavigableMap<Double, T> tiers;

	private LootTierTable(NavigableMap<Double, T> tiers)
	{
		this.tiers = tiers;
	}

	public static <T> LootTierTable<T> empty()
	{
		return new LootTierTable<>(new TreeMap<>());
	}

	public boolean isEmpty()
	{
		return this.tiers.isEmpty();
	}

	/** The tier for an estimated loot value, or null when the value is below every threshold (or not a number). */
	public T tierFor(double lootValue)
	{
		Tier<T> tier = this.tierEntryFor(lootValue);
		return tier == null ? null : tier.value();
	}

	/** One tier and the minimum loot value that reaches it. */
	public record Tier<T>(double threshold, T value) {}

	/** Like {@link #tierFor}, also giving the threshold that was reached. */
	public Tier<T> tierEntryFor(double lootValue)
	{
		if(Double.isNaN(lootValue))
			return null;
		var entry = this.tiers.floorEntry(lootValue);
		return entry == null ? null : new Tier<>(entry.getKey(), entry.getValue());
	}

	/**
	 * {@code candidate}, raised to {@code floor} when it ranks below it: so a lock chosen some other way is never weaker
	 * than a tier the loot is already known to reach. A candidate that has no threshold of its own ranks below every
	 * tier. With no floor the candidate is returned unchanged.
	 */
	public T atLeast(T candidate, Tier<T> floor)
	{
		if(floor == null)
			return candidate;
		double rank = Double.NaN;
		for(var entry : this.tiers.entrySet())
			if(entry.getValue().equals(candidate))
				rank = entry.getKey();
		return Double.isNaN(rank) || rank < floor.threshold() ? floor.value() : candidate;
	}

	public static <T> LootTierTable<T> parse(String idKey, List<? extends String> ids, String tierKey, List<? extends Number> thresholds,
		Function<String, T> resolver, List<String> diagnostics)
	{
		if(ids.size() != thresholds.size())
			diagnostics.add("'" + tierKey + "' has " + thresholds.size() + " entries but '" + idKey + "' has " + ids.size()
				+ "; only the first " + Math.min(ids.size(), thresholds.size()) + " pairs are used");
		int n = Math.min(ids.size(), thresholds.size());
		TreeMap<Double, T> tiers = new TreeMap<>();
		for(int i = 0; i < n; ++i)
		{
			Number raw = thresholds.get(i);
			double threshold = raw == null ? Double.NaN : raw.doubleValue();
			String id = ids.get(i);
			if(!Double.isFinite(threshold) || threshold < 0d)
			{
				diagnostics.add("'" + tierKey + "' entry " + (i + 1) + " (" + raw + ") for '" + id + "' is not a finite, non-negative value; tier ignored");
				continue;
			}
			T value = resolver.apply(id);
			if(value == null)
				continue;
			if(tiers.containsKey(threshold))
				diagnostics.add("'" + tierKey + "' repeats the threshold " + threshold + "; '" + id + "' replaces the earlier tier at that value");
			tiers.put(threshold, value);
		}
		return new LootTierTable<>(tiers);
	}
}
