package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.Nullable;

import melonslise.locks.common.worldgen.locks.LootEstimate.Basis;
import melonslise.locks.common.worldgen.locks.LootTableModel.AddEnchantLevels;
import melonslise.locks.common.worldgen.locks.LootTableModel.Binomial;
import melonslise.locks.common.worldgen.locks.LootTableModel.CompositeEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.Constant;
import melonslise.locks.common.worldgen.locks.LootTableModel.EmptyEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.Entry;
import melonslise.locks.common.worldgen.locks.LootTableModel.ItemEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.ItemFunction;
import melonslise.locks.common.worldgen.locks.LootTableModel.LimitCount;
import melonslise.locks.common.worldgen.locks.LootTableModel.NumberModel;
import melonslise.locks.common.worldgen.locks.LootTableModel.OpaqueEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.Pool;
import melonslise.locks.common.worldgen.locks.LootTableModel.SetCount;
import melonslise.locks.common.worldgen.locks.LootTableModel.StackEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.TableEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.TagEntry;
import melonslise.locks.common.worldgen.locks.LootTableModel.Uniform;
import melonslise.locks.common.worldgen.locks.LootTableModel.UnknownNumber;

/**
 * Prices loot tables from their {@link LootTableModel}s, as an <b>estimate</b> of one fill at a reference luck of 0,
 * never by rolling real loot. Pure: item values, tag contents and the table set are supplied by the caller, so the
 * same code runs on world-generation threads and in unit tests.
 *
 * <p>Each pool is valued like vanilla draws it: {@code rolls} draws, each landing on one weighted candidate, where
 * composite entries expand into the candidates they contribute. A stack is worth {@code base value x rarity multiplier
 * x (1 + enchantment levels x bonus) x sqrt(count)}, the formula the generation config already documents.
 *
 * <p>The estimate keeps <em>unknown</em> apart from <em>empty</em>: an entry serializer without a handler (and no
 * configured value), a missing referenced table, or a reference cycle is an unpriced candidate that keeps its weight
 * and raises the table's {@linkplain LootEstimate#unknownShare() unknown share}. It is never priced as zero. Precedence
 * is fixed: an exact table override, then the built-in handlers and configured entry-type values, then the unknown
 * share for everything else.
 */
public final class LootValueEstimator
{
	public static final int MAX_TABLE_DEPTH = 16;
	public static final int MAX_CANDIDATES_PER_POOL = 4096;
	public static final double MAX_VALUE = 1.0E9d;
	private static final double EPSILON = 1.0E-9d;

	private LootValueEstimator() {}

	/** Item values and tag contents, from the live registries at runtime or from fixtures in tests. */
	public interface Pricing
	{
		/** One stack's value for an item id, expected count and enchantment levels; 0 or NaN for an unknown item. */
		double stackValue(String item, double count, double enchantLevels);

		/** The item ids in an item tag; empty when the tag is unknown or empty. */
		List<String> tagItems(String tag);
	}

	/** The loot tables known to the caller, by qualified id. */
	@FunctionalInterface
	public interface Tables
	{
		@Nullable
		LootTableModel get(String id);
	}

	/**
	 * Administrator overrides: exact loot-table values ('Loot Table Value Overrides') and per-draw values for entry
	 * serializers that have no built-in handler ('Loot Entry Type Values').
	 */
	public record Overrides(Map<String, Double> tables, Map<String, Double> entryTypes)
	{
		public static final Overrides NONE = new Overrides(Map.of(), Map.of());
	}

	/** Estimates one table by id. A missing table is {@link Basis#MISSING_TABLE}, never a value. */
	public static LootEstimate estimate(String tableId, Tables tables, Pricing pricing, Overrides overrides)
	{
		String id = LootIds.qualify(tableId);
		if(id == null)
			return LootEstimate.unknown(Basis.MISSING_TABLE);
		Double override = overrides.tables().get(id);
		if(override != null)
			return LootEstimate.complete(bound(override), Basis.TABLE_OVERRIDE);
		LootTableModel model = tables.get(id);
		if(model == null)
			return LootEstimate.unknown(Basis.MISSING_TABLE);
		if(model.invalid)
			return LootEstimate.unknown(Basis.INVALID_TABLE);
		Run run = new Run(tables, pricing, overrides);
		run.visiting.add(id);
		Value value = run.table(model, 0);
		Completeness completeness;
		if(value.unknownShare >= 1d - EPSILON)
			completeness = Completeness.UNKNOWN;
		else if(value.unknownShare > EPSILON || run.uncertainScale)
			completeness = Completeness.PARTIAL;
		else
			completeness = Completeness.COMPLETE;
		return new LootEstimate(value.known, completeness, run.unsupported, value.unknownShare, Basis.ESTIMATED, run.assumed, run.missing, run.cyclic);
	}

	/** Values a container's stored items, one stack each. Contents are exact, so the result is complete. */
	public static LootEstimate valueContents(List<ContainerContents.ItemFact> items, Pricing pricing)
	{
		double total = 0d;
		for(ContainerContents.ItemFact item : items)
			total += positive(pricing.stackValue(item.item(), item.count(), item.enchantLevels()));
		return LootEstimate.complete(bound(total), Basis.CONTENTS);
	}

