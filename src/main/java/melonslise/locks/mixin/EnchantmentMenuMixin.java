package melonslise.locks.mixin;

import java.util.List;
import java.util.stream.Stream;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Runs the enchanting table's selection under the {@code enchanting_table} source. The preview clue and the final
 * enchantment both come from this one method with the same seed, so they stay consistent; costs are not touched.
 */
@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuMixin
{
	@Redirect(method = "getEnchantmentList(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/item/ItemStack;II)Ljava/util/List;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;selectEnchantment(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/item/ItemStack;ILjava/util/stream/Stream;)Ljava/util/List;"))
	private List<EnchantmentInstance> locks$selectWithPolicy(RandomSource random, ItemStack stack, int level, Stream<Holder<Enchantment>> candidates)
	{
		return EnchantmentPolicy.withSource(AcquisitionSource.ENCHANTING_TABLE, () -> EnchantmentHelper.selectEnchantment(random, stack, level, candidates));
	}
}
