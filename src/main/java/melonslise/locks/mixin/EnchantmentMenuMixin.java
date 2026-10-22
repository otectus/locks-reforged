package melonslise.locks.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

/**
 * Runs the enchanting table's selection under the {@code enchanting_table} source. The preview clue and the final
 * enchantment both come from this one method with the same seed, so they stay consistent; costs are not touched.
 */
@Mixin(EnchantmentMenu.class)
public class EnchantmentMenuMixin
{
	@Redirect(method = "getEnchantmentList(Lnet/minecraft/world/item/ItemStack;II)Ljava/util/List;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;selectEnchantment(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/item/ItemStack;IZ)Ljava/util/List;"))
	private List<EnchantmentInstance> locks$selectWithPolicy(RandomSource random, ItemStack stack, int level, boolean treasure)
	{
		return EnchantmentPolicy.withSource(AcquisitionSource.ENCHANTING_TABLE, () -> EnchantmentHelper.selectEnchantment(random, stack, level, treasure));
	}
}
