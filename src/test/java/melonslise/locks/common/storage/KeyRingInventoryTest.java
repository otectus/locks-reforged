package melonslise.locks.common.storage;

import static org.junit.jupiter.api.Assertions.*;

import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

public class KeyRingInventoryTest
{
	private KeyRingInventory inventory()
	{
		return new KeyRingInventory(new ItemStack(LocksItems.KEY_RING.get()), 1, 9);
	}

	@Test
	void capabilityRejectsNonKeysAndNegativeExtraction()
	{
		KeyRingInventory inventory = inventory();
		ItemStack stone = new ItemStack(Items.STONE, 12);
		assertEquals(12, inventory.insertItem(0, stone, false).getCount());
		assertTrue(inventory.getStackInSlot(0).isEmpty());
		inventory.setStackInSlot(0, new ItemStack(LocksItems.KEY.get(), 12));
		assertTrue(inventory.extractItem(0, -3, false).isEmpty());
		assertEquals(12, inventory.getStackInSlot(0).getCount());
	}

	@Test
	void partialExtractionPersistsAndSimulationDoesNotMutate()
	{
		KeyRingInventory inventory = inventory();
		ItemStack keys = new ItemStack(LocksItems.KEY.get(), 12);
		LocksItemData.setLockId(keys, 42);
		inventory.setStackInSlot(0, keys);
		assertEquals(5, inventory.extractItem(0, 5, true).getCount());
		assertEquals(12, inventory.getStackInSlot(0).getCount());
		assertEquals(5, inventory.extractItem(0, 5, false).getCount());
		assertEquals(7, inventory.getStackInSlot(0).getCount());
		assertEquals(42, LocksItemData.getLockId(inventory.getStackInSlot(0)).orElseThrow());
	}
}
