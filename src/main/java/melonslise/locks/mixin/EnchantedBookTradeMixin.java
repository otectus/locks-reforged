package melonslise.locks.mixin;

import java.util.List;
import java.util.Optional;

import melonslise.locks.common.config.LocksServerConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Librarian books select directly from a tag and bypass EnchantmentHelper's candidate pool. */
@Mixin(VillagerTrades.EnchantBookForEmeralds.class)
public abstract class EnchantedBookTradeMixin
{
	@Redirect(method = "getOffer", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Registry;getRandomElementOf(Lnet/minecraft/tags/TagKey;Lnet/minecraft/util/RandomSource;)Ljava/util/Optional;"))
	private Optional<Holder<Enchantment>> locks$enabledBooks(Registry<Enchantment> registry, TagKey<Enchantment> tag, RandomSource random)
	{
		List<Holder<Enchantment>> candidates = registry.getTag(tag).stream().flatMap(set -> set.stream())
			.filter(holder -> holder.unwrapKey().map(LocksServerConfig::isEnchantmentEnabled).orElse(true)).toList();
		return candidates.isEmpty() ? Optional.empty() : Optional.of(candidates.get(random.nextInt(candidates.size())));
	}
}
