package melonslise.locks.mixin;

import java.util.List;
import java.util.Optional;

import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Librarian enchanted-book offers draw uniformly from a tag ({@code #minecraft:tradeable}) and bypass the candidate
 * pool EnchantmentHelper builds. When the {@code villager_books} source is not at its defaults, or the tag holds a
 * disabled Locks enchantment, this replays vanilla's offer with the policy's weights and vanilla's own level range,
 * price, uses, XP and multiplier. Only newly generated offers are affected; saved trades are never rewritten. If no
 * eligible candidate remains there is no offer for this slot (vanilla skips null offers) — never a plain-book stand-in.
 * At the defaults vanilla's own code runs untouched.
 */
@Mixin(VillagerTrades.EnchantBookForEmeralds.class)
public abstract class EnchantedBookTradeMixin
{
	@Shadow
	@Final
	private int villagerXp;

	@Shadow
	@Final
	private TagKey<Enchantment> tradeableEnchantments;

	@Shadow
	@Final
	private int minLevel;

	@Shadow
	@Final
	private int maxLevel;

	@Inject(at = @At("HEAD"), method = "getOffer(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/util/RandomSource;)Lnet/minecraft/world/item/trading/MerchantOffer;", cancellable = true)
	private void locks$offerWithPolicy(Entity trader, RandomSource random, CallbackInfoReturnable<MerchantOffer> cir)
	{
		List<Holder<Enchantment>> pool = trader.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getTag(this.tradeableEnchantments)
			.map(set -> set.stream().toList()).orElse(List.of());
		if(!EnchantmentPolicy.overridesUniform(AcquisitionSource.VILLAGER_BOOKS, pool))
			return;
		Holder<Enchantment> holder = EnchantmentPolicy.pickUniform(AcquisitionSource.VILLAGER_BOOKS, pool.stream().filter(EnchantmentPolicy::isEnabled).toList(), random);
		if(holder == null)
		{
			cir.setReturnValue(null);
			return;
		}
		Enchantment enchantment = holder.value();
		int level = Mth.nextInt(random, Math.max(enchantment.getMinLevel(), this.minLevel), Math.min(enchantment.getMaxLevel(), this.maxLevel));
		ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(holder, level));
		int price = 2 + random.nextInt(5 + level * 10) + 3 * level;
		if(holder.is(EnchantmentTags.DOUBLE_TRADE_PRICE))
			price *= 2;
		if(price > 64)
			price = 64;
		cir.setReturnValue(new MerchantOffer(new ItemCost(Items.EMERALD, price), Optional.of(new ItemCost(Items.BOOK)), book, 12, this.villagerXp, 0.2F));
	}
}
