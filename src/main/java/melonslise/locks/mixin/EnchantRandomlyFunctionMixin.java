package melonslise.locks.mixin;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code enchant_randomly} draws uniformly, so a weight change could never tune it, and in 1.21 its pool (a tag such
 * as {@code #minecraft:on_random_loot}, a datapack's own list, or the whole registry) never passes an availability check.
 * When the {@code random_loot} source is not at its defaults, or the pool holds a disabled Locks enchantment, this
 * replays vanilla's function with the policy's weights: the same candidates, the same compatibility filter, the same
 * level roll, the same book handling and the loot context's own RNG. With no eligible candidate left the item is
 * returned unenchanted (a book stays a book). Otherwise vanilla's own code runs untouched.
 */
@Mixin(EnchantRandomlyFunction.class)
public abstract class EnchantRandomlyFunctionMixin
{
	@Shadow
	@Final
	private Optional<HolderSet<Enchantment>> options;

	@Shadow
	@Final
	private boolean onlyCompatible;

	@Inject(at = @At("HEAD"), method = "run(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;", cancellable = true)
	private void locks$runWithPolicy(ItemStack stack, LootContext context, CallbackInfoReturnable<ItemStack> cir)
	{
		boolean book = stack.is(Items.BOOK);
		boolean compatibleOnly = !book && this.onlyCompatible;
		// Vanilla's own pool, built without touching the RNG, so leaving vanilla's path afterwards changes nothing.
		List<Holder<Enchantment>> pool = this.options.map(HolderSet::stream)
			.orElseGet(() -> context.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).holders().map(Function.identity()))
			.filter(holder -> !compatibleOnly || stack.supportsEnchantment(holder))
			.toList();
		if(!EnchantmentPolicy.overridesUniform(AcquisitionSource.RANDOM_LOOT, pool))
			return;
		RandomSource random = context.getRandom();
		Holder<Enchantment> enchantment = EnchantmentPolicy.pickUniform(AcquisitionSource.RANDOM_LOOT,
			pool.stream().filter(EnchantmentPolicy::isEnabled).toList(), random);
		if(enchantment == null)
		{
			cir.setReturnValue(stack);
			return;
		}
		int level = Mth.nextInt(random, enchantment.value().getMinLevel(), enchantment.value().getMaxLevel());
		ItemStack result = book ? new ItemStack(Items.ENCHANTED_BOOK) : stack;
		result.enchant(enchantment, level);
		cir.setReturnValue(result);
	}
}
