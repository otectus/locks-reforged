package melonslise.locks.common.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.init.LocksItems;
import net.minecraft.world.item.ItemStack;

/**
 * The key ring's component value. NeoForge treats a component value as immutable and caches its hash in the
 * component map, so a KeyRingContents that shared an ItemStack with its caller -- or that inherited the record's
 * generated identity equals -- would make two structurally identical rings compare unequal and a mutated key
 * silently desync from the map's cached hash. Both are what this pins down.
 */
public class KeyRingContentsTest
{
	private static ItemStack key(int id)
	{
		ItemStack stack = new ItemStack(LocksItems.KEY.get());
		LocksItemData.setLockId(stack, id);
		return stack;
	}

	private static KeyRingContents ring(ItemStack... stacks)
	{
		return new KeyRingContents(List.of(stacks));
	}

	// --- immutability ---

	@Test
	void theConstructorCopiesEveryStackOutOfTheCallersList()
	{
		ItemStack mine = key(7);
		List<ItemStack> source = new ArrayList<>(List.of(mine, ItemStack.EMPTY));
		KeyRingContents contents = new KeyRingContents(source);

		// Both routes a caller could take to reach back in: the stack it handed over, and the list itself.
		mine.setCount(64);
		source.set(1, key(9));

		assertEquals(1, contents.get(0).getCount());
		assertEquals(2, contents.size());
		assertTrue(contents.get(1).isEmpty());
	}

	@Test
	void theSlotListItselfCannotBeWrittenThrough()
	{
		KeyRingContents contents = ring(key(7));
		assertThrows(UnsupportedOperationException.class, () -> contents.slots().set(0, ItemStack.EMPTY));
	}

	@Test
	void getHandsOutACopyRatherThanTheStoredStack()
	{
		KeyRingContents contents = ring(key(7));
		contents.get(0).setCount(64);
		assertEquals(1, contents.get(0).getCount());
	}

	@Test
	void getIsBoundedRatherThanThrowing()
	{
		// The ring's configured size can shrink between saves; an out-of-range read must read as empty.
		KeyRingContents contents = ring(key(7));
		assertTrue(contents.get(-1).isEmpty());
		assertTrue(contents.get(5).isEmpty());
	}

	@Test
	void recordAccessorCannotMutateStoredStacksOrTheirHash()
	{
		KeyRingContents contents = ring(key(7));
		int hash = contents.hashCode();
		contents.slots().get(0).setCount(64);
		assertEquals(1, contents.get(0).getCount());
		assertEquals(hash, contents.hashCode());
	}

	// --- withSlot ---

	@Test
	void withSlotReplacesOneSlotAndLeavesTheOriginalAlone()
	{
		KeyRingContents before = ring(key(7), ItemStack.EMPTY);
		KeyRingContents after = before.withSlot(1, key(9));

		assertEquals(9, LocksItemData.getLockId(after.get(1)).getAsInt());
		assertEquals(7, LocksItemData.getLockId(after.get(0)).getAsInt());
		assertTrue(before.get(1).isEmpty(), "withSlot must not mutate the value it was called on");
	}

	@Test
	void withSlotPastTheEndGrowsWithEmptySlots()
	{
		// Slot positions are exact, so the gap is padded rather than closed up.
		KeyRingContents grown = ring(key(7)).withSlot(3, key(9));
		assertEquals(4, grown.size());
		assertTrue(grown.get(1).isEmpty());
		assertTrue(grown.get(2).isEmpty());
		assertEquals(9, LocksItemData.getLockId(grown.get(3)).getAsInt());
	}

	// --- equality by content ---

	@Test
	void twoSeparatelyBuiltRingsWithTheSameKeysAreEqual()
	{
		assertEquals(ring(key(7), ItemStack.EMPTY), ring(key(7), ItemStack.EMPTY));
		assertEquals(ring(key(7)).hashCode(), ring(key(7)).hashCode());
	}

	@Test
	void aDifferentKeyOrCountOrSizeMakesADifferentRing()
	{
		assertNotEquals(ring(key(7)), ring(key(9)));
		assertNotEquals(ring(key(7)), ring(key(7), key(7)));

		ItemStack stacked = key(7);
		stacked.setCount(2);
		assertNotEquals(ring(key(7)), ring(stacked));
	}

	// --- empty ---

	@Test
	void emptyIsTheRightSizeAndHoldsNothing()
	{
		KeyRingContents empty = KeyRingContents.empty(3);
		assertEquals(3, empty.size());
		for(int a = 0; a < 3; ++a)
			assertTrue(empty.get(a).isEmpty());
		assertEquals(KeyRingContents.empty(3), empty);
		assertEquals(0, KeyRingContents.empty(0).size());
	}
}
