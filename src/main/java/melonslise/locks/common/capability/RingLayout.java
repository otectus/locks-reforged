package melonslise.locks.common.capability;

import java.util.Arrays;
import java.util.function.Function;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Turns a key ring's stored {@code Items} list into at most one validated entry per slot. Pure: the caller supplies the
 * decoder that turns one stored entry into a usable value (or null), so the slot rules are unit-tested without items.
 *
 * <p>An entry is used only when its {@code Slot} is a number inside {@code [0, size)}, no earlier usable entry claimed
 * that slot, and the decoder accepts it. Everything else (duplicates, out-of-range or missing slots, data the decoder
 * rejects) is reported by list index so it can be set aside, never silently used and never silently deleted.
 */
public final class RingLayout
{
	public static final String KEY_SLOT = "Slot";

	private RingLayout() {}

	/**
	 * @param bySlot     the usable value per slot, null where the slot is empty
	 * @param listIndex  the list index each used value came from, -1 where empty
	 * @param rejected   list indices of entries that were not used, in list order
	 */
	public record Decoded<T>(Object[] bySlot, int[] listIndex, IntList rejected)
	{
		@SuppressWarnings("unchecked")
		public T at(int slot)
		{
			return (T) this.bySlot[slot];
		}
	}

	public static <T> Decoded<T> decode(ListTag list, int size, Function<CompoundTag, T> decoder)
	{
		Object[] bySlot = new Object[size];
		int[] listIndex = new int[size];
		Arrays.fill(listIndex, -1);
		IntList rejected = new IntArrayList();
		for(int i = 0; i < list.size(); ++i)
		{
			Tag raw = list.get(i);
			if(!(raw instanceof CompoundTag entry) || !entry.contains(KEY_SLOT, Tag.TAG_ANY_NUMERIC))
			{
				rejected.add(i);
				continue;
			}
			// Read wide so a corrupt long or double cannot wrap into a valid index.
			long slot = entry.getLong(KEY_SLOT);
			double exact = entry.getDouble(KEY_SLOT);
			if(slot < 0 || slot >= size || exact != slot || listIndex[(int) slot] != -1)
			{
				rejected.add(i);
				continue;
			}
			T value = decoder.apply(entry);
			if(value == null)
			{
				rejected.add(i);
				continue;
			}
			bySlot[(int) slot] = value;
			listIndex[(int) slot] = i;
		}
		return new Decoded<>(bySlot, listIndex, rejected);
	}
}
