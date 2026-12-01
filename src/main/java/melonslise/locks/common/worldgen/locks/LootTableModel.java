package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;

/**
 * A compact, immutable reading of one loot table's JSON, keeping only what loot valuation needs. It is built once per
 * data load by the reload listener, off the world-generation path, so valuation never reads the resource manager and
 * never races a reload: worker threads only ever see a finished snapshot.
 *
 * <p>Entry serializers are dispatched on their full namespaced id. A missing namespace means {@code minecraft}, as in
 * vanilla; any other namespace is kept, so {@code othermod:item} is not read as a vanilla item entry. Serializers the
 * estimator has no handler for become {@link OpaqueEntry} markers that keep their id and weight, instead of being
 * dropped or counted as worth nothing.
 *
 * <p>Pools and entries follow vanilla's draw rules: composite entries expand into the weighted draw rather than being
 * prices of their own, conditions other than random chance are assumed to pass, and {@code quality} and
 * {@code bonus_rolls} are ignored because both scale with luck, and an unopened chest is valued at a luck of 0. The
 * table's top-level {@code conditions} key is a datapack load condition, not a loot condition, and is ignored here.
 *
 * <p>Formats are 1.21's: a nested table is named in {@code value}, item stacks are {@code {id, count, components}} with
 * enchantments in the {@code minecraft:enchantments} and {@code minecraft:stored_enchantments} components, and a random
 * chance is a number provider. The pre-1.21 spellings ({@code name}, {@code item}, {@code nbt}) are still read, so a
 * datapack that was not fully migrated is valued the same way. A nested table written inline rather than referenced by
 * id has no id to look up and is reported as the unpriced entry type {@value #INLINE_TABLE_TYPE}.
 */
public final class LootTableModel
{
	public static final String MALFORMED_TYPE = "<malformed>";
	public static final String TOO_DEEP_TYPE = "<nested_too_deep>";
	public static final String PLACEBO_STACK_ENTRY = "placebo:stack_entry";
	/** A {@code minecraft:loot_table} entry whose table is written inline instead of referenced by id. */
	public static final String INLINE_TABLE_TYPE = "minecraft:loot_table/inline";
	static final int MAX_ENTRY_DEPTH = 32;

	/** A table whose JSON could not be read at all. */
	public static final LootTableModel INVALID = new LootTableModel(List.of(), List.of(), Set.of(), true);

	public final List<Pool> pools;
	public final List<ItemFunction> functions;
	/** Conditions, functions and number providers that were read as neutral, for diagnostics. */
	public final Set<String> assumedTypes;
	public final boolean invalid;

	private LootTableModel(List<Pool> pools, List<ItemFunction> functions, Set<String> assumedTypes, boolean invalid)
	{
		this.pools = pools;
		this.functions = functions;
		this.assumedTypes = assumedTypes;
		this.invalid = invalid;
	}

	// ---- Model --------------------------------------------------------------------------------------------------

	/** A pool: {@code rolls} draws from its entries, if its own conditions pass ({@code chance}). */
	public record Pool(NumberModel rolls, double chance, List<Entry> entries, List<ItemFunction> functions) {}

	public sealed interface Entry permits ItemEntry, StackEntry, TagEntry, TableEntry, EmptyEntry, CompositeEntry, OpaqueEntry
	{
		/** Probability that the entry's own conditions pass, from its random-chance conditions; 1 otherwise. */
		double chance();
	}

	/** {@code minecraft:item}. */
	public record ItemEntry(String item, int weight, double chance, List<ItemFunction> functions) implements Entry {}

	/**
	 * {@code placebo:stack_entry}: one item stack whose own inclusive {@code min}/{@code max} replace the stack's count.
	 *
	 * @param count         the expected count, {@code (min + max) / 2}, or {@code min} when {@code max <= min}
	 * @param enchantLevels the enchantment levels written into the stack's NBT
	 */
	public record StackEntry(String item, double count, double enchantLevels, int weight, double chance, List<ItemFunction> functions) implements Entry {}

