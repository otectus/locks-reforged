package melonslise.locks.common.item;

import java.util.OptionalInt;

import melonslise.locks.common.container.KeyRingContainer;
import net.minecraft.server.level.ServerPlayer;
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
		// NeoForge folded Forge's NetworkHooks.openScreen into the player itself; the writer supplies the same extra
		// data the 1.20.1 call did (curio flag + hand) for KeyRingContainer.FACTORY to read back.
		if(!world.isClientSide && player instanceof ServerPlayer serverPlayer)
			serverPlayer.openMenu(new KeyRingContainer.Provider(stack), new KeyRingContainer.Writer(hand));
		return new InteractionResultHolder<>(InteractionResult.PASS, stack);
	}
}
