package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * Reading a container's loot facts from block-entity NBT: the same reader serves live block entities and pending data a
 * chunk has not turned into a block entity yet. Reading never resolves the loot table.
 */
public class ContainerContentsTest
{
	private static CompoundTag stack(String id, int count, CompoundTag tag)
	{
		CompoundTag nbt = new CompoundTag();
		nbt.putString("id", id);
		nbt.putByte("Count", (byte) count);
		if(tag != null)
			nbt.put("tag", tag);
		return nbt;
	}

	private static CompoundTag enchanted(String key, int... levels)
	{
		ListTag list = new ListTag();
		for(int level : levels)
		{
			CompoundTag e = new CompoundTag();
			e.putString("id", "minecraft:sharpness");
			e.putShort("lvl", (short) level);
			list.add(e);
		}
		CompoundTag tag = new CompoundTag();
		tag.put(key, list);
		return tag;
	}

	@Test
	void anUnresolvedLootTableIsRead()
	{
		CompoundTag nbt = new CompoundTag();
		nbt.putString("id", "minecraft:chest");
		nbt.putString("LootTable", "minecraft:chests/simple_dungeon");
		nbt.putLong("LootTableSeed", 123L);
		ContainerContents c = ContainerContents.fromNbt(nbt);
		assertEquals("minecraft:chests/simple_dungeon", c.lootTable());
		assertFalse(c.hasItems());
		CompoundTag unqualified = new CompoundTag();
		unqualified.putString("LootTable", "chests/abandoned_mineshaft");
		assertEquals("minecraft:chests/abandoned_mineshaft", ContainerContents.fromNbt(unqualified).lootTable());
	}

	@Test
	void storedItemsAreReadWithTheirEnchantments()
	{
		CompoundTag nbt = new CompoundTag();
		ListTag items = new ListTag();
		items.add(stack("minecraft:diamond", 5, null));
		items.add(stack("minecraft:diamond_sword", 1, enchanted("Enchantments", 5, 2)));
		items.add(stack("minecraft:enchanted_book", 1, enchanted("StoredEnchantments", 3)));
		items.add(stack("minecraft:air", 1, null));
		items.add(stack("minecraft:stone", 0, null));
		items.add(stack("Not An Id", 3, null));
		nbt.put("Items", items);
		ContainerContents c = ContainerContents.fromNbt(nbt);
		assertNull(c.lootTable());
		assertTrue(c.hasItems());
		assertEquals(List.of(new ContainerContents.ItemFact("minecraft:diamond", 5, 0), new ContainerContents.ItemFact("minecraft:diamond_sword", 1, 7),
			new ContainerContents.ItemFact("minecraft:enchanted_book", 1, 3)), c.items(), "air, empty stacks and malformed ids are skipped");
	}

	@Test
	void emptyAndMissingDataHaveNothing()
	{
		assertFalse(ContainerContents.fromNbt(null).hasItems());
		assertNull(ContainerContents.fromNbt(new CompoundTag()).lootTable());
		CompoundTag dummy = new CompoundTag();
		dummy.putString("id", "DUMMY");
		assertFalse(ContainerContents.fromNbt(dummy).hasItems());
		CompoundTag badTable = new CompoundTag();
		badTable.putString("LootTable", "Bad Table");
		assertNull(ContainerContents.fromNbt(badTable).lootTable(), "a table id the game itself could not read is no table");
	}
}
