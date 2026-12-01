package melonslise.locks.common.enchantment;

/**
 * Weight arithmetic for one candidate pool, over plain arrays so the odds can be unit-tested with supplied rolls
 * instead of statistical sampling. Vanilla's {@code WeightedRandom} takes integer weights, while the configured
 * multipliers are fractional, so this turns {@code baseline * factor} into integers that keep every non-Locks
 * candidate's relative odds exactly as vanilla had them.
 *
 * <p>Order of preference, smallest perturbation first:
 * <ol>
 * <li>every Locks product is a whole number (the defaults, a 2x boost, a 0 exclusion): use the products directly and
 * leave every other weight untouched, so the random sequence maps onto the same candidates vanilla would pick;</li>
 * <li>otherwise scale every weight by {@link #SCALE}: non-Locks weights by exactly {@code SCALE}, which multiplies all
 * of them by the same factor and so cannot change their relative odds, and Locks weights by the rounded product.
 * A positive product never rounds down to zero, because zero means "excluded" and is only ever asked for.</li>
 * </ol>
 */
public final class EnchantmentWeighting
{
	/** Fixed-point precision for fractional multipliers: 1/1000 of a vanilla weight unit. */
	public static final int SCALE = 1000;

	private EnchantmentWeighting() {}

	/**
	 * @param baseline each candidate's vanilla baseline weight: its rarity weight in a weighted source, 1 in a uniform
	 *                 one. Must be non-negative.
	 * @param factor   each candidate's relative factor: {@code Double.NaN} for candidates this policy does not own
	 *                 (vanilla and other mods' enchantments), otherwise a finite value {@code >= 0}
	 * @return integer weights in candidate order; 0 marks a candidate to remove before selection
	 * @throws IllegalArgumentException on mismatched arrays, negative baselines or invalid factors
	 */
	public static int[] weights(int[] baseline, double[] factor)
	{
		if(baseline.length != factor.length)
			throw new IllegalArgumentException("baseline and factor arrays differ in length");
		boolean whole = true;
		for(int i = 0; i < baseline.length; ++i)
		{
			if(baseline[i] < 0)
				throw new IllegalArgumentException("negative baseline weight at " + i);
			if(Double.isNaN(factor[i]))
				continue;
			if(!Double.isFinite(factor[i]) || factor[i] < 0d)
				throw new IllegalArgumentException("invalid factor " + factor[i] + " at " + i);
			double product = baseline[i] * factor[i];
			if(product != Math.rint(product) || product > Integer.MAX_VALUE)
				whole = false;
		}
		long[] out = new long[baseline.length];
		for(int i = 0; i < baseline.length; ++i)
		{
			boolean owned = !Double.isNaN(factor[i]);
			if(whole)
				out[i] = owned ? (long) (baseline[i] * factor[i]) : baseline[i];
			else if(!owned)
				out[i] = (long) baseline[i] * SCALE;
			else
			{
				double scaled = baseline[i] * factor[i] * SCALE;
				out[i] = scaled <= 0d ? 0L : Math.max(1L, Math.round(Math.min(scaled, (double) Long.MAX_VALUE / 4)));
			}
		}
		return fitToInt(out);
	}

	/**
	 * Brings the weights under vanilla's {@code int} total, dividing every weight by the same factor if the sum is too
	 * large. Positive weights stay positive. Only reachable with an absurdly large pool or extreme multipliers.
	 */
	static int[] fitToInt(long[] weights)
	{
		long sum = 0L;
		for(long w : weights)
			sum = saturatingAdd(sum, w);
		long divisor = sum <= Integer.MAX_VALUE ? 1L : (sum / Integer.MAX_VALUE) + 1L;
		int[] out = new int[weights.length];
		for(int i = 0; i < weights.length; ++i)
		{
			long w = weights[i] / divisor;
			if(w == 0L && weights[i] > 0L)
				w = 1L;
			out[i] = (int) Math.min(w, Integer.MAX_VALUE);
		}
		// The keep-positive rule can push the sum back over by at most one per entry; trim the largest if so.
		long total = total(out);
		while(total > Integer.MAX_VALUE)
		{
			int largest = 0;
			for(int i = 1; i < out.length; ++i)
				if(out[i] > out[largest])
					largest = i;
			long excess = total - Integer.MAX_VALUE;
			int cut = (int) Math.min(excess, out[largest] - 1L);
			if(cut <= 0)
				break;
			out[largest] -= cut;
			total -= cut;
		}
		return out;
	}

	private static long saturatingAdd(long a, long b)
	{
		long r = a + b;
		return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
	}

	public static long total(int[] weights)
	{
		long sum = 0L;
		for(int w : weights)
			sum += w;
		return sum;
	}

	/**
	 * The candidate a roll lands on, walking cumulative weights exactly like vanilla's {@code WeightedRandom}: the
	 * first candidate whose running total exceeds the roll. Zero-weight candidates can never be chosen.
	 *
	 * @param roll a value in {@code [0, total)}
	 * @return the chosen index, or -1 when the roll is outside the pool (including an empty or all-zero pool)
	 */
	public static int select(int[] weights, long roll)
	{
		if(roll < 0L)
			return -1;
		long remaining = roll;
		for(int i = 0; i < weights.length; ++i)
		{
			remaining -= weights[i];
			if(remaining < 0L)
				return i;
		}
		return -1;
	}

	/** Whether every factor leaves its candidate exactly as vanilla weighted it. */
	public static boolean isIdentity(double[] factor)
	{
		for(double f : factor)
			if(!Double.isNaN(f) && f != 1d)
				return false;
		return true;
	}
}
