package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.google.gson.JsonParser;

import melonslise.locks.common.worldgen.locks.LootEstimate.Basis;

/**
 * Loot valuation over real loot-table shapes, with no Bootstrap. The Apotheosis fixtures are trimmed copies of its 1.20
 * tables, pinned to one upstream commit (see each file's "_source"); every entry that is not a Placebo stack entry is
 * kept as it is upstream.
 *
 * <p>The defect these guard against: every entry of those tables used to be priced at zero, because entry types were
 * matched without their namespace and anything unrecognised counted as nothing. A complete-looking zero meant "no lock".
 */
public class LootValueEstimatorTest
{
	/** base value x (1 + 0.25 x enchantment levels) x sqrt(count): the documented formula with every rarity at 1. */
	private static final class FixturePricing implements LootValueEstimator.Pricing
	{
		final Map<String, Double> base = new HashMap<>();
		final Map<String, List<String>> tags = new HashMap<>();

		@Override
		public double stackValue(String item, double count, double enchantLevels)
		{
			if(item.startsWith("missing:"))
				return Double.NaN;
			return this.base.getOrDefault(item, 1d) * (1d + 0.25d * enchantLevels) * Math.sqrt(count);
		}

		@Override
		public List<String> tagItems(String tag)
		{
			return this.tags.getOrDefault(tag, List.of());
		}
	}

	private final FixturePricing pricing = new FixturePricing();
	private final Map<String, LootTableModel> tables = new HashMap<>();
	private LootValueEstimator.Overrides overrides = LootValueEstimator.Overrides.NONE;

	private void table(String id, String json)
	{
		this.tables.put(id, LootTableModel.parse(JsonParser.parseString(json)));
	}

	private LootEstimate estimate(String id)
	{
		return LootValueEstimator.estimate(id, this.tables::get, this.pricing, this.overrides);
	}

	private LootEstimate single(String json)
	{
		this.table("test:t", json);
		return this.estimate("test:t");
	}

	private static String pool(String rolls, String... entries)
	{
		return "{\"pools\":[{\"rolls\":" + rolls + ",\"entries\":[" + String.join(",", entries) + "]}]}";
	}

