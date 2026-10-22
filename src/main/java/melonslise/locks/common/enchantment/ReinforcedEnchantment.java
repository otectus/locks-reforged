package melonslise.locks.common.enchantment;

import melonslise.locks.common.init.LocksEnchantments;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.entity.EquipmentSlot;

public class ReinforcedEnchantment extends Enchantment
{
	public ReinforcedEnchantment()
	{
		super(Rarity.RARE, LocksEnchantments.LOCK_TYPE, new EquipmentSlot[] { EquipmentSlot.MAINHAND });
	}

	@Override
	public int getMinCost(int level)
	{
		return 5 + (level - 1) * 10;
	}

	@Override
	public int getMaxCost(int level)
	{
		return 50;
	}

	@Override
	public int getMaxLevel()
	{
		return 3;
	}

	@Override
	public boolean isDiscoverable() { return EnchantmentPolicy.isEnabled(this); }

	@Override
	public boolean isTradeable() { return EnchantmentPolicy.isEnabled(this); }

	@Override
	public boolean isAllowedOnBooks() { return EnchantmentPolicy.isEnabled(this); }
}
