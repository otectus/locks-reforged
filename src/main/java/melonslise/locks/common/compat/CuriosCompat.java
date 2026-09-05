package melonslise.locks.common.compat;

import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * The only class in the mod that touches the Curios API, so it is loaded lazily and only after
 * {@link CuriosHelper} has confirmed Curios is installed. On 1.21.1
 * {@code CuriosApi.getCuriosInventory} returns a plain {@link java.util.Optional} instead of a
 * LazyOptional, and the ring's own inventory comes from the nullable item capability.
 */
public final class CuriosCompat
{
	private CuriosCompat() {}

	public static ItemStack findMatchingKeyRing(Player player, int lockId)
	{
		return CuriosApi.getCuriosInventory(player).map(inv ->
		{
			var found = inv.findCurios(LocksItems.KEY_RING.get());
			for (var result : found)
			{
				ItemStack ring = result.stack();
				IItemHandler handler = ring.getCapability(Capabilities.ItemHandler.ITEM);
				if (handler == null)
					continue;
				for (int i = 0; i < handler.getSlots(); i++)
				{
					ItemStack key = handler.getStackInSlot(i);
					if (!key.isEmpty() && LocksItemData.getOrSetLockId(key) == lockId)
						return ring;
				}
			}
			return ItemStack.EMPTY;
		}).orElse(ItemStack.EMPTY);
	}

	public static ItemStack findAnyKeyRing(Player player)
	{
		return CuriosApi.getCuriosInventory(player).map(inv ->
		{
			var found = inv.findCurios(LocksItems.KEY_RING.get());
			if (!found.isEmpty())
				return found.get(0).stack();
			return ItemStack.EMPTY;
		}).orElse(ItemStack.EMPTY);
	}
}