	/** {@code minecraft:tag}: every item of the tag at once, or with {@code expand} one weighted draw per item. */
	public record TagEntry(String tag, boolean expand, int weight, double chance, List<ItemFunction> functions) implements Entry {}

	/** {@code minecraft:loot_table}: one full fill from another table. */
	public record TableEntry(String table, int weight, double chance) implements Entry {}

	/** {@code minecraft:empty}: takes its share of the weight and gives nothing. */
	public record EmptyEntry(int weight, double chance) implements Entry {}

	/** {@code minecraft:group}, {@code minecraft:sequence} and {@code minecraft:alternatives}. */
	public record CompositeEntry(Composite kind, List<Entry> children, double chance) implements Entry {}

	/** Any serializer without a handler, kept by id so it is reported as unpriced. */
	public record OpaqueEntry(String type, int weight, double chance) implements Entry {}

	public enum Composite
	{
		/** Every child joins the draw. */
		GROUP,
		/** Children join in order until one's conditions fail. */
		SEQUENCE,
		/** The first child whose conditions pass joins the draw. */
		ALTERNATIVES
	}

	/** The item functions that change a stack's value. Every other function is value-neutral and not kept. */
	public sealed interface ItemFunction permits SetCount, LimitCount, AddEnchantLevels {}

	public record SetCount(NumberModel count, boolean add) implements ItemFunction {}

	public record LimitCount(double min, double max) implements ItemFunction {}

	public record AddEnchantLevels(double levels) implements ItemFunction {}

	public sealed interface NumberModel permits Constant, Uniform, Binomial, UnknownNumber {}

	public record Constant(double value) implements NumberModel {}

	public record Uniform(NumberModel min, NumberModel max) implements NumberModel {}

	public record Binomial(NumberModel n, NumberModel p) implements NumberModel {}

	/** A number provider without a handler, such as {@code minecraft:score}. */
	public record UnknownNumber(String type) implements NumberModel {}

	// ---- Parsing ------------------------------------------------------------------------------------------------

	/** Reads one table. Never throws: JSON it cannot read at all yields {@link #INVALID}. */
	public static LootTableModel parse(JsonElement root)
	{
		try
		{
			if(root == null || !root.isJsonObject())
				return INVALID;
			JsonObject json = root.getAsJsonObject();
			Set<String> assumed = new TreeSet<>();
			List<Pool> pools = new ArrayList<>();
			JsonElement poolsJson = json.get("pools");
			if(poolsJson != null && !poolsJson.isJsonNull())
			{
				if(!poolsJson.isJsonArray())
					return INVALID;
				for(JsonElement pool : poolsJson.getAsJsonArray())
					if(pool.isJsonObject())
						pools.add(parsePool(pool.getAsJsonObject(), assumed));
			}
			List<ItemFunction> functions = parseFunctions(json.get("functions"), assumed);
			return new LootTableModel(List.copyOf(pools), functions, Set.copyOf(assumed), false);
		}
		catch(RuntimeException e)
		{
			return INVALID;
		}
	}

	private static Pool parsePool(JsonObject json, Set<String> assumed)
	{
		NumberModel rolls = json.has("rolls") ? parseNumber(json.get("rolls"), assumed) : new Constant(1d);
		double chance = parseConditions(json.get("conditions"), assumed);
		List<Entry> entries = new ArrayList<>();
		JsonElement entriesJson = json.get("entries");
		if(entriesJson != null && entriesJson.isJsonArray())
			for(JsonElement entry : entriesJson.getAsJsonArray())
				entries.add(parseEntry(entry, assumed, 0));
		return new Pool(rolls, chance, List.copyOf(entries), parseFunctions(json.get("functions"), assumed));
	}

