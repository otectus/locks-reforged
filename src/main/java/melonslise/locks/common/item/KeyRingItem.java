package melonslise.locks.common.item;

import java.util.OptionalInt;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class KeyRingItem extends Item
{
	public final int rows;

	public KeyRingItem(int rows, Properties props)
	{
		super(props.stacksTo(1));
		this.rows = rows;
	}

	public int getSize()
	{
		return this.rows * 9;
	}

	// Fires on every stack that is constructed or loaded. The scalar keys convert here; the nested Items list
	// needs a registry provider and so converts on the first LocksItemData.getKeyRingContents call instead.
	@Override
	public void verifyComponentsAfterLoad(ItemStack stack)
	{
		LocksItemData.migrateLegacy(stack);
	}

	public static boolean containsId(ItemStack stack, int id)
	{
		int size = stack.getItem() instanceof KeyRingItem ring ? ring.getSize() : 9;
		for(ItemStack key : LocksItemData.getKeyRingContents(stack, size).slots())
		{
			OptionalInt keyId = LocksItemData.getLockId(key);
			if(keyId.isPresent() && keyId.getAsInt() == id)
				return true;
		}
		return false;
	}

	@Override
	public InteractionResultHolder<ItemStack> use(Level world, Player player, InteractionHand hand)
	{
		ItemStack stack = player.getItemInHand(hand);
		// Phase 5: reopen KeyRingContainer through IPlayerExtension#openMenu(MenuProvider, Consumer<RegistryFriendlyByteBuf>)
		// once the menu and its payload move back.
		return new InteractionResultHolder<>(InteractionResult.PASS, stack);
	}
}
