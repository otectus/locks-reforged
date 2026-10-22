package melonslise.locks.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

/**
 * Reshapes the weighted candidate pool for the acquisition source in scope, before vanilla rolls it or filters it
 * for compatibility. Does nothing without a scope (mob equipment, other mods' calls) or when the source is at its
 * defaults, so vanilla's odds and random sequence are untouched unless an operator changed a setting.
 */
@Mixin(EnchantmentHelper.class)
public class EnchantmentHelperMixin
{
	@Inject(at = @At("RETURN"), method = "getAvailableEnchantmentResults(ILnet/minecraft/world/item/ItemStack;Z)Ljava/util/List;")
	private static void locks$shapeCandidates(int level, ItemStack stack, boolean treasure, CallbackInfoReturnable<List<EnchantmentInstance>> cir)
	{
		EnchantmentPolicy.shapeCandidates(cir.getReturnValue());
	}
}