	static Entry parseEntry(JsonElement element, Set<String> assumed, int depth)
	{
		if(element == null || !element.isJsonObject())
			return new OpaqueEntry(MALFORMED_TYPE, 1, 1d);
		JsonObject json = element.getAsJsonObject();
		int weight = intOf(json.get("weight"), 1);
		double chance = parseConditions(json.get("conditions"), assumed);
		if(depth >= MAX_ENTRY_DEPTH)
			return new OpaqueEntry(TOO_DEEP_TYPE, weight, chance);
		// Vanilla has no default entry type: an entry without one does not load.
		String type = LootIds.qualify(stringOf(json.get("type")));
		if(type == null)
			return new OpaqueEntry(MALFORMED_TYPE, weight, chance);
		switch(type)
		{
			case "minecraft:item":
			{
				String item = LootIds.qualify(stringOf(json.get("name")));
				return item == null ? new OpaqueEntry(MALFORMED_TYPE, weight, chance) : new ItemEntry(item, weight, chance, parseFunctions(json.get("functions"), assumed));
			}
			case "minecraft:tag":
			{
				String tag = LootIds.qualify(stringOf(json.get("name")));
				return tag == null ? new OpaqueEntry(MALFORMED_TYPE, weight, chance)
					: new TagEntry(tag, booleanOf(json.get("expand"), false), weight, chance, parseFunctions(json.get("functions"), assumed));
			}
			case "minecraft:loot_table":
			{
				// 1.21: "value" is a table id or a whole table written inline. "name" is the pre-1.21 key.
				JsonElement value = json.has("value") ? json.get("value") : json.get("name");
				if(value != null && value.isJsonObject())
					return new OpaqueEntry(INLINE_TABLE_TYPE, weight, chance);
				String table = LootIds.qualify(stringOf(value));
				return table == null ? new OpaqueEntry(MALFORMED_TYPE, weight, chance) : new TableEntry(table, weight, chance);
			}
			case "minecraft:empty":
				return new EmptyEntry(weight, chance);
			case "minecraft:group":
				return composite(Composite.GROUP, json, chance, assumed, depth);
			case "minecraft:sequence":
				return composite(Composite.SEQUENCE, json, chance, assumed, depth);
			case "minecraft:alternatives":
				return composite(Composite.ALTERNATIVES, json, chance, assumed, depth);
			case PLACEBO_STACK_ENTRY:
				return parseStackEntry(json, weight, chance, assumed);
			default:
				// minecraft:dynamic (block-entity contents) and every serializer from another mod.
				return new OpaqueEntry(type, weight, chance);
		}
	}

	private static Entry composite(Composite kind, JsonObject json, double chance, Set<String> assumed, int depth)
	{
		List<Entry> children = new ArrayList<>();
		JsonElement childrenJson = json.get("children");
		if(childrenJson != null && childrenJson.isJsonArray())
			for(JsonElement child : childrenJson.getAsJsonArray())
				children.add(parseEntry(child, assumed, depth + 1));
		return new CompositeEntry(kind, List.copyOf(children), chance);
	}

	// Placebo StackLootEntry: "stack" is an item stack, {id, count, components} on 1.21 ({item, count, nbt} before); the
	// entry's own "min" and "max" (default 1) are inclusive count bounds that replace the stack's count (Mth.nextInt
	// returns min when max <= min). So the stack's own "count" is ignored here on purpose.
	private static Entry parseStackEntry(JsonObject json, int weight, double chance, Set<String> assumed)
	{
		JsonElement stackJson = json.get("stack");
		if(stackJson == null || !stackJson.isJsonObject())
			return new OpaqueEntry(MALFORMED_TYPE, weight, chance);
		JsonObject stack = stackJson.getAsJsonObject();
		String item = LootIds.qualify(stringOf(stack.has("id") ? stack.get("id") : stack.get("item")));
		if(item == null)
			return new OpaqueEntry(MALFORMED_TYPE, weight, chance);
		int min = intOf(json.get("min"), 1), max = intOf(json.get("max"), 1);
		double count = max > min ? (min + (double) max) / 2d : min;
		double levels = stack.has("components") ? componentLevels(stack.get("components")) : enchantLevels(stack.get("nbt"));
		return new StackEntry(item, Math.max(0d, count), levels, weight, chance, parseFunctions(json.get("functions"), assumed));
	}