	private static LootTableModel fixture(String name) throws Exception
	{
		try(InputStream in = LootValueEstimatorTest.class.getResourceAsStream("/fixtures/loot/apotheosis/" + name + ".json");
			Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
		{
			return LootTableModel.parse(JsonParser.parseReader(reader));
		}
	}

	// ---- The five Apotheosis tables --------------------------------------------------------------------------

	@ParameterizedTest
	@ValueSource(strings = { "chest_valuable", "spawner_brutal", "spawner_brutal_rotate", "spawner_swarm", "tome_tower" })
	void apotheosisTablesAreNeverWorthless(String name) throws Exception
	{
		this.tables.put("apotheosis:chests/" + name, fixture(name));
		LootEstimate e = this.estimate("apotheosis:chests/" + name);
		assertNotEquals(Completeness.UNKNOWN, e.completeness(), "Placebo stack entries are priced");
		assertTrue(e.expectedValue() > 0d, "a non-zero supported component, not a false zero");
		assertFalse(e.isKnownZero());
		assertEquals(Basis.ESTIMATED, e.basis());
	}

	@Test
	void chestValuableIsPartialWithExactLowerBound() throws Exception
	{
		this.tables.put("apotheosis:chests/chest_valuable", fixture("chest_valuable"));
		LootEstimate e = this.estimate("apotheosis:chests/chest_valuable");
		assertEquals(Completeness.PARTIAL, e.completeness());
		assertEquals(Set.of("apotheosis:random_gem", "apotheosis:random_affix_item"), e.unsupportedEntryTypes());
		// Weights: three potions x 20, diamond 30 (count 1..3 -> 2), sword 30 (enchant_randomly: +4 levels), gem 20, affix 20.
		assertEquals(40d / 160d, e.unknownShare(), 1e-9);
		// rolls uniform 6..12 -> 9; bonus_rolls and quality scale with luck and do not apply at luck 0.
		double perDraw = (3 * 20 * 1d + 30 * Math.sqrt(2d) + 30 * 2d) / 160d;
		assertEquals(9d * perDraw, e.expectedValue(), 1e-9);
	}

	@Test
	void spawnerTablesAreCompleteOnceStackEntriesArePriced() throws Exception
	{
		for(String name : List.of("spawner_brutal", "spawner_brutal_rotate", "spawner_swarm"))
		{
			this.tables.put("apotheosis:chests/" + name, fixture(name));
			LootEstimate e = this.estimate("apotheosis:chests/" + name);
			assertEquals(Completeness.COMPLETE, e.completeness(), name);
			assertTrue(e.unsupportedEntryTypes().isEmpty(), name);
		}
		// spawner_brutal: three skulls (weight 1), diamond (weight 3, count 2), enchanted book (weight 3); rolls 5..8.
		LootEstimate brutal = this.estimate("apotheosis:chests/spawner_brutal");
		assertEquals(6.5d * (3d + 3d * Math.sqrt(2d) + 3d * 2d) / 9d, brutal.expectedValue(), 1e-9);
	}

	@Test
	void tomeTowerIsPartial() throws Exception
	{
		this.tables.put("apotheosis:chests/tome_tower", fixture("tome_tower"));
		LootEstimate e = this.estimate("apotheosis:chests/tome_tower");
		assertEquals(Completeness.PARTIAL, e.completeness());
		assertEquals(160d / 770d, e.unknownShare(), 1e-9, "gem 80 + affix 80 of 770 total weight");
		assertEquals(Set.of("apotheosis:random_gem", "apotheosis:random_affix_item"), e.unsupportedEntryTypes());
	}

	// ---- placebo:stack_entry -----------------------------------------------------------------------------------

	@Test
	void stackEntryCountComesFromItsOwnBounds()
	{
		String entry = "{\"type\":\"placebo:stack_entry\",\"weight\":4,\"quality\":50,\"min\":1,\"max\":5,\"stack\":{\"item\":\"minecraft:diamond\",\"count\":7}}";
		assertEquals(Math.sqrt(3d), this.single(pool("1", entry)).expectedValue(), 1e-9, "(1 + 5) / 2 = 3; the stack's own count 7 is replaced, not multiplied");
		String fixed = "{\"type\":\"placebo:stack_entry\",\"min\":4,\"max\":4,\"stack\":{\"item\":\"minecraft:diamond\"}}";
		assertEquals(2d, this.single(pool("1", fixed)).expectedValue(), 1e-9);
		String inverted = "{\"type\":\"placebo:stack_entry\",\"min\":4,\"max\":2,\"stack\":{\"item\":\"minecraft:diamond\"}}";
		assertEquals(2d, this.single(pool("1", inverted)).expectedValue(), 1e-9, "max below min yields min, as Mth.nextInt does");
		String defaults = "{\"type\":\"placebo:stack_entry\",\"stack\":{\"item\":\"minecraft:diamond\"}}";
		assertEquals(1d, this.single(pool("1", defaults)).expectedValue(), 1e-9, "min and max default to 1");
	}

	@Test
	void stackEntryWeightCountsQualityDoesNotAtLuckZero()
	{
		this.pricing.base.put("minecraft:diamond", 9d);
		String diamond = "{\"type\":\"placebo:stack_entry\",\"weight\":1,\"quality\":1000,\"stack\":{\"item\":\"minecraft:diamond\"}}";
		String stick = "{\"type\":\"placebo:stack_entry\",\"weight\":2,\"stack\":{\"item\":\"minecraft:stick\"}}";
		assertEquals((9d + 2d * 1d) / 3d, this.single(pool("1", diamond, stick)).expectedValue(), 1e-9);
	}

	@Test
	void stackEntryNbtEnchantmentsAndFunctionsCount()
	{
		String snbt = "{\"type\":\"placebo:stack_entry\",\"stack\":{\"item\":\"minecraft:diamond_sword\",\"nbt\":\"{Enchantments:[{id:\\\"minecraft:sharpness\\\",lvl:5s}]}\"}}";
		assertEquals(1d + 0.25d * 5d, this.single(pool("1", snbt)).expectedValue(), 1e-9);
		String json = "{\"type\":\"placebo:stack_entry\",\"stack\":{\"item\":\"minecraft:enchanted_book\",\"nbt\":{\"StoredEnchantments\":[{\"id\":\"minecraft:mending\",\"lvl\":1}]}}}";
		assertEquals(1d + 0.25d, this.single(pool("1", json)).expectedValue(), 1e-9);
		String plainNbt = "{\"type\":\"placebo:stack_entry\",\"stack\":{\"item\":\"minecraft:diamond_sword\",\"nbt\":\"{Damage:0}\"},\"functions\":[{\"function\":\"minecraft:enchant_randomly\"}]}";
		assertEquals(1d + 0.25d * 4d, this.single(pool("1", plainNbt)).expectedValue(), 1e-9);
		String broken = "{\"type\":\"placebo:stack_entry\",\"stack\":{\"item\":\"minecraft:stick\",\"nbt\":\"{not snbt\"}}";
		assertEquals(1d, this.single(pool("1", broken)).expectedValue(), 1e-9, "unreadable NBT adds nothing and breaks nothing");
	}

	@Test
	void malformedStackEntryIsUnpricedNotZero()
	{
		LootEstimate e = this.single(pool("1", "{\"type\":\"placebo:stack_entry\",\"stack\":{\"count\":3}}"));
		assertEquals(Completeness.UNKNOWN, e.completeness());
		assertEquals(Set.of(LootTableModel.MALFORMED_TYPE), e.unsupportedEntryTypes());
	}

	// ---- Known zero versus unknown -----------------------------------------------------------------------------

	@Test
	void genuinelyEmptyTablesAreKnownZero()
	{
		assertTrue(this.single("{}").isKnownZero(), "no pools");
		assertTrue(this.single("{\"pools\":[]}").isKnownZero());
		assertTrue(this.single(pool("0", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}")).isKnownZero(), "zero rolls");
		assertTrue(this.single(pool("3", "{\"type\":\"minecraft:empty\",\"weight\":5}")).isKnownZero(), "only empty entries");
		assertTrue(this.single(pool("3")).isKnownZero(), "a pool with no entries draws nothing");
	}

	@Test
	void whollyUnsupportedEntriesAreUnknownNeverZero()
	{
		LootEstimate e = this.single(pool("4", "{\"type\":\"othermod:mystery\",\"weight\":3}", "{\"type\":\"othermod:other\"}"));
		assertEquals(Completeness.UNKNOWN, e.completeness());
		assertEquals(1d, e.unknownShare(), 1e-12);
		assertEquals(Set.of("othermod:mystery", "othermod:other"), e.unsupportedEntryTypes());
		assertFalse(e.isKnownZero());
	}

	@Test
	void namespacesAreNeverStripped()
	{
		LootEstimate impostor = this.single(pool("1", "{\"type\":\"othermod:item\",\"name\":\"minecraft:diamond\"}"));
		assertEquals(Completeness.UNKNOWN, impostor.completeness(), "othermod:item is not minecraft:item");
		assertEquals(Set.of("othermod:item"), impostor.unsupportedEntryTypes());
		LootEstimate unqualified = this.single(pool("1", "{\"type\":\"item\",\"name\":\"diamond\"}"));
		assertEquals(Completeness.COMPLETE, unqualified.completeness(), "a missing namespace means minecraft");
		assertEquals(1d, unqualified.expectedValue(), 1e-9);
	}

	@Test
	void mixedTableKeepsAKnownLowerBound()
	{
		this.pricing.base.put("minecraft:diamond", 5d);
		LootEstimate e = this.single(pool("2", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\",\"weight\":2}",
			"{\"type\":\"somemod:relic\",\"weight\":1}", "{\"type\":\"minecraft:empty\",\"weight\":1}"));
		assertEquals(Completeness.PARTIAL, e.completeness());
		assertEquals(0.25d, e.unknownShare(), 1e-9);
		assertEquals(2d * (2d * 5d) / 4d, e.expectedValue(), 1e-9, "the priced part only: a lower bound");
	}

	@Test
	void dynamicContentsAreUnpriced()
	{
		LootEstimate e = this.single(pool("1", "{\"type\":\"minecraft:dynamic\",\"name\":\"minecraft:contents\"}"));
		assertEquals(Completeness.UNKNOWN, e.completeness());
		assertEquals(Set.of("minecraft:dynamic"), e.unsupportedEntryTypes());
	}

	// ---- References ---------------------------------------------------------------------------------------------

	@Test
	void nestedReferencesArePriced()
	{
		this.table("test:inner", pool("2", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}"));
		this.table("test:outer", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:inner\"}"));
		LootEstimate e = this.estimate("test:outer");
		assertEquals(Completeness.COMPLETE, e.completeness());
		assertEquals(2d, e.expectedValue(), 1e-9);
	}

	@Test
	void cyclesAreUnpricedAndTerminate()
	{
		this.table("test:a", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:b\"}", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}"));
		this.table("test:b", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:a\"}"));
		LootEstimate e = this.estimate("test:a");
		assertTrue(e.cyclic());
		assertEquals(Completeness.PARTIAL, e.completeness());
		assertEquals(0.5d, e.expectedValue(), 1e-9);
		this.table("test:self", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:self\"}"));
		LootEstimate self = this.estimate("test:self");
		assertTrue(self.cyclic());
		assertEquals(Completeness.UNKNOWN, self.completeness());
	}

	@Test
	void missingTablesAreUnknownNotZero()
	{
		LootEstimate top = this.estimate("test:nowhere");
		assertEquals(Basis.MISSING_TABLE, top.basis());
		assertEquals(Completeness.UNKNOWN, top.completeness());
		this.table("test:ref", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:nowhere\"}", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}"));
		LootEstimate ref = this.estimate("test:ref");
		assertEquals(Completeness.PARTIAL, ref.completeness());
		assertEquals(Set.of("test:nowhere"), ref.missingReferences());
	}

	@Test
	void unreadableTablesAreInvalid()
	{
		this.tables.put("test:array", LootTableModel.parse(JsonParser.parseString("[1, 2]")));
		this.table("test:pools", "{\"pools\":{\"not\":\"an array\"}}");
		assertEquals(Basis.INVALID_TABLE, this.estimate("test:array").basis());
		assertEquals(Basis.INVALID_TABLE, this.estimate("test:pools").basis());
		assertEquals(Completeness.UNKNOWN, this.estimate("test:pools").completeness());
	}

	// ---- Draw semantics -----------------------------------------------------------------------------------------

	@Test
	void compositeEntriesExpandIntoTheDraw()
	{
		this.pricing.base.put("minecraft:diamond", 8d);
		String stick = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"weight\":3}";
		String diamond = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\",\"weight\":1}";
		assertEquals((3d + 8d) / 4d, this.single(pool("1", "{\"type\":\"minecraft:group\",\"children\":[" + stick + "," + diamond + "]}")).expectedValue(), 1e-9,
			"a group's children join the weighted draw; they are not all given at once");
		assertEquals((3d + 8d) / 4d, this.single(pool("1", "{\"type\":\"minecraft:sequence\",\"children\":[" + stick + "," + diamond + "]}")).expectedValue(), 1e-9);
		assertEquals(1d, this.single(pool("1", "{\"type\":\"minecraft:alternatives\",\"children\":[" + stick + "," + diamond + "]}")).expectedValue(), 1e-9,
			"alternatives: the first child whose conditions pass");
		String chancy = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\",\"conditions\":[{\"condition\":\"minecraft:random_chance\",\"chance\":0.5}]}";
		LootEstimate mixed = this.single(pool("1", "{\"type\":\"minecraft:alternatives\",\"children\":[" + chancy + "," + stick + "]}"));
		assertEquals((0.5d * 8d + 0.5d * 3d * 1d) / (0.5d + 1.5d), mixed.expectedValue(), 1e-9);
		LootEstimate nested = this.single(pool("1", "{\"type\":\"minecraft:group\",\"children\":[" + stick + ",{\"type\":\"othermod:x\",\"weight\":1}]}"));
		assertEquals(Completeness.PARTIAL, nested.completeness(), "an unsupported child inside a composite is still reported");
	}

	@Test
	void tagEntriesFollowExpand()
	{
		this.pricing.base.put("minecraft:emerald", 4d);
		this.pricing.tags.put("test:gems", List.of("minecraft:emerald", "minecraft:stick"));
		String all = "{\"type\":\"minecraft:tag\",\"name\":\"test:gems\",\"expand\":false,\"weight\":1}";
		String each = "{\"type\":\"minecraft:tag\",\"name\":\"test:gems\",\"expand\":true,\"weight\":1}";
		assertEquals(5d, this.single(pool("1", all)).expectedValue(), 1e-9, "without expand the entry gives every item of the tag");
		assertEquals(2.5d, this.single(pool("1", each)).expectedValue(), 1e-9, "with expand each item is its own draw");
		assertTrue(this.single(pool("1", "{\"type\":\"minecraft:tag\",\"name\":\"test:none\",\"expand\":true}")).isKnownZero(), "an empty tag adds no candidates");
	}

	@Test
	void countFunctions()
	{
		String set = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"functions\":[{\"function\":\"minecraft:set_count\",\"count\":{\"min\":2,\"max\":6}}]}";
		assertEquals(2d, this.single(pool("1", set)).expectedValue(), 1e-9, "uniform 2..6 averages 4; sqrt(4) = 2");
		String add = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"functions\":[{\"function\":\"set_count\",\"count\":3},{\"function\":\"set_count\",\"count\":6,\"add\":true}]}";
		assertEquals(3d, this.single(pool("1", add)).expectedValue(), 1e-9);
		String limit = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"functions\":[{\"function\":\"set_count\",\"count\":64},{\"function\":\"limit_count\",\"limit\":{\"max\":16}}]}";
		assertEquals(4d, this.single(pool("1", limit)).expectedValue(), 1e-9);
		String levels = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:book\",\"functions\":[{\"function\":\"minecraft:enchant_with_levels\",\"levels\":30}]}";
		assertEquals(1d + 0.25d * 5d, this.single(pool("1", levels)).expectedValue(), 1e-9, "levels / 6");
	}

	@Test
	void numberProvidersFollowVanillaDefaults()
	{
		String stick = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}";
		assertEquals(3d, this.single(pool("{\"min\":2,\"max\":4}", stick)).expectedValue(), 1e-9, "an object without a type is uniform");
		assertEquals(5d, this.single(pool("{\"type\":\"minecraft:constant\",\"value\":5}", stick)).expectedValue(), 1e-9);
		assertEquals(5d, this.single(pool("{\"type\":\"minecraft:binomial\",\"n\":10,\"p\":0.5}", stick)).expectedValue(), 1e-9);
		LootEstimate score = this.single(pool("{\"type\":\"minecraft:score\",\"target\":\"this\",\"score\":\"x\"}", stick));
		assertEquals(Completeness.PARTIAL, score.completeness(), "an unreadable roll count makes the value a lower bound");
		assertEquals(1d, score.expectedValue(), 1e-9);
		assertTrue(score.assumedTypes().contains("number provider minecraft:score"));
	}

