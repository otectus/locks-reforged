package melonslise.locks.common.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/**
 * How a key ring's stored list becomes at most one usable entry per slot. The decoder stands in for "is this a valid,
 * paired key"; everything it rejects, and every slot problem, must be reported and never used.
 */
public class RingLayoutTest
{
	private static CompoundTag entry(Object slot, String id)
	{
		CompoundTag tag = new CompoundTag();
		if(slot instanceof Integer i)
			tag.putInt(RingLayout.KEY_SLOT, i);
		else if(slot instanceof Byte b)
			tag.putByte(RingLayout.KEY_SLOT, b);
		else if(slot instanceof Long l)
			tag.putLong(RingLayout.KEY_SLOT, l);
		else if(slot instanceof Double d)
			tag.putDouble(RingLayout.KEY_SLOT, d);
		else if(slot instanceof String s)
			tag.putString(RingLayout.KEY_SLOT, s);
		tag.putString("id", id);
		return tag;
	}

	private static String decode(CompoundTag tag)
	{
		String id = tag.getString("id");
		return id.startsWith("key") ? id : null;
	}

	private static ListTag list(CompoundTag... entries)
	{
		ListTag list = new ListTag();
		for(CompoundTag e : entries)
			list.add(e);
		return list;
	}

	@Test
	void validEntriesLandInTheirSlots()
	{
		RingLayout.Decoded<String> d = RingLayout.decode(list(entry(0, "key_a"), entry((byte) 8, "key_b")), 9, RingLayoutTest::decode);
		assertEquals("key_a", d.at(0));
		assertEquals("key_b", d.at(8));
		assertEquals(0, d.rejected().size());
	}

	@Test
	void duplicateSlotsKeepTheFirstUsableEntry()
	{
		RingLayout.Decoded<String> d = RingLayout.decode(list(entry(2, "key_first"), entry(2, "key_second")), 9, RingLayoutTest::decode);
		assertEquals("key_first", d.at(2));
		assertEquals(List.of(1), d.rejected(), "the duplicate is reported, not silently used or deleted");
	}

	@Test
	void anUnusableEntryNeverShadowsAUsableOneForTheSameSlot()
	{
		RingLayout.Decoded<String> d = RingLayout.decode(list(entry(4, "nested_ring"), entry(4, "key_real")), 9, RingLayoutTest::decode);
		assertEquals("key_real", d.at(4));
		assertEquals(List.of(0), d.rejected());
	}

	@Test
	void outOfRangeMissingAndNonNumericSlotsAreRejected()
	{
		CompoundTag noSlot = new CompoundTag();
		noSlot.putString("id", "key_x");
		RingLayout.Decoded<String> d = RingLayout.decode(list(entry(-1, "key_a"), entry(9, "key_b"), entry(Long.valueOf(4294967298L), "key_c"),
			entry(2.5d, "key_d"), entry("3", "key_e"), noSlot), 9, RingLayoutTest::decode);
		for(int s = 0; s < 9; ++s)
			assertNull(d.at(s), "slot " + s);
		assertEquals(List.of(0, 1, 2, 3, 4, 5), d.rejected());
	}

	@Test
	void entriesTheDecoderRefusesAreRejected()
	{
		RingLayout.Decoded<String> d = RingLayout.decode(list(entry(0, "key_ring"), entry(1, "lock_pick"), entry(2, "key_ok")), 9, RingLayoutTest::decode);
		assertNull(d.at(1));
		assertEquals("key_ok", d.at(2));
		assertEquals(List.of(1), d.rejected());
		assertEquals("key_ring", d.at(0), "the stand-in decoder accepts ids starting with 'key'");
	}

	@Test
	void nonCompoundEntriesAreRejected()
	{
		ListTag strings = new ListTag();
		strings.add(StringTag.valueOf("junk"));
		RingLayout.Decoded<String> d = RingLayout.decode(strings, 9, RingLayoutTest::decode);
		assertEquals(List.of(0), d.rejected());
	}
}
