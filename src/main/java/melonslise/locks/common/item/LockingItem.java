package melonslise.locks.common.item;

import java.util.List;
import java.util.OptionalInt;

import melonslise.locks.Locks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public class LockingItem extends Item
{
	public LockingItem(Properties props)
	{
		super(props.stacksTo(1));
	}

	// The 1.20.1 NBT key, kept so callers reading old saves still name the same thing. The value now lives in
	// the locks:lock_id component; LocksItemData is the only class that touches it.
	public static final String KEY_ID = LocksItemData.KEY_ID;

	public static ItemStack copyId(ItemStack from, ItemStack to)
	{
		return LocksItemData.copyLockId(from, to);
	}

	public static int getOrSetId(ItemStack stack)
	{
		return LocksItemData.getOrSetLockId(stack);
	}

	public static boolean hasId(ItemStack stack)
	{
		return LocksItemData.hasLockId(stack);
	}

	// Read-only counterpart to getOrSetId, which writes a random id into whatever stack it is handed —
	// including ItemStack.EMPTY. Use this anywhere the stack might be empty or might legitimately have no id yet.
	public static OptionalInt readId(ItemStack stack)
	{
		return LocksItemData.getLockId(stack);
	}

	// Fires on every stack that is constructed or loaded, so a 1.20.1 lock or key converts the moment it is read.
	@Override
	public void verifyComponentsAfterLoad(ItemStack stack)
	{
		LocksItemData.migrateLegacy(stack);
	}

	// Locks and keys get their id the moment they are crafted, so a lock taken straight from a crafting
	// result into a crafting grid already carries one. inventoryTick below remains the backstop for
	// /give, loot, worldgen and third-party creation paths that never pass through crafting.
	@Override
	public void onCraftedBy(ItemStack stack, Level world, Player player)
	{
		super.onCraftedBy(stack, world, player);
		if(!world.isClientSide)
			getOrSetId(stack);
	}

	@Override
	public void inventoryTick(ItemStack stack, Level world, Entity entity, int slot, boolean selected)
	{
		if(!world.isClientSide)
			getOrSetId(stack);
	}

	@OnlyIn(Dist.CLIENT)
	@Override
	public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag)
	{
		// Phase 6: restore LocksServerConfig.HIDE_LOCK_ID.get(). Hard-coded to the 1.20.1 config default (false)
		// while LocksConfig is parked.
		boolean hideLockId = false;
		OptionalInt id = readId(stack);
		if(!hideLockId && id.isPresent())
			lines.add(Component.translatable(Locks.ID + ".tooltip.id", ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(id.getAsInt())).withStyle(ChatFormatting.DARK_GREEN));
	}
}
