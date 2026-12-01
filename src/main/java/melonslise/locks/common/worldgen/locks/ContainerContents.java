package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * What a container block entity holds, read from its saved NBT. The same reader serves a live block entity (through its
 * {@code saveWithoutMetadata(HolderLookup.Provider)} output) and pending block-entity NBT that a chunk has not turned
 * into a block entity yet, so neither path ever unpacks a loot table: an unresolved table is only read, never rolled or
 * removed. Stacks are 1.21's {@code {id, count, components}}; the pre-1.21 {@code {id, Count, tag}} form is still read.
 *
 * @param lootTable the unresolved {@code LootTable}, qualified, or null when the container has none
 * @param items     the stored stacks; vanilla does not save items while a loot table is pending, so this is only
 *                  filled for containers without one
 */
public record ContainerContents(@Nullable String lootTable, List<ItemFact> items)
{
	public static final ContainerContents EMPTY = new ContainerContents(null, List.of());
	private static final int MAX_STACKS = 1024;

	public record ItemFact(String item, int count, int enchantLevels) {}

	public ContainerContents
	{
		items = List.copyOf(items);
	}

	public boolean hasItems()
	{
		return !this.items.isEmpty();
	}

	public static ContainerContents fromNbt(@Nullable CompoundTag tag)
	{
		if(tag == null)
			return EMPTY;
		String table = tag.contains("LootTable", Tag.TAG_STRING) ? LootIds.qualify(tag.getString("LootTable")) : null;
		if(table != null)
			return new ContainerContents(table, List.of());
		List<ItemFact> items = new ArrayList<>();
		ListTag list = tag.getList("Items", Tag.TAG_COMPOUND);
		for(int i = 0; i < list.size() && items.size() < MAX_STACKS; ++i)
		{
			CompoundTag stack = list.getCompound(i);
			String id = LootIds.qualify(stack.getString("id"));
			int count = stack.contains("count", Tag.TAG_ANY_NUMERIC) ? stack.getInt("count") : stack.getByte("Count");
			if(id == null || "minecraft:air".equals(id) || count <= 0)
				continue;
			items.add(new ItemFact(id, count, LootTableModel.stackLevels(stack)));
		}
		return new ContainerContents(null, items);
	}
}
