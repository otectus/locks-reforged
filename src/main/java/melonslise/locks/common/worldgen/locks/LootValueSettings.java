package melonslise.locks.common.worldgen.locks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The compiled loot-valuation settings from '[Loot-Scaled Locks]': the item value formula and the three override lists.
 * Immutable and published with the rest of the generation policy, so a valuation on a world-generation thread always
 * sees one consistent set.
 *
 * @param itemValues      'Item Value Overrides': base value per item id
 * @param tableValues     'Loot Table Value Overrides': the whole estimate for an exact loot table id
 * @param entryTypeValues 'Loot Entry Type Values': the value of one draw of an entry serializer without a built-in
 *                        handler, e.g. {@code apotheosis:random_gem}
 */
public record LootValueSettings(double defaultItemValue, double enchantBonus, double commonMultiplier, double uncommonMultiplier,
	double rareMultiplier, double epicMultiplier, Map<String, Double> itemValues, Map<String, Double> tableValues, Map<String, Double> entryTypeValues)
{
	/** Largest value one override entry may set. */
	public static final double MAX_OVERRIDE = 1.0E6d;

	public static final LootValueSettings DEFAULTS = new LootValueSettings(1.0d, 0.25d, 1.0d, 1.5d, 2.5d, 5.0d, Map.of(), Map.of(), Map.of());

	public LootValueSettings
	{
		itemValues = Map.copyOf(itemValues);
		tableValues = Map.copyOf(tableValues);
		entryTypeValues = Map.copyOf(entryTypeValues);
	}

	public LootValueEstimator.Overrides overrides()
	{
		return new LootValueEstimator.Overrides(this.tableValues, this.entryTypeValues);
	}

	/**
	 * Parses {@code namespace:id=value} entries. A missing namespace means {@code minecraft}, like everywhere else in
	 * loot data. Every rejected entry adds one diagnostic naming the key and the entry: a malformed id, or a value
	 * that is not a finite number from 0 to {@link #MAX_OVERRIDE}. A repeated id keeps the later value, with a note.
	 */
	public static Map<String, Double> parseValues(String key, List<? extends String> entries, List<String> diagnostics)
	{
		Map<String, Double> values = new HashMap<>();
		for(String raw : entries)
		{
			String entry = raw == null ? "" : raw.trim();
			int eq = entry.lastIndexOf('=');
			if(eq <= 0 || eq == entry.length() - 1)
			{
				diagnostics.add("'" + key + "' entry '" + entry + "' is not 'namespace:id=value'; ignored");
				continue;
			}
			String id = LootIds.qualify(entry.substring(0, eq));
			if(id == null)
			{
				diagnostics.add("'" + key + "' entry '" + entry + "' does not start with a valid namespaced id; ignored");
				continue;
			}
			double value;
			try
			{
				value = Double.parseDouble(entry.substring(eq + 1).trim());
			}
			catch(NumberFormatException e)
			{
				value = Double.NaN;
			}
			if(!Double.isFinite(value) || value < 0d || value > MAX_OVERRIDE)
			{
				diagnostics.add("'" + key + "' entry '" + entry + "' needs a finite value from 0 to " + MAX_OVERRIDE + "; ignored");
				continue;
			}
			if(values.put(id, value) != null)
				diagnostics.add("'" + key + "' repeats '" + id + "'; the later value " + value + " is used");
		}
		return values;
	}
}
