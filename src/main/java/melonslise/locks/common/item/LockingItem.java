package melonslise.locks.common.item;

import java.util.List;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * Locks and keys: single items that carry a {@link Credential}. Reading one never creates or changes it (see
 * {@link KeyCredentials}). Only locks are ever given a credential by the item itself, and only on the server: a fresh lock
 * gets one when it is crafted or first sits in an inventory. A key is paired by the key recipe and is inert until then.
 */
public class LockingItem extends Item
{
	public LockingItem(Properties props)
	{
		super(props.stacksTo(1));
	}

	// The 1.20.1 NBT key of the legacy integer credential, kept so callers reading old saves still name the same thing.
	// Credentials live in the locks:credential and locks:lock_id components now; LocksItemData is the only class that
	// touches them.
	public static final String KEY_ID = Credential.KEY_LEGACY;

	// Fires on every stack that is constructed or loaded, so a 1.20.1 lock or key converts the moment it is read.
	@Override
	public void verifyComponentsAfterLoad(ItemStack stack)
	{
		LocksItemData.migrateLegacy(stack);
	}

	// Locks get their credential the moment they are crafted, so a lock taken straight from a crafting result into a
	// crafting grid already carries one. inventoryTick remains the backstop for /give, loot, trades, world generation and
	// third-party creation paths that never pass through crafting. Keys are never given one here.
	@Override
	public void onCraftedBy(ItemStack stack, Level world, Player player)
	{
		super.onCraftedBy(stack, world, player);
		if(!world.isClientSide)
			KeyCredentials.initializeLock(stack);
	}

	@Override
	public void inventoryTick(ItemStack stack, Level world, Entity entity, int slot, boolean selected)
	{
		if(!world.isClientSide)
			KeyCredentials.initializeLock(stack);
	}

	@OnlyIn(Dist.CLIENT)
	@Override
	public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag)
	{
		Credential.Read read = KeyCredentials.read(stack);
		if(read.status() == Credential.Status.MALFORMED)
			lines.add(Component.translatable(Locks.ID + ".tooltip.malformed_credential").withStyle(ChatFormatting.RED));
		else if(read.valid() && !LocksServerConfig.HIDE_LOCK_ID.get())
			lines.add(Component.translatable(Locks.ID + ".tooltip.id", read.credential().display()).withStyle(ChatFormatting.DARK_GREEN));
	}
}
