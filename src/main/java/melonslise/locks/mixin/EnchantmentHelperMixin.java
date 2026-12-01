package melonslise.locks.mixin;

import java.util.stream.Stream;

import melonslise.locks.common.config.LocksServerConfig;
import net.minecraft.core.Holder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Keep the Forge discoverability/book toggles on tables, random loot and enchanted equipment trades. */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperMixin
{
	@ModifyVariable(method = "getAvailableEnchantmentResults", at = @At("HEAD"), argsOnly = true)
	private static Stream<Holder<Enchantment>> locks$enabledEnchantments(Stream<Holder<Enchantment>> candidates)
	{
		return candidates.filter(holder -> holder.unwrapKey().map(LocksServerConfig::isEnchantmentEnabled).orElse(true));
	}
}
