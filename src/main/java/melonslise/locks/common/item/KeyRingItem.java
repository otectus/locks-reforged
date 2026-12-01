package melonslise.locks.common.item;

import melonslise.locks.common.container.KeyRingContainer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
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

	// Opens the ring bound to the exact slot it is held in. The use is handled on both sides, so the other hand's item is
	// not used by the same click. NeoForge folded Forge's NetworkHooks.openScreen into the player itself; the writer sends
	// the ring's location for KeyRingContainer.FACTORY to resolve.
	@Override
	public InteractionResultHolder<ItemStack> use(Level world, Player player, InteractionHand hand)
	{
		ItemStack stack = player.getItemInHand(hand);
		if(!world.isClientSide && player instanceof ServerPlayer serverPlayer)
		{
			KeyRingContainer.Location location = KeyRingContainer.Location.hand(player, hand);
			serverPlayer.openMenu(new KeyRingContainer.Provider(stack, location), new KeyRingContainer.Writer(location));
		}
		return InteractionResultHolder.sidedSuccess(stack, world.isClientSide);
	}
}