	@Test
	void weightsAndMalformedEntriesAreHandledSafely()
	{
		String stick = "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"weight\":1}";
		assertEquals(1d, this.single(pool("1", stick, "{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\",\"weight\":0}",
			"{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\",\"weight\":-5}")).expectedValue(), 1e-9, "zero and negative weights never join the draw");
		assertTrue(this.single(pool("1", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"weight\":0}")).isKnownZero());
		LootEstimate bad = this.single(pool("1", "{\"type\":\"Bad Type\"}", stick));
		assertEquals(Set.of(LootTableModel.MALFORMED_TYPE), bad.unsupportedEntryTypes());
		assertEquals(Completeness.PARTIAL, bad.completeness());
		LootEstimate noType = this.single(pool("1", "{\"name\":\"minecraft:stick\"}"));
		assertEquals(Completeness.UNKNOWN, noType.completeness(), "vanilla has no default entry type");
		assertEquals(Completeness.COMPLETE, this.single(pool("1", "{\"type\":\"minecraft:item\",\"name\":\"missing:thing\"}")).completeness(),
			"an unpriceable item is priced at zero, not unknown: vanilla would not load such a table");
	}

	@Test
	void valuesStayBoundedAndFinite()
	{
		LootEstimate huge = this.single(pool("1e300", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"functions\":[{\"function\":\"set_count\",\"count\":1e300}]}"));
		assertTrue(Double.isFinite(huge.expectedValue()));
		assertTrue(huge.expectedValue() <= LootValueEstimator.MAX_VALUE);
		this.overrides = new LootValueEstimator.Overrides(Map.of("test:t", Double.POSITIVE_INFINITY), Map.of());
		assertEquals(0d, this.single("{}").expectedValue(), "an impossible override can never escape as infinity");
	}

