package melonslise.locks.mixin;

import java.util.Optional;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.functions.EnchantWithLevelsFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Runs the {@code enchant_with_levels} loot function under the {@code random_loot} source, with the loot context RNG. */
@Mixin(EnchantWithLevelsFunction.class)
public abstract class EnchantWithLevelsFunctionMixin
{
	@Redirect(method = "run(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;enchantItem(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/core/RegistryAccess;Ljava/util/Optional;)Lnet/minecraft/world/item/ItemStack;"))
	private ItemStack locks$enchantWithPolicy(RandomSource random, ItemStack stack, int levels, RegistryAccess registries, Optional<? extends HolderSet<Enchantment>> options)
	{
		return EnchantmentPolicy.withSource(AcquisitionSource.RANDOM_LOOT, () -> EnchantmentHelper.enchantItem(random, stack, levels, registries, options));
	}
}
