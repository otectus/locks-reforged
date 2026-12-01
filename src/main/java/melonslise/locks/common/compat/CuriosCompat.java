package melonslise.locks.common.compat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

/**
 * Direct Curios API access. Only ever reached through {@link CuriosHelper}, after it has confirmed Curios is installed,
 * so no Curios class loads in a pack without it. Every method here only reads. On 1.21.1
 * {@code CuriosApi.getCuriosInventory} returns a plain {@link java.util.Optional} instead of a LazyOptional.
 */
public final class CuriosCompat
{
	private CuriosCompat() {}

	/** A key ring in a Curios slot, with the slot it occupies. */
	public record EquippedRing(String slot, int index, ItemStack stack) {}

	/**
	 * Every key ring the player wears, ordered by slot identifier and then index, so "the" equipped ring is always the
	 * same one whatever order Curios happens to store its slots in.
	 */
	public static List<EquippedRing> equippedRings(Player player)
	{
		List<EquippedRing> out = new ArrayList<>();
		CuriosApi.getCuriosInventory(player).ifPresent(inv ->
		{
			for(Map.Entry<String, ICurioStacksHandler> entry : inv.getCurios().entrySet())
			{
				var stacks = entry.getValue().getStacks();
				for(int i = 0; i < stacks.getSlots(); ++i)
				{
					ItemStack stack = stacks.getStackInSlot(i);
					if(KeyCredentials.classify(stack) == KeyCredentials.Kind.KEY_RING)
						out.add(new EquippedRing(entry.getKey(), i, stack));
				}
			}
		});
		out.sort(Comparator.comparing(EquippedRing::slot).thenComparingInt(EquippedRing::index));
		return out;
	}

	/** The live stack in one Curios slot, or EMPTY when that slot does not exist. */
	public static ItemStack stackInSlot(Player player, String slot, int index)
	{
		return CuriosApi.getCuriosInventory(player)
			.flatMap(inv -> inv.getStacksHandler(slot))
			.map(handler ->
			{
				var stacks = handler.getStacks();
				return index >= 0 && index < stacks.getSlots() ? stacks.getStackInSlot(index) : ItemStack.EMPTY;
			})
			.orElse(ItemStack.EMPTY);
	}
}
