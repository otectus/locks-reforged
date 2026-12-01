package melonslise.locks.common.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.KeyRingContents;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.key.Credential;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

/**
 * The key ring's item handler as other mods see it, not just the GUI: only paired keys go in, bad indexes and amounts and
 * simulations change nothing, reads hand out copies, and anything stored that is not a usable key is never matched and
 * is set aside (not deleted) on the next write.
 */
public class KeyRingInventoryTest
{
	private static KeyRingInventory inventory()
	{
		return new KeyRingInventory(new ItemStack(LocksItems.KEY_RING.get()), 1, 9);
	}

	private static ItemStack key(Credential credential)
	{
		ItemStack key = new ItemStack(LocksItems.KEY.get());
		LocksItemData.writeCredential(key, credential);
		return key;
	}

	private static ItemStack key(int legacy)
	{
		return key(new Credential.Legacy(legacy));
	}

	@Test
	void onlyPairedKeysGoIn()
	{
		KeyRingInventory inventory = inventory();
		List<ItemStack> refused = List.of(new ItemStack(Items.STONE, 12), new ItemStack(LocksItems.KEY.get()), new ItemStack(LocksItems.KEY_BLANK.get(), 3),
			new ItemStack(LocksItems.KEY_RING.get()), new ItemStack(LocksItems.MASTER_KEY.get()), new ItemStack(LocksItems.IRON_LOCK.get()));
		for(ItemStack offered : refused)
		{
			ItemStack rest = inventory.insertItem(0, offered.copy(), false);
			assertEquals(offered.getCount(), rest.getCount(), "refused: " + offered);
			assertTrue(inventory.getStackInSlot(0).isEmpty());
			inventory.setStackInSlot(0, offered.copy());
			assertTrue(inventory.getStackInSlot(0).isEmpty(), "setStackInSlot refuses it too: " + offered);
		}
		assertTrue(inventory.insertItem(0, key(new Credential.Modern(UUID.randomUUID())), false).isEmpty());
		assertFalse(inventory.getStackInSlot(0).isEmpty());
	}

	@Test
	void badSlotsAndNonPositiveAmountsChangeNothing()
	{
		KeyRingInventory inventory = inventory();
		inventory.setStackInSlot(0, key(42));
		ItemStack offered = key(7);
		assertSame(offered, inventory.insertItem(-1, offered, false));
		assertSame(offered, inventory.insertItem(9, offered, false));
		assertTrue(inventory.extractItem(-1, 1, false).isEmpty());
		assertTrue(inventory.extractItem(99, 1, false).isEmpty());
		assertTrue(inventory.extractItem(0, 0, false).isEmpty());
		assertTrue(inventory.extractItem(0, -3, false).isEmpty());
		assertTrue(inventory.getStackInSlot(-1).isEmpty());
		inventory.setStackInSlot(99, key(1));
		assertEquals(42, LocksItemData.getLockId(inventory.getStackInSlot(0)).orElseThrow());
		assertEquals(1, inventory.snapshot().size());
	}

	@Test
	void simulationNeverWritesAndReadsAreCopies()
	{
		KeyRingInventory inventory = inventory();
		assertTrue(inventory.insertItem(1, key(42), true).isEmpty());
		assertTrue(inventory.getStackInSlot(1).isEmpty(), "a simulated insert stores nothing");
		inventory.setStackInSlot(1, key(42));
		assertEquals(1, inventory.extractItem(1, 1, true).getCount());
		assertFalse(inventory.getStackInSlot(1).isEmpty(), "a simulated extract removes nothing");

		inventory.getStackInSlot(1).shrink(1);
		assertFalse(inventory.getStackInSlot(1).isEmpty(), "changing a returned stack changes nothing");
		assertEquals(1, inventory.extractItem(1, 5, false).getCount());
		assertTrue(inventory.getStackInSlot(1).isEmpty());
	}

	@Test
	void storedEntriesThatAreNotKeysAreNeverUsedAndAreSetAsideOnWrite()
	{
		ItemStack ring = new ItemStack(LocksItems.KEY_RING.get());
		List<ItemStack> stored = new ArrayList<>();
		stored.add(new ItemStack(LocksItems.KEY.get()));                  // unpaired
		stored.add(key(42));                                             // valid
		stored.add(new ItemStack(Items.STONE, 3));                       // not a key
		for(int s = 3; s < 9; ++s)
			stored.add(ItemStack.EMPTY);
		stored.add(key(99));                                             // past the ring's nine slots
		LocksItemData.setKeyRingContents(ring, new KeyRingContents(stored));
		KeyRingInventory inventory = new KeyRingInventory(ring, 1, 9);

		assertEquals(1, inventory.snapshot().size(), "only the paired key in range counts");
		assertEquals(42, LocksItemData.getLockId(inventory.snapshot().get(0)).orElseThrow());
		assertTrue(inventory.getStackInSlot(0).isEmpty());
		assertTrue(inventory.getStackInSlot(2).isEmpty());
		assertEquals(3, inventory.rejectedEntries());
		assertNull(ring.get(LocksDataComponents.KEY_RING_QUARANTINE.get()), "reading sets nothing aside");

		inventory.setStackInSlot(4, key(7));
		KeyRingContents quarantine = ring.get(LocksDataComponents.KEY_RING_QUARANTINE.get());
		assertNotNull(quarantine, "the first write moves the unusable entries aside");
		assertEquals(3, quarantine.size());
		assertEquals(0, inventory.rejectedEntries());
		assertEquals(9, ring.get(LocksDataComponents.KEY_RING_CONTENTS.get()).size());
		assertEquals(2, inventory.snapshot().size());
	}

	@Test
	void anImpossibleStackSizeIsClampedToTheItemsMaximum()
	{
		ItemStack ring = new ItemStack(LocksItems.KEY_RING.get());
		LocksItemData.setKeyRingContents(ring, new KeyRingContents(List.of(key(42).copyWithCount(5))));
		KeyRingInventory inventory = new KeyRingInventory(ring, 1, 9);
		assertEquals(1, inventory.getStackInSlot(0).getCount());
		assertEquals(1, inventory.extractItem(0, 5, false).getCount());
		assertTrue(inventory.getStackInSlot(0).isEmpty());
	}
}
