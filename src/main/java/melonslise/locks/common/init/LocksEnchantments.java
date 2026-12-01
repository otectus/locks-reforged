package melonslise.locks.common.init;

import java.util.Optional;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

/**
 * Enchantments are data-driven as of 1.21, so this is no longer a registry: the twelve definitions live in
 * data/locks/enchantment/*.json and this class only names them and reads levels off a stack.
 *
 * The ids are unchanged from 1.20.1, which is what lets an imported enchanted lock keep its enchantments.
 */
public final class LocksEnchantments
{
	public static final ResourceKey<Enchantment>
		SHOCKING = key("shocking"),
		STURDY = key("sturdy"),
		COMPLEXITY = key("complexity"),
		SILENT = key("silent"),
		AUTO_PICK = key("auto_pick"),
		REINFORCED = key("reinforced"),
		AWARENESS = key("awareness"),
		FINESSE = key("finesse"),
		ATTUNEMENT = key("attunement"),
		GROUNDED = key("grounded"),
		QUIET_HAND = key("quiet_hand"),
		LAST_CATCH = key("last_catch");

	private LocksEnchantments() {}

	private static ResourceKey<Enchantment> key(String name)
	{
		return ResourceKey.create(Registries.ENCHANTMENT, Locks.id(name));
	}

	/**
	 * Empty when there is no provider to hand, or when the datapack defining the enchantment has been removed. Holders are
	 * resolved per call and never cached: they belong to the registry of one world and go stale with it.
	 */
	public static Optional<Holder<Enchantment>> holder(@Nullable HolderLookup.Provider provider, ResourceKey<Enchantment> key)
	{
		if(provider == null)
			return Optional.empty();
		// lookup covers a RegistryAccess as well as a datapack HolderLookup.Provider, so callers can pass either.
		return provider.lookup(Registries.ENCHANTMENT).flatMap(lookup -> lookup.get(key)).map(holder -> (Holder<Enchantment>) holder);
	}

	public static int getLevel(ResourceKey<Enchantment> key, ItemStack stack)
	{
		for(var entry : EnchantmentHelper.getEnchantmentsForCrafting(stack).entrySet())
			if(entry.getKey().is(key))
				return entry.getIntValue();
		return 0;
	}

	public static int getLevel(@Nullable HolderLookup.Provider provider, ResourceKey<Enchantment> key, ItemStack stack)
	{
		return holder(provider, key).map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack)).orElse(0);
	}

	public static int getLevel(Level world, ResourceKey<Enchantment> key, ItemStack stack)
	{
		return getLevel(world.registryAccess(), key, stack);
	}
}