	/** Enchantment levels in a 1.21 component map given as JSON: the enchantments and stored_enchantments components. */
	static double componentLevels(@Nullable JsonElement components)
	{
		if(components == null || !components.isJsonObject())
			return 0d;
		JsonObject json = components.getAsJsonObject();
		return jsonEnchantmentComponent(json.get("minecraft:enchantments")) + jsonEnchantmentComponent(json.get("minecraft:stored_enchantments"));
	}

	// An enchantments component is {levels: {id: level}, show_in_tooltip} or, in its short form, the level map itself.
	private static double jsonEnchantmentComponent(@Nullable JsonElement component)
	{
		if(component == null || !component.isJsonObject())
			return 0d;
		JsonObject json = component.getAsJsonObject();
		JsonElement levels = json.has("levels") && json.get("levels").isJsonObject() ? json.get("levels") : json;
		double total = 0d;
		for(var entry : levels.getAsJsonObject().entrySet())
			if(!"show_in_tooltip".equals(entry.getKey()))
				total += Math.max(0, intOf(entry.getValue(), 0));
		return total;
	}

	/**
	 * Enchantment levels of one saved item stack: the 1.21 {@code components} map, or the pre-1.21 {@code tag} for stack
	 * data that was never upgraded.
	 */
	public static int stackLevels(CompoundTag stack)
	{
		if(stack.contains("components", Tag.TAG_COMPOUND))
		{
			CompoundTag components = stack.getCompound("components");
			return enchantmentComponentLevels(components.getCompound("minecraft:enchantments"))
				+ enchantmentComponentLevels(components.getCompound("minecraft:stored_enchantments"));
		}
		return tagLevels(stack.getCompound("tag"));
	}

	private static int enchantmentComponentLevels(CompoundTag component)
	{
		CompoundTag levels = component.contains("levels", Tag.TAG_COMPOUND) ? component.getCompound("levels") : component;
		int total = 0;
		for(String key : levels.getAllKeys())
			if(levels.contains(key, Tag.TAG_ANY_NUMERIC))
				total += Math.max(0, levels.getInt(key));
		return total;
	}

	/** Enchantment levels written into a stack's NBT, given as a JSON object or an SNBT string. */
	static double enchantLevels(@Nullable JsonElement nbt)
	{
		if(nbt == null || nbt.isJsonNull())
			return 0d;
		if(nbt.isJsonObject())
			return jsonLevels(nbt.getAsJsonObject(), "Enchantments") + jsonLevels(nbt.getAsJsonObject(), "StoredEnchantments");
		if(nbt.isJsonPrimitive() && nbt.getAsJsonPrimitive().isString())
		{
			CompoundTag tag = parseSnbt(nbt.getAsString());
			return tag == null ? 0d : tagLevels(tag);
		}
		return 0d;
	}

	@Nullable
	static CompoundTag parseSnbt(String snbt)
	{
		try
		{
			return TagParser.parseTag(snbt);
		}
		catch(Exception e)
		{
			return null;
		}
	}

	/** Enchantment levels stored in an item's NBT tag ("Enchantments" and "StoredEnchantments"). */
	public static int tagLevels(CompoundTag tag)
	{
		int total = 0;
		for(String key : new String[] { "Enchantments", "StoredEnchantments" })
		{
			ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
			for(int i = 0; i < list.size(); ++i)
				total += Math.max(0, list.getCompound(i).getInt("lvl"));
		}
		return total;
	}

