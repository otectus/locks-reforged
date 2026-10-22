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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.trading.MerchantOffer;

/**
 * Librarian enchanted-book offers draw uniformly from every tradeable enchantment. When the {@code villager_books}
 * source is not at its defaults, this replays vanilla's offer with the policy's weights and vanilla's own price,
 * uses, XP and multiplier. Only newly generated offers are affected; saved trades are never rewritten. If no eligible
 * candidate remains there is no offer for this slot (vanilla skips null offers) — never an empty enchanted book.
 */
@Mixin(targets = "net.minecraft.world.entity.npc.VillagerTrades$EnchantBookForEmeralds")
public class EnchantBookForEmeraldsMixin
{
	@Shadow
	@Final
	private int villagerXp;

	@Inject(at = @At("HEAD"), method = "getOffer(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/util/RandomSource;)Lnet/minecraft/world/item/trading/MerchantOffer;", cancellable = true)
	private void locks$offerWithPolicy(Entity trader, RandomSource random, CallbackInfoReturnable<MerchantOffer> cir)
	{
		if(!EnchantmentPolicy.overridesUniform(AcquisitionSource.VILLAGER_BOOKS, List.of()))
			return;
		List<Enchantment> candidates = BuiltInRegistries.ENCHANTMENT.stream().filter(Enchantment::isTradeable).toList();
		Enchantment enchantment = EnchantmentPolicy.pickUniform(AcquisitionSource.VILLAGER_BOOKS, candidates, random);
		if(enchantment == null)
		{
			cir.setReturnValue(null);
			return;
		}
		int level = Mth.nextInt(random, enchantment.getMinLevel(), enchantment.getMaxLevel());
		ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment, level));
		int price = 2 + random.nextInt(5 + level * 10) + 3 * level;
		if(enchantment.isTreasureOnly())
			price *= 2;
		if(price > 64)
			price = 64;
		cir.setReturnValue(new MerchantOffer(new ItemStack(Items.EMERALD, price), new ItemStack(Items.BOOK), book, 12, this.villagerXp, 0.2F));
	}
}