	/**
	 * The mean of an integer-valued number provider, as vanilla's {@code getInt} draws it: constants round, a uniform
	 * range is inclusive and yields its minimum when the maximum is lower, a binomial is {@code n x p}.
	 */
	public static double averageInt(NumberModel model, double fallback)
	{
		if(model instanceof Constant c)
			return Math.round(c.value());
		if(model instanceof Uniform u)
		{
			double min = averageInt(u.min(), fallback), max = averageInt(u.max(), fallback);
			if(!Double.isFinite(min) || !Double.isFinite(max))
				return fallback;
			return max > min ? (min + max) / 2d : min;
		}
		if(model instanceof Binomial b)
		{
			double n = averageInt(b.n(), fallback), p = averageFloat(b.p(), 0d);
			return Double.isFinite(n) && Double.isFinite(p) ? Math.max(0d, n) * Math.max(0d, Math.min(1d, p)) : fallback;
		}
		return fallback;
	}

	private static double averageFloat(NumberModel model, double fallback)
	{
		if(model instanceof Constant c)
			return c.value();
		if(model instanceof Uniform u)
			return (averageFloat(u.min(), fallback) + averageFloat(u.max(), fallback)) / 2d;
		if(model instanceof Binomial b)
			return averageInt(b, fallback);
		return fallback;
	}

	private static boolean isUnknown(NumberModel model)
	{
		if(model instanceof UnknownNumber)
			return true;
		if(model instanceof Uniform u)
			return isUnknown(u.min()) || isUnknown(u.max());
		if(model instanceof Binomial b)
			return isUnknown(b.n()) || isUnknown(b.p());
		return false;
	}

	static double bound(double value)
	{
		return Double.isFinite(value) ? Math.max(0d, Math.min(MAX_VALUE, value)) : 0d;
	}

	private static double positive(double value)
	{
		return Double.isFinite(value) && value > 0d ? Math.min(MAX_VALUE, value) : 0d;
	}

	private static double probability(double p)
	{
		return Double.isFinite(p) ? Math.max(0d, Math.min(1d, p)) : 0d;
	}

	/**
	 * A priced draw target or whole table: {@code known} is the value of what could be priced, {@code unknownShare}
	 * the fraction of it that could not.
	 */
	private record Value(double known, double unknownShare) {}

	private static final Value UNPRICED = new Value(0d, 1d);

	/** One weighted candidate of a pool's draw. */
	private record Candidate(double weight, double value, double unknownShare) {}

	private static final class Run
	{
		final Tables tables;
		final Pricing pricing;
		final Overrides overrides;
		final Set<String> visiting = new HashSet<>();
		final Map<String, Value> memo = new HashMap<>();
		final Set<String> unsupported = new TreeSet<>(), assumed = new TreeSet<>(), missing = new TreeSet<>();
		boolean cyclic;
		// Set when a pool's roll count could not be read, or a draw was too large to expand, so even a table without
		// unpriced entries is only a lower bound.
		boolean uncertainScale;

		Run(Tables tables, Pricing pricing, Overrides overrides)
		{
			this.tables = tables;
			this.pricing = pricing;
			this.overrides = overrides;
		}

		Value table(LootTableModel model, int depth)
		{
			this.assumed.addAll(model.assumedTypes);
			double known = 0d, draws = 0d, unknownDraws = 0d;
			for(Pool pool : model.pools)
			{
				double chance = probability(pool.chance());
				if(chance <= 0d)
					continue;
				double rolls;
				if(isUnknown(pool.rolls()))
				{
					// A roll count from another mod: assume one roll, and say the scale is uncertain.
					rolls = 1d;
					this.uncertainScale = true;
				}
				else
					rolls = Math.max(0d, Math.min(1.0E6d, averageInt(pool.rolls(), 1d)));
				if(rolls <= 0d)
					continue;
				List<Candidate> candidates = new ArrayList<>();
				for(Entry entry : pool.entries())
					this.expand(entry, 1d, candidates, pool.functions(), model.functions, depth);
				double total = 0d, weightedKnown = 0d, weightedUnknown = 0d;
				for(Candidate c : candidates)
				{
					total += c.weight();
					weightedKnown += c.weight() * c.value();
					weightedUnknown += c.weight() * c.unknownShare();
				}
				// No candidate with positive weight: vanilla draws nothing from this pool.
				if(total <= 0d)
					continue;
				double poolDraws = chance * rolls;
				known += poolDraws * weightedKnown / total;
				draws += poolDraws;
				unknownDraws += poolDraws * weightedUnknown / total;
			}
			return new Value(bound(known), draws > 0d ? unknownDraws / draws : 0d);
		}

