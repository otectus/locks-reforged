package melonslise.locks.mixin;

import java.util.List;
import java.util.stream.Stream;

import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The weighted candidate pool behind the enchanting table, enchant_with_levels loot, enchanted trades and generated
 * locks. Disabled Locks enchantments are removed from the candidate stream for every caller (the 1.21 equivalent of
 * the 1.20.1 discovery predicate), and the finished pool is then reshaped for the acquisition source in scope. Without a
 * scope (mob equipment, other mods' calls) or at a source's defaults the pool is vanilla's, so vanilla's odds and random
 * sequence are untouched unless an operator changed a setting.
 */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperMixin
{
	@ModifyVariable(method = "getAvailableEnchantmentResults", at = @At("HEAD"), argsOnly = true)
	private static Stream<Holder<Enchantment>> locks$enabledEnchantments(Stream<Holder<Enchantment>> candidates)
	{
		return candidates.filter(EnchantmentPolicy::isEnabled);
	}

	@Inject(method = "getAvailableEnchantmentResults", at = @At("RETURN"))
	private static void locks$shapeCandidates(int level, ItemStack stack, Stream<Holder<Enchantment>> candidates, CallbackInfoReturnable<List<EnchantmentInstance>> cir)
	{
		EnchantmentPolicy.shapeCandidates(cir.getReturnValue());
	}
}
