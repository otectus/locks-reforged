package melonslise.locks.common.enchantment;

import java.util.Optional;

import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;

/**
 * A wandering-trader lock offer that applies the {@code wandering_trader_locks} acquisition settings when the offer is
 * created. Replaces vanilla's {@code EnchantedItemForEmeralds} for locks, which always charged its enchantment
 * surcharge even when no enchantment could be applied.
 *
 * <p>With the defaults (enchant chance 1.0, source enabled, multipliers 1.0) it consumes the trader's random numbers
 * in exactly vanilla's order and produces the same enchanted lock and price: the same level roll, the same
 * {@code #minecraft:on_traded_equipment} pool. The 'Lock Enchant Chance' decides whether the lock attempts enchantment
 * at all, selection runs under the source's policy, and a lock that ends up without any enchantment is sold at its
 * plain base price instead of carrying the enchantment surcharge. Currency, count, uses, XP and price multiplier match
 * the vanilla listing it replaces. Only new offers are affected; saved offers are never rewritten.
 */
public class LockOfferListing implements VillagerTrades.ItemListing
{
	private final Item lock;
	private final int baseEmeraldCost;
	private final int maxUses;
	private final int villagerXp;
	private final float priceMultiplier;

	public LockOfferListing(Item lock, int baseEmeraldCost, int maxUses, int villagerXp)
	{
		this(lock, baseEmeraldCost, maxUses, villagerXp, 0.05F);
	}

	public LockOfferListing(Item lock, int baseEmeraldCost, int maxUses, int villagerXp, float priceMultiplier)
	{
		this.lock = lock;
		this.baseEmeraldCost = baseEmeraldCost;
		this.maxUses = maxUses;
		this.villagerXp = villagerXp;
		this.priceMultiplier = priceMultiplier;
	}

	@Override
	public MerchantOffer getOffer(Entity trader, RandomSource random)
	{
		EnchantmentPolicySnapshot policy = EnchantmentPolicy.snapshot();
		// Rolled first, exactly where vanilla rolls it, so default offers are unchanged.
		int levels = 5 + random.nextInt(15);
		ItemStack stack = new ItemStack(this.lock);
		double chance = policy.traderLockEnchantChance();
		boolean attempt = policy.isSourceEnabled(AcquisitionSource.WANDERING_TRADER_LOCKS)
			&& (chance >= 1d || (chance > 0d && random.nextDouble() < chance));
		if(attempt)
		{
			RegistryAccess registries = trader.level().registryAccess();
			Optional<HolderSet.Named<Enchantment>> pool = registries.registryOrThrow(Registries.ENCHANTMENT).getTag(EnchantmentTags.ON_TRADED_EQUIPMENT);
			stack = EnchantmentPolicy.withSource(AcquisitionSource.WANDERING_TRADER_LOCKS,
				() -> EnchantmentHelper.enchantItem(random, new ItemStack(this.lock), levels, registries, pool));
		}
		int price = stack.isEnchanted() ? Math.min(this.baseEmeraldCost + levels, 64) : Math.min(this.baseEmeraldCost, 64);
		return new MerchantOffer(new ItemCost(Items.EMERALD, price), stack, this.maxUses, this.villagerXp, this.priceMultiplier);
	}
}