	private static double jsonLevels(JsonObject nbt, String key)
	{
		JsonElement list = nbt.get(key);
		if(list == null || !list.isJsonArray())
			return 0d;
		double total = 0d;
		for(JsonElement e : list.getAsJsonArray())
			if(e.isJsonObject())
				total += Math.max(0, intOf(e.getAsJsonObject().get("lvl"), 0));
		return total;
	}

	// The functions that change value. Anything else is value-neutral; ones from other mods are noted for diagnostics.
	static List<ItemFunction> parseFunctions(@Nullable JsonElement element, Set<String> assumed)
	{
		if(element == null || !element.isJsonArray())
			return List.of();
		List<ItemFunction> functions = new ArrayList<>();
		for(JsonElement f : element.getAsJsonArray())
		{
			if(!f.isJsonObject())
				continue;
			JsonObject json = f.getAsJsonObject();
			String type = LootIds.qualify(stringOf(json.get("function")));
			if(type == null)
				continue;
			switch(type)
			{
				case "minecraft:set_count" -> functions.add(new SetCount(json.has("count") ? parseNumber(json.get("count"), assumed) : new Constant(1d), booleanOf(json.get("add"), false)));
				case "minecraft:limit_count" -> functions.add(parseLimit(json.get("limit"), assumed));
				case "minecraft:set_enchantments" -> functions.add(new AddEnchantLevels(setEnchantmentLevels(json.get("enchantments"), assumed)));
				case "minecraft:enchant_with_levels" -> functions.add(new AddEnchantLevels(LootValueEstimator.averageInt(
					json.has("levels") ? parseNumber(json.get("levels"), assumed) : new Constant(30d), 30d) / 6d));
				case "minecraft:enchant_randomly" -> functions.add(new AddEnchantLevels(4d));
				default ->
				{
					if(!LootIds.MINECRAFT.equals(LootIds.namespace(type)))
						assumed.add("function " + type);
				}
			}
		}
		return List.copyOf(functions);
	}

