package melonslise.locks.common.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A validated weighted pool of lock types. Pure and generic, so the same code serves the runtime ({@code Item}
 * entries) and the unit tests (plain strings).
 *
 * <p>Built from the config's two parallel lists. Every rejected entry produces a diagnostic naming the key and the
 * value; zero weights are excluded on purpose (that is how a pack removes a tier) and produce no warning. An empty
 * effective pool is legal and simply never yields a lock.
 */
public final class LockPool<T>
{
	private final List<T> values;
	private final int[] cumulative;
	private final int total;

	private LockPool(List<T> values, int[] cumulative, int total)
	{
		this.values = values;
		this.cumulative = cumulative;
		this.total = total;
	}

	public static <T> LockPool<T> empty()
	{
		return new LockPool<>(List.of(), new int[0], 0);
	}

	public boolean isEmpty()
	{
		return this.total <= 0;
	}

	public int totalWeight()
	{
		return this.total;
	}

	public int size()
	{
		return this.values.size();
	}

	public List<T> values()
	{
		return this.values;
	}

	/**
	 * The entry a roll lands on.
	 *
	 * @param roll a value in {@code [0, totalWeight())}, normally {@code random.nextInt(totalWeight())}
	 * @return the chosen entry, or null for an empty pool or an out-of-range roll
	 */
	public T pick(int roll)
	{
		if(roll < 0 || roll >= this.total)
			return null;
		for(int i = 0; i < this.cumulative.length; ++i)
			if(roll < this.cumulative[i])
				return this.values.get(i);
		return null;
	}

	/**
	 * Parses two aligned config lists.
	 *
	 * @param idKey      config key of the id list, for diagnostics
	 * @param weightKey  config key of the weight list, for diagnostics
	 * @param resolver   maps one id to its value, or returns null after adding its own reason to {@code diagnostics}
	 * @param diagnostics receives one human-readable line per rejected value
	 */
	public static <T> LockPool<T> parse(String idKey, List<? extends String> ids, String weightKey, List<? extends Number> weights,
		Function<String, T> resolver, List<String> diagnostics)
	{
		if(ids.size() != weights.size())
			diagnostics.add("'" + idKey + "' has " + ids.size() + " entries but '" + weightKey + "' has " + weights.size()
				+ "; only the first " + Math.min(ids.size(), weights.size()) + " pairs are used");
		int n = Math.min(ids.size(), weights.size());
		List<T> values = new ArrayList<>(n);
		List<Integer> kept = new ArrayList<>(n);
		long running = 0L;
		for(int i = 0; i < n; ++i)
		{
			String id = ids.get(i);
			Number raw = weights.get(i);
			if(raw == null || !isWholeFinite(raw))
			{
				diagnostics.add("'" + weightKey + "' entry " + (i + 1) + " (" + raw + ") for '" + id + "' is not a whole number; entry ignored");
				continue;
			}
			long weight = raw.longValue();
			if(weight < 0L)
			{
				diagnostics.add("'" + weightKey + "' entry " + (i + 1) + " (" + weight + ") for '" + id + "' is negative; entry ignored");
				continue;
			}
			if(weight == 0L)
				continue;
			T value = resolver.apply(id);
			if(value == null)
				continue;
			if(running + weight > Integer.MAX_VALUE)
			{
				diagnostics.add("'" + weightKey + "' total weight exceeds " + Integer.MAX_VALUE + " at entry " + (i + 1) + " ('" + id + "'); it and every later entry are ignored");
				break;
			}
			running += weight;
			values.add(value);
			kept.add((int) running);
		}
		int[] cumulative = new int[kept.size()];
		for(int i = 0; i < cumulative.length; ++i)
			cumulative[i] = kept.get(i);
		return new LockPool<>(List.copyOf(values), cumulative, (int) running);
	}

	private static boolean isWholeFinite(Number n)
	{
		if(n instanceof Double || n instanceof Float)
		{
			double d = n.doubleValue();
			return Double.isFinite(d) && d == Math.rint(d);
		}
		return true;
	}
}
