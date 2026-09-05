package melonslise.locks.common.item;

import java.util.List;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.init.LocksTagHelper;
import melonslise.locks.common.util.Lockable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public class LockPickItem extends Item
{
	public static final int MAX_STACK_SIZE = 64;
	public static final Component TOO_COMPLEX_MESSAGE = Component.translatable(Locks.ID + ".status.too_complex");
	public static final ResourceLocation NETHERITE_LOCK_PICK_ID = Locks.id("netherite_lock_pick");

	public LockPickItem(Properties props)
	{
		super(props);
	}

	// Phase 6: restore LocksServerConfig.ENABLE_ATTUNEMENT.get() / ENABLE_COMPLEXITY.get() and
	// ATTUNEMENT_STRENGTH_PER_LEVEL.get(). Hard-coded to the 1.20.1 config defaults while LocksConfig is parked.
	private static final boolean ENABLE_ATTUNEMENT = true;
	private static final boolean ENABLE_COMPLEXITY = true;
	private static final double ATTUNEMENT_STRENGTH_PER_LEVEL = 0.10d;

	// The 1.20.1 NBT key, kept for naming continuity. It is migration-only input now: a legacy value lands in
	// locks:legacy_pick_strength and nothing ever writes it again.
	public static final String KEY_STRENGTH = LocksItemData.KEY_STRENGTH;

	// A pre-1.7.3 pick that carries a baked Strength keeps it; for everything else the registry is the source
	// of truth. Read-only either way, so a pick that has merely been looked at still stacks with a fresh one.
	public static float getStrength(ItemStack stack)
	{
		if(stack.isEmpty())
			return 0f;
		var legacy = LocksItemData.getLegacyPickStrength(stack);
		if(legacy.isPresent())
			return (float) legacy.getAsDouble();
		return LockTypeRegistry.getLockPickStats(stack.getItem()).strength();
	}

	public static boolean canPick(ItemStack stack, int cmp)
	{
		float strength = getStrength(stack);
		if(ENABLE_ATTUNEMENT)
			strength += LocksEnchantments.getLevel(serverProvider(), LocksEnchantments.ATTUNEMENT, stack) * (float) ATTUNEMENT_STRENGTH_PER_LEVEL;
		return strength > cmp * 0.25f;
	}

	public static boolean canPick(ItemStack stack, Lockable lkb)
	{
		return canPick(stack, ENABLE_COMPLEXITY ? LocksEnchantments.getLevel(serverProvider(), LocksEnchantments.COMPLEXITY, lkb.stack) : 0);
	}

	// Enchantment holders live in a world's registry access, which these two static entry points are not given.
	// Phase 5/6 hands the caller's Level down instead; until then the running server's registries stand in, and a
	// client with none reads every level as 0.
	@Nullable
	private static HolderLookup.Provider serverProvider()
	{
		MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
		return server == null ? null : server.registryAccess();
	}

	// Every pick tier carries durability as of 1.7.3, so this is no longer netherite-only. A definition
	// that sets durability to 0 registers a pick with no pool at all, which simply never wears down.
	public static boolean usesDurability(ItemStack stack)
	{
		return stack.isDamageableItem();
	}

	/**
	 * Damages exactly one pick and reports whether that pick broke.
	 *
	 * Damage is stored on an ItemStack, not on an individual item within it. Keeping a damaged multi-item
	 * stack would therefore make every pick appear damaged and would duplicate that damage if the player
	 * split the stack. Work on a singleton copy instead. If it survives with new damage, it becomes the held
	 * pick and the untouched remainder goes back into the inventory. If it breaks, only one item is removed
	 * from the original stack and the next pristine pick remains ready in the hand.
	 */
	public static boolean damagePick(ItemStack stack, Player player, InteractionHand hand, int amount)
	{
		if(stack.getCount() <= 1)
		{
			int countBefore = stack.getCount();
			stack.hurtAndBreak(amount, player, LivingEntity.getSlotForHand(hand));
			return stack.getCount() < countBefore;
		}

		ItemStack wornPick = stack.copy();
		wornPick.setCount(1);
		int damageBefore = wornPick.getDamageValue();
		wornPick.hurtAndBreak(amount, player, LivingEntity.getSlotForHand(hand));

		if(wornPick.isEmpty())
		{
			stack.shrink(1);
			// A multi-item stack represents one active pick followed by pristine picks. Vanilla resets this
			// after a singleton breaks; do the same for the pristine remainder of our stack.
			if(!stack.isEmpty())
				stack.setDamageValue(0);
			return true;
		}

		// Creative mode and Unbreaking can prevent all requested damage. Keep the stack together unless
		// this particular pick actually acquired wear.
		if(wornPick.getDamageValue() == damageBefore)
			return false;

		ItemStack pristineRemainder = stack.copy();
		pristineRemainder.shrink(1);
		pristineRemainder.setDamageValue(0);
		player.setItemInHand(hand, wornPick);
		// This merges with another pristine stack when possible and drops the remainder beside the player
		// when every inventory slot is full, so splitting can never silently delete picks.
		player.getInventory().placeItemBackInInventory(pristineRemainder);
		return false;
	}

	/**
	 * NeoForge's stack-sensitive hook overrides the size of one forced by Properties#durability, which sets the
	 * MAX_DAMAGE component but leaves MAX_STACK_SIZE at its default of 1 — the only combination
	 * ItemStack#validateComponents accepts. ItemStack#isStackable then keeps a worn singleton from merging, so
	 * only pristine picks stack.
	 */
	@Override
	public int getMaxStackSize(ItemStack stack)
	{
		return MAX_STACK_SIZE;
	}

	// Fires on every stack that is constructed or loaded, so a pre-1.8.0 pick's Strength converts on first read.
	@Override
	public void verifyComponentsAfterLoad(ItemStack stack)
	{
		LocksItemData.migrateLegacy(stack);
	}

	public static boolean isNetheriteLockPick(ItemStack stack)
	{
		return isNetheriteLockPick(stack.getItem());
	}

	private static boolean isNetheriteLockPick(Item item)
	{
		return NETHERITE_LOCK_PICK_ID.equals(BuiltInRegistries.ITEM.getKey(item));
	}

	@Override
	public boolean isEnchantable(ItemStack stack)
	{
		return stack.getCount() == 1 && LocksTagHelper.isLockPick(stack);
	}

	// The anvil never consults isEnchantable, and its result is a copy of the whole left input, count
	// included: one enchanted book laid against 64 pristine picks would enchant all 64 for a flat 40
	// levels. NeoForge calls this hook at the end of AnvilMenu#createResult, so refusing a stack here blanks
	// the result slot. A single pick is unaffected.
	@Override
	public boolean isBookEnchantable(ItemStack stack, ItemStack book)
	{
		return stack.getCount() == 1;
	}

	@Override
	public int getEnchantmentValue()
	{
		int value = LockTypeRegistry.getLockPickStats(this).enchantmentValue();
		return value > 0 ? value : super.getEnchantmentValue();
	}

	@Override
	public boolean isValidRepairItem(ItemStack toRepair, ItemStack repair)
	{
		return isNetheriteLockPick(toRepair) && repair.is(Items.NETHERITE_INGOT) || super.isValidRepairItem(toRepair, repair);
	}

	@OnlyIn(Dist.CLIENT)
	@Override
	public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag)
	{
		super.appendHoverText(stack, ctx, lines, flag);
		lines.add(Component.translatable(Locks.ID + ".tooltip.strength", ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(getStrength(stack))).withStyle(ChatFormatting.DARK_GREEN));
	}
}