	// ---- Overrides ----------------------------------------------------------------------------------------------

	@Test
	void overridesFollowTheDocumentedPrecedence()
	{
		this.table("test:custom", pool("1", "{\"type\":\"somemod:gem\",\"weight\":1}", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\",\"weight\":1}"));
		assertEquals(Completeness.PARTIAL, this.estimate("test:custom").completeness());
		this.overrides = new LootValueEstimator.Overrides(Map.of(), Map.of("somemod:gem", 7d));
		LootEstimate entry = this.estimate("test:custom");
		assertEquals(Completeness.COMPLETE, entry.completeness(), "an entry-type value prices the serializer");
		assertEquals((7d + 1d) / 2d, entry.expectedValue(), 1e-9);
		this.overrides = new LootValueEstimator.Overrides(Map.of("test:custom", 42d), Map.of("somemod:gem", 7d));
		LootEstimate table = this.estimate("test:custom");
		assertEquals(Basis.TABLE_OVERRIDE, table.basis(), "an exact table override wins over everything");
		assertEquals(42d, table.expectedValue());
		this.table("test:wrapper", pool("1", "{\"type\":\"minecraft:loot_table\",\"name\":\"test:custom\"}"));
		assertEquals(42d, this.estimate("test:wrapper").expectedValue(), 1e-9, "also where another table includes it");
		this.overrides = new LootValueEstimator.Overrides(Map.of(), Map.of("minecraft:item", 1000d));
		assertEquals(1d, this.single(pool("1", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}")).expectedValue(), 1e-9,
			"entry-type values never replace a built-in handler");
	}

	@Test
	void aReloadedTableIsReEstimated()
	{
		this.table("test:r", pool("1", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}"));
		double before = this.estimate("test:r").expectedValue();
		this.table("test:r", pool("4", "{\"type\":\"minecraft:item\",\"name\":\"minecraft:stick\"}"));
		assertEquals(4d * before, this.estimate("test:r").expectedValue(), 1e-9);
	}

	@Test
	void storedContentsAreValuedExactly()
	{
		this.pricing.base.put("minecraft:diamond", 5d);
		LootEstimate e = LootValueEstimator.valueContents(List.of(new ContainerContents.ItemFact("minecraft:diamond", 4, 0),
			new ContainerContents.ItemFact("minecraft:book", 1, 2)), this.pricing);
		assertEquals(Completeness.COMPLETE, e.completeness());
		assertEquals(Basis.CONTENTS, e.basis());
		assertEquals(5d * 2d + 1.5d, e.expectedValue(), 1e-9);
	}
}
