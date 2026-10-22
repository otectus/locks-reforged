package melonslise.locks.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantRandomlyFunction;

/**
 * {@code enchant_randomly} draws uniformly, so a rarity change could never tune it. When the {@code random_loot}
 * source is not at its defaults — or a datapack's fixed list names a disabled Locks enchantment — this replays
 * vanilla's function with the policy's weights: the same candidates, the same level roll, the same book handling and
 * the loot context's own RNG. With no eligible candidate left the item is returned unenchanted (a book stays a book).
 * At the defaults vanilla's own code runs untouched.
 */
@Mixin(EnchantRandomlyFunction.class)
public class EnchantRandomlyFunctionMixin
{
	@Shadow
	@Final
	List<Enchantment> enchantments;

	@Inject(at = @At("HEAD"), method = "run(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/storage/loot/LootContext;)Lnet/minecraft/world/item/ItemStack;", cancellable = true)
	private void locks$runWithPolicy(ItemStack stack, LootContext context, CallbackInfoReturnable<ItemStack> cir)
	{
		if(!EnchantmentPolicy.overridesUniform(AcquisitionSource.RANDOM_LOOT, this.enchantments))
			return;
		RandomSource random = context.getRandom();
		boolean book = stack.is(Items.BOOK);
		List<Enchantment> candidates = this.enchantments.isEmpty()
			? BuiltInRegistries.ENCHANTMENT.stream().filter(Enchantment::isDiscoverable).filter(e -> book || e.canEnchant(stack)).toList()
			: this.enchantments.stream().filter(EnchantmentPolicy::isEnabled).toList();
		Enchantment enchantment = EnchantmentPolicy.pickUniform(AcquisitionSource.RANDOM_LOOT, candidates, random);
		if(enchantment == null)
		{
			cir.setReturnValue(stack);
			return;
		}
		int level = Mth.nextInt(random, enchantment.getMinLevel(), enchantment.getMaxLevel());
		if(book)
		{
			ItemStack enchantedBook = new ItemStack(Items.ENCHANTED_BOOK);
			EnchantedBookItem.addEnchantment(enchantedBook, new EnchantmentInstance(enchantment, level));
			cir.setReturnValue(enchantedBook);
			return;
		}
		stack.enchant(enchantment, level);
		cir.setReturnValue(stack);
	}
}
