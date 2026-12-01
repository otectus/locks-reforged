package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * The 1.21 data formats the loot valuation reads on NeoForge, next to the pre-1.21 spellings it still accepts: nested
 * tables named in {@code value}, {@code {id, count, components}} item stacks, number-provider random chances and the
 * enchanted-bonus chance condition. Pure data; no registries.
 */
public class LootFormat121Test
{
	private static final class FlatPricing implements LootValueEstimator.Pricing
	{
		@Override
		public double stackValue(String item, double count, double enchantLevels)
		{
			return (1d + 0.25d * enchantLevels) * Math.sqrt(count);
		}

		@Override
		public List<String> tagItems(String tag)
		{
			return List.of();
		}
	}

	private final Map<String, LootTableModel> tables = new HashMap<>();

	private void table(String id, String json)
	{
		this.tables.put(id, LootTableModel.parse(JsonParser.parseString(json)));
	}

	private LootEstimate estimate(String id)
	{
		return LootValueEstimator.estimate(id, this.tables::get, new FlatPricing(), LootValueEstimator.Overrides.NONE);
	}

	@Test
	void nestedTablesAreNamedInValue()
	{
		this.table("test:inner", "{\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}]}]}");
		this.table("test:outer", "{\"pools\":[{\"rolls\":2,\"entries\":[{\"type\":\"minecraft:loot_table\",\"value\":\"test:inner\"}]}]}");
		this.table("test:legacy", "{\"pools\":[{\"rolls\":2,\"entries\":[{\"type\":\"minecraft:loot_table\",\"name\":\"test:inner\"}]}]}");
		LootEstimate outer = this.estimate("test:outer");
		assertEquals(Completeness.COMPLETE, outer.completeness());
		assertEquals(2d, outer.expectedValue(), 1e-9);
		assertEquals(outer.expectedValue(), this.estimate("test:legacy").expectedValue(), 1e-9, "the pre-1.21 key reads the same");
	}

	@Test
	void anInlineNestedTableIsReportedAsUnpriced()
	{
		this.table("test:t", "{\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"},"
			+ "{\"type\":\"minecraft:loot_table\",\"value\":{\"pools\":[]}}]}]}");
		LootEstimate e = this.estimate("test:t");
		assertEquals(Completeness.PARTIAL, e.completeness());
		assertEquals(Set.of(LootTableModel.INLINE_TABLE_TYPE), e.unsupportedEntryTypes());
		assertEquals(0.5d, e.unknownShare(), 1e-9);
	}

	@Test
	void stackEntriesReadOneTwentyOneStacks()
	{
		// Placebo 1.21: {id, count, components}; the entry's own min/max replace the count.
		this.table("test:new", "{\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"placebo:stack_entry\",\"min\":4,\"max\":4,\"stack\":{\"id\":\"minecraft:diamond_sword\","
			+ "\"count\":1,\"components\":{\"minecraft:enchantments\":{\"levels\":{\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3}}}}}]}]}");
		this.table("test:short", "{\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"placebo:stack_entry\",\"stack\":{\"id\":\"minecraft:enchanted_book\","
			+ "\"components\":{\"minecraft:stored_enchantments\":{\"minecraft:sharpness\":2}}}}]}]}");
		assertEquals((1d + 0.25d * 8d) * Math.sqrt(4d), this.estimate("test:new").expectedValue(), 1e-9);
		assertEquals(1d + 0.25d * 2d, this.estimate("test:short").expectedValue(), 1e-9, "the short component form is the level map itself");
	}

	@Test
	void randomChanceTakesANumberProvider()
	{
		this.table("test:const", "{\"pools\":[{\"rolls\":1,\"conditions\":[{\"condition\":\"minecraft:random_chance\",\"chance\":0.25}],"
			+ "\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}]}]}");
		this.table("test:uniform", "{\"pools\":[{\"rolls\":1,\"conditions\":[{\"condition\":\"minecraft:random_chance\",\"chance\":{\"type\":\"minecraft:uniform\","
			+ "\"min\":0.2,\"max\":0.6}}],\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}]}]}");
		assertEquals(0.25d, this.estimate("test:const").expectedValue(), 1e-9);
		assertEquals(0.4d, this.estimate("test:uniform").expectedValue(), 1e-9);
	}

	@Test
	void anUnopenedChestRollsTheUnenchantedChance()
	{
		// On the pool, where a chance scales the draws; entry-level chances only reweight a draw's candidates.
		this.table("test:t", "{\"pools\":[{\"rolls\":1,\"conditions\":[{\"condition\":\"minecraft:random_chance_with_enchanted_bonus\","
			+ "\"enchantment\":\"minecraft:looting\",\"unenchanted_chance\":0.1,\"enchanted_chance\":{\"type\":\"minecraft:linear\",\"base\":0.2,"
			+ "\"per_level_above_first\":0.1}}],\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"minecraft:diamond\"}]}]}");
		LootEstimate e = this.estimate("test:t");
		assertEquals(0.1d, e.expectedValue(), 1e-9);
		assertTrue(e.assumedTypes().isEmpty(), "a recognised condition is not an assumption");
	}

	@Test
	void containerItemsAreReadInBothStackFormats()
	{
		CompoundTag modern = new CompoundTag();
		modern.putString("id", "minecraft:diamond_sword");
		modern.putInt("count", 2);
		CompoundTag levels = new CompoundTag();
		levels.putInt("minecraft:sharpness", 5);
		CompoundTag enchantments = new CompoundTag();
		enchantments.put("levels", levels);
		CompoundTag components = new CompoundTag();
		components.put("minecraft:enchantments", enchantments);
		modern.put("components", components);

		CompoundTag book = new CompoundTag();
		book.putString("id", "minecraft:enchanted_book");
		book.putInt("count", 1);
		CompoundTag stored = new CompoundTag();
		stored.putInt("minecraft:mending", 1);
		CompoundTag bookComponents = new CompoundTag();
		bookComponents.put("minecraft:stored_enchantments", stored);
		book.put("components", bookComponents);

		CompoundTag legacy = new CompoundTag();
		legacy.putString("id", "minecraft:diamond");
		legacy.putByte("Count", (byte) 3);

		ListTag items = new ListTag();
		items.add(modern);
		items.add(book);
		items.add(legacy);
		CompoundTag nbt = new CompoundTag();
		nbt.put("Items", items);
		ContainerContents c = ContainerContents.fromNbt(nbt);
		assertNull(c.lootTable());
		assertEquals(List.of(new ContainerContents.ItemFact("minecraft:diamond_sword", 2, 5), new ContainerContents.ItemFact("minecraft:enchanted_book", 1, 1),
			new ContainerContents.ItemFact("minecraft:diamond", 3, 0)), c.items());
	}
}
