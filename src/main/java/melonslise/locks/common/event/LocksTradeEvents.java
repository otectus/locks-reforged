package melonslise.locks.common.event;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.event.village.WandererTradesEvent;

/*
 * Villager and wandering trader offers. ItemsForEmeralds and EnchantedItemForEmeralds are public in 1.21.1, so the
 * two access transformer lines the 1.20.1 build carried for them are gone. The trade quantities are 1.7.4's (doc
 * §73): picks stack, so the multi-pick offers stay at their restored counts.
 *
 * EnchantedItemForEmeralds now enchants through EnchantmentHelper.enchantItem with an empty HolderSet, i.e. from the
 * item's tradeable pool. The Locks enchantments live in #minecraft:non_treasure (Phase 4), so the locks stay
 * enchantable exactly as before.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksTradeEvents
{
	private LocksTradeEvents() {}

	// One-time warning so a server owner whose trade options were ignored on the first load can see why.
	private static final AtomicBoolean UNLOADED_CONFIG_LOGGED = new AtomicBoolean(false);

	/*
	 * Reads a SERVER option, or its default when the config is not loaded yet.
	 *
	 * On 1.20.1 the trade events fired while the server was starting, with the config long since loaded. On 1.21.1
	 * NeoForge posts them from VillagerTradingManager#loadTrades, which runs inside the initial datapack load in
	 * WorldLoader#load -- before the server exists and therefore before the SERVER config is loaded. Calling get()
	 * there throws "Cannot get config value before config is loaded" and takes the whole dedicated server down at
	 * startup, so every read here goes through this. A /reload after startup re-posts the events with the real
	 * values.
	 */
	private static <T> T cfg(ModConfigSpec.ConfigValue<T> value)
	{
		if(LocksServerConfig.SPEC.isLoaded())
			return value.get();
		if(UNLOADED_CONFIG_LOGGED.compareAndSet(false, true))
			Locks.LOGGER.warn("Villager trades were built before the server config was loaded; using the default trade options. Run /reload to apply locks-server.toml.");
		return value.getDefault();
	}

	@SubscribeEvent
	public static void addVillagerTrades(VillagerTradesEvent e)
	{
		if(!cfg(LocksServerConfig.ENABLE_VILLAGER_TRADES))
			return;
		ResourceLocation wantedProfession = ResourceLocation.tryParse(cfg(LocksServerConfig.VILLAGER_PROFESSION));
		// The static Forge registries are gone; BuiltInRegistries is the 1.21.1 equivalent lookup and the config
		// string is still compared as an exact id, so existing locks-server.toml values keep working.
		if(wantedProfession == null || !wantedProfession.equals(BuiltInRegistries.VILLAGER_PROFESSION.getKey(e.getType())))
			return;
		boolean picks = cfg(LocksServerConfig.ENABLE_VILLAGER_LOCKPICK_TRADES);
		boolean mechs = cfg(LocksServerConfig.ENABLE_VILLAGER_MECHANISM_TRADES);
		boolean locks = cfg(LocksServerConfig.ENABLE_VILLAGER_LOCK_TRADES);
		Int2ObjectMap<List<ItemListing>> levels = e.getTrades();
		List<ItemListing> trades;

		trades = levels.get(1);
		if(picks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.WOOD_LOCK_PICK.get()), 1, 2, 16, 2, 0.05f));
		if(mechs) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.WOOD_LOCK_MECHANISM.get()), 2, 1, 12, 1, 0.2f));
		if(locks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.WOOD_LOCK.get()), 3, 1, 12, 2, 0.2f));

		trades = levels.get(2);
		if(picks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.IRON_LOCK_PICK.get()), 2, 2, 16, 5, 0.05f));
		if(locks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.COPPER_LOCK.get()), 4, 1, 12, 5, 0.2f));

		trades = levels.get(3);
		if(picks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.GOLD_LOCK_PICK.get()), 6, 2, 12, 20, 0.05f));
		if(mechs) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.IRON_LOCK_MECHANISM.get()), 5, 1, 8, 10, 0.2f));
		if(locks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.IRON_LOCK.get()), 6, 1, 8, 10, 0.2f));

		trades = levels.get(4);
		if(picks) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.STEEL_LOCK_PICK.get()), 4, 2, 16, 20, 0.05f));

		trades = levels.get(5);
		if(picks)
		{
			trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.DIAMOND_LOCK_PICK.get()), 8, 2, 12, 30, 0.05f));
			trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.NETHERITE_LOCK_PICK.get()), 16, 1, 6, 30, 0.05f));
		}
		if(mechs) trades.add(new VillagerTrades.ItemsForEmeralds(new ItemStack(LocksItems.STEEL_LOCK_MECHANISM.get()), 8, 1, 8, 30, 0.2f));
	}

	@SubscribeEvent
	public static void addWandererTrades(WandererTradesEvent e)
	{
		if(!cfg(LocksServerConfig.ENABLE_WANDERER_TRADES))
			return;
		boolean picks = cfg(LocksServerConfig.ENABLE_WANDERER_LOCKPICK_TRADES);
		boolean locks = cfg(LocksServerConfig.ENABLE_WANDERER_LOCK_TRADES);
		boolean mechs = cfg(LocksServerConfig.ENABLE_WANDERER_MECHANISM_TRADES);
		List<ItemListing> generic = e.getGenericTrades();
		List<ItemListing> rare = e.getRareTrades();
		if(picks)
		{
			generic.add(new VillagerTrades.ItemsForEmeralds(LocksItems.GOLD_LOCK_PICK.get(), 5, 2, 6, 1));
			generic.add(new VillagerTrades.ItemsForEmeralds(LocksItems.STEEL_LOCK_PICK.get(), 3, 2, 8, 1));
		}
		if(locks)
		{
			generic.add(new VillagerTrades.EnchantedItemForEmeralds(LocksItems.STEEL_LOCK.get(), 16, 4, 1));
			rare.add(new VillagerTrades.EnchantedItemForEmeralds(LocksItems.DIAMOND_LOCK.get(), 28, 4, 1));
			rare.add(new VillagerTrades.EnchantedItemForEmeralds(LocksItems.NETHERITE_LOCK.get(), 40, 4, 1));
		}
		if(mechs)
			rare.add(new VillagerTrades.ItemsForEmeralds(LocksItems.STEEL_LOCK_MECHANISM.get(), 6, 1, 4, 1));
	}
}