		// Adds the candidates an entry contributes to one draw. inclusion is the probability that the entry is reached
		// at all; its own conditions are applied here. Weighting candidates by their inclusion probability is an
		// approximation of conditional entries, which loot tables for containers rarely use.
		void expand(Entry entry, double inclusion, List<Candidate> out, List<ItemFunction> poolFunctions, List<ItemFunction> tableFunctions, int depth)
		{
			double p = inclusion * probability(entry.chance());
			if(p <= 0d)
				return;
			if(out.size() >= MAX_CANDIDATES_PER_POOL)
			{
				this.uncertainScale = true;
				return;
			}
			if(entry instanceof CompositeEntry composite)
			{
				double reach = p;
				for(Entry child : composite.children())
				{
					if(reach <= 0d)
						break;
					this.expand(child, reach, out, poolFunctions, tableFunctions, depth);
					switch(composite.kind())
					{
						case SEQUENCE -> reach *= probability(child.chance());
						case ALTERNATIVES -> reach *= 1d - probability(child.chance());
						default -> {}
					}
				}
				return;
			}
			if(entry instanceof ItemEntry item)
				this.add(out, item.weight(), p, this.stack(item.item(), 1d, 0d, item.functions(), poolFunctions, tableFunctions), 0d);
			else if(entry instanceof StackEntry stack)
				this.add(out, stack.weight(), p, this.stack(stack.item(), stack.count(), stack.enchantLevels(), stack.functions(), poolFunctions, tableFunctions), 0d);
			else if(entry instanceof TagEntry tag)
			{
				List<String> items = this.pricing.tagItems(tag.tag());
				if(tag.expand())
				{
					// One candidate per tag member, each with the entry's full weight; an empty tag adds none.
					for(String item : items)
					{
						if(out.size() >= MAX_CANDIDATES_PER_POOL)
						{
							this.uncertainScale = true;
							break;
						}
						this.add(out, tag.weight(), p, this.stack(item, 1d, 0d, tag.functions(), poolFunctions, tableFunctions), 0d);
					}
				}
				else
				{
					double sum = 0d;
					for(String item : items)
						sum += this.stack(item, 1d, 0d, tag.functions(), poolFunctions, tableFunctions);
					this.add(out, tag.weight(), p, bound(sum), 0d);
				}
			}
			else if(entry instanceof TableEntry table)
			{
				Value referenced = this.reference(table.table(), depth);
				this.add(out, table.weight(), p, referenced.known(), referenced.unknownShare());
			}
			else if(entry instanceof EmptyEntry empty)
				this.add(out, empty.weight(), p, 0d, 0d);
			else if(entry instanceof OpaqueEntry opaque)
			{
				Double configured = this.overrides.entryTypes().get(opaque.type());
				if(configured != null)
					this.add(out, opaque.weight(), p, bound(configured), 0d);
				else
				{
					this.unsupported.add(opaque.type());
					this.add(out, opaque.weight(), p, 0d, 1d);
				}
			}
		}

		// Vanilla's weight at luck 0 is max(weight, 0); a non-positive weight never joins the draw.
		private void add(List<Candidate> out, int weight, double inclusion, double value, double unknownShare)
		{
			if(weight > 0)
				out.add(new Candidate(weight * inclusion, value, unknownShare));
		}

		Value reference(String id, int depth)
		{
			Double override = this.overrides.tables().get(id);
			if(override != null)
				return new Value(bound(override), 0d);
			if(this.visiting.contains(id))
			{
				this.cyclic = true;
				return UNPRICED;
			}
			Value memoised = this.memo.get(id);
			if(memoised != null)
				return memoised;
			if(depth + 1 > MAX_TABLE_DEPTH)
			{
				this.assumed.add("reference depth over " + MAX_TABLE_DEPTH);
				return UNPRICED;
			}
			LootTableModel model = this.tables.get(id);
			if(model == null || model.invalid)
			{
				this.missing.add(id);
				return UNPRICED;
			}
			this.visiting.add(id);
			try
			{
				Value value = this.table(model, depth + 1);
				this.memo.put(id, value);
				return value;
			}
			finally
			{
				this.visiting.remove(id);
			}
		}

		// Applies entry, pool and table functions in that order, then prices the resulting stack.
		double stack(String item, double count, double enchantLevels, List<ItemFunction> entry, List<ItemFunction> pool, List<ItemFunction> table)
		{
			double[] state = { count, enchantLevels };
			apply(entry, state);
			apply(pool, state);
			apply(table, state);
			double finalCount = Math.min(1.0E6d, state[0]);
			if(!(finalCount > 0d))
				return 0d;
			return positive(this.pricing.stackValue(item, finalCount, Math.max(0d, Math.min(1000d, state[1]))));
		}

		private static void apply(List<ItemFunction> functions, double[] state)
		{
			for(ItemFunction function : functions)
			{
				if(function instanceof SetCount set)
				{
					double value = averageInt(set.count(), state[0]);
					state[0] = set.add() ? state[0] + value : value;
				}
				else if(function instanceof LimitCount limit)
					state[0] = Math.max(limit.min(), Math.min(limit.max(), state[0]));
				else if(function instanceof AddEnchantLevels levels)
					state[1] += Math.max(0d, levels.levels());
				if(!Double.isFinite(state[0]))
					state[0] = 0d;
			}
		}
	}
}