	private static ItemFunction parseLimit(@Nullable JsonElement limit, Set<String> assumed)
	{
		if(limit == null || limit.isJsonNull())
			return new LimitCount(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
		if(limit.isJsonPrimitive() && limit.getAsJsonPrimitive().isNumber())
		{
			double exact = limit.getAsDouble();
			return new LimitCount(exact, exact);
		}
		if(!limit.isJsonObject())
			return new LimitCount(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
		JsonObject json = limit.getAsJsonObject();
		double min = json.has("min") ? LootValueEstimator.averageInt(parseNumber(json.get("min"), assumed), Double.NEGATIVE_INFINITY) : Double.NEGATIVE_INFINITY;
		double max = json.has("max") ? LootValueEstimator.averageInt(parseNumber(json.get("max"), assumed), Double.POSITIVE_INFINITY) : Double.POSITIVE_INFINITY;
		return new LimitCount(min, max);
	}

	private static double setEnchantmentLevels(@Nullable JsonElement enchantments, Set<String> assumed)
	{
		if(enchantments == null || enchantments.isJsonNull())
			return 0d;
		double total = 0d;
		if(enchantments.isJsonObject())
		{
			for(var entry : enchantments.getAsJsonObject().entrySet())
				total += Math.max(0d, LootValueEstimator.averageInt(parseNumber(entry.getValue(), assumed), 1d));
		}
		else if(enchantments.isJsonArray())
		{
			for(JsonElement e : enchantments.getAsJsonArray())
				if(e.isJsonObject() && e.getAsJsonObject().has("level"))
					total += Math.max(0d, LootValueEstimator.averageInt(parseNumber(e.getAsJsonObject().get("level"), assumed), 1d));
		}
		return total;
	}

	// Vanilla number providers: a bare number is a constant, and an object without "type" is uniform.
	static NumberModel parseNumber(@Nullable JsonElement element, Set<String> assumed)
	{
		if(element == null || element.isJsonNull())
			return new UnknownNumber(MALFORMED_TYPE);
		if(element.isJsonPrimitive())
			return element.getAsJsonPrimitive().isNumber() ? new Constant(finiteOr(element.getAsDouble(), 0d)) : new UnknownNumber(MALFORMED_TYPE);
		if(!element.isJsonObject())
			return new UnknownNumber(MALFORMED_TYPE);
		JsonObject json = element.getAsJsonObject();
		String raw = stringOf(json.get("type"));
		String type = raw == null || raw.isEmpty() ? "minecraft:uniform" : LootIds.qualify(raw);
		if(type == null)
			return new UnknownNumber(MALFORMED_TYPE);
		switch(type)
		{
			case "minecraft:constant":
				return json.has("value") ? parseNumber(json.get("value"), assumed) : new UnknownNumber(MALFORMED_TYPE);
			case "minecraft:uniform":
				return new Uniform(parseNumber(json.get("min"), assumed), parseNumber(json.get("max"), assumed));
			case "minecraft:binomial":
				return new Binomial(parseNumber(json.get("n"), assumed), parseNumber(json.get("p"), assumed));
			default:
				assumed.add("number provider " + type);
				return new UnknownNumber(type);
		}
	}

	// Random-chance conditions become a probability. Every other condition is assumed to pass (an over- rather than an
	// under-estimate) and noted. In 1.21 random_chance takes a number provider, and the looting variant became
	// random_chance_with_enchanted_bonus, which an unopened chest (no attacker, no enchantment) rolls at its
	// unenchanted_chance. The pre-1.21 random_chance_with_looting is still read the same way.
	static double parseConditions(@Nullable JsonElement element, Set<String> assumed)
	{
		if(element == null || !element.isJsonArray())
			return 1d;
		double chance = 1d;
		for(JsonElement c : element.getAsJsonArray())
		{
			if(!c.isJsonObject())
				continue;
			JsonObject json = c.getAsJsonObject();
			String type = LootIds.qualify(stringOf(json.get("condition")));
			if(type == null)
				continue;
			if("minecraft:random_chance".equals(type) || "minecraft:random_chance_with_looting".equals(type))
				chance *= probability(json.has("chance") ? meanOf(parseNumber(json.get("chance"), assumed), assumed) : 1d);
			else if("minecraft:random_chance_with_enchanted_bonus".equals(type))
				chance *= probability(doubleOf(json.get("unenchanted_chance"), 0d));
			else
				assumed.add("condition " + type);
		}
		return chance;
	}

	// The mean of a float number provider; one without a handler counts as certain (1) and is noted by parseNumber.
	private static double meanOf(NumberModel model, Set<String> assumed)
	{
		if(model instanceof Constant c)
			return c.value();
		if(model instanceof Uniform u)
			return (meanOf(u.min(), assumed) + meanOf(u.max(), assumed)) / 2d;
		if(model instanceof Binomial b)
			return LootValueEstimator.averageInt(b, 1d);
		return 1d;
	}

	private static double probability(double p)
	{
		return Math.max(0d, Math.min(1d, finiteOr(p, 1d)));
	}

	// ---- JSON helpers that never throw --------------------------------------------------------------------------

	@Nullable
	private static String stringOf(@Nullable JsonElement e)
	{
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
	}

	private static int intOf(@Nullable JsonElement e, int fallback)
	{
		if(e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber())
			return fallback;
		double d = e.getAsDouble();
		if(!Double.isFinite(d))
			return fallback;
		return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, d));
	}

	private static double doubleOf(@Nullable JsonElement e, double fallback)
	{
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : fallback;
	}

	private static boolean booleanOf(@Nullable JsonElement e, boolean fallback)
	{
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : fallback;
	}

	private static double finiteOr(double d, double fallback)
	{
		return Double.isFinite(d) ? d : fallback;
	}
}
