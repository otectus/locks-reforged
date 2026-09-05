package melonslise.locks.common.init;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import melonslise.locks.Locks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class LocksItems
{
	public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Locks.ID);

	// Non-data-driven items (hardcoded)
	public static final DeferredItem<Item>
		SPRING = ITEMS.register("spring", () -> new Item(new Item.Properties())),
		WOOD_LOCK_MECHANISM = ITEMS.register("wood_lock_mechanism", () -> new Item(new Item.Properties())),
		IRON_LOCK_MECHANISM = ITEMS.register("iron_lock_mechanism", () -> new Item(new Item.Properties())),
		STEEL_LOCK_MECHANISM = ITEMS.register("steel_lock_mechanism", () -> new Item(new Item.Properties())),
		COPPER_LOCK_MECHANISM = ITEMS.register("copper_lock_mechanism", () -> new Item(new Item.Properties())),
		// Steel material - provided by this mod so forge:ingots/steel and forge:nuggets/steel are
		// never empty in a vanilla-only install; external steel mods merge into the same tags.
		STEEL_INGOT = ITEMS.register("steel_ingot", () -> new Item(new Item.Properties())),
		STEEL_NUGGET = ITEMS.register("steel_nugget", () -> new Item(new Item.Properties())),
		// Phase 3 stub: KeyBlankItem extends LockingItem (data components)
		KEY_BLANK = ITEMS.register("key_blank", () -> new Item(new Item.Properties())),
		// Phase 3 stub: KeyItem (data components)
		KEY = ITEMS.register("key", () -> new Item(new Item.Properties())),
		// Phase 3 stub: MasterKeyItem (data components)
		MASTER_KEY = ITEMS.register("master_key", () -> new Item(new Item.Properties())),
		// Phase 3 stub: KeyRingItem (item handler capability + data components)
		KEY_RING = ITEMS.register("key_ring", () -> new Item(new Item.Properties()));

	// Data-driven lock and lockpick items
	private static final Map<ResourceLocation, DeferredItem<Item>> LOCK_ITEMS = new LinkedHashMap<>();
	private static final Map<ResourceLocation, DeferredItem<Item>> LOCKPICK_ITEMS = new LinkedHashMap<>();

	// Backward-compatible static fields (populated after loadDefinitions + register calls)
	public static DeferredItem<Item> WOOD_LOCK, COPPER_LOCK, IRON_LOCK, STEEL_LOCK, GOLD_LOCK, DIAMOND_LOCK, NETHERITE_LOCK;
	public static DeferredItem<Item> WOOD_LOCK_PICK, COPPER_LOCK_PICK, IRON_LOCK_PICK, STEEL_LOCK_PICK, GOLD_LOCK_PICK, DIAMOND_LOCK_PICK, NETHERITE_LOCK_PICK;

	private LocksItems() {}

	public static void register(IEventBus modBus)
	{
		// Load JSON definitions before registering items
		LockTypeRegistry.loadDefinitions();

		// Register data-driven locks
		for (var entry : LockTypeRegistry.allLockDefinitions().entrySet())
		{
			boolean fireRes = entry.getValue().fireResistant();
			// Phase 3 stub: LockItem (data components)
			DeferredItem<Item> obj = ITEMS.register(entry.getKey().getPath(), () -> new Item(fireRes ? new Item.Properties().fireResistant() : new Item.Properties()));
			LOCK_ITEMS.put(entry.getKey(), obj);
		}

		// Register data-driven lockpicks
		for (var entry : LockTypeRegistry.allLockPickDefinitions().entrySet())
		{
			var pickStats = entry.getValue();
			Item.Properties properties = pickStats.fireResistant() ? new Item.Properties().fireResistant() : new Item.Properties();
			// Durability is what makes a pick break, so it has to be baked in here rather than read at use
			// time. A definition asking for 0 wants an unbreakable pick: leave the item undamageable, since
			// durability(0) would instead make the very first wrong pin destroy it.
			if (pickStats.durability() > LockTypeRegistry.UNBREAKABLE_DURABILITY)
				properties = properties.durability(pickStats.durability());
			Item.Properties finalProperties = properties;
			// Phase 3 stub: LockPickItem (data components + enchantments)
			DeferredItem<Item> obj = ITEMS.register(entry.getKey().getPath(), () -> new Item(finalProperties));
			LOCKPICK_ITEMS.put(entry.getKey(), obj);
		}

		// Populate backward-compatible static fields
		WOOD_LOCK = LOCK_ITEMS.get(Locks.id("wood_lock"));
		COPPER_LOCK = LOCK_ITEMS.get(Locks.id("copper_lock"));
		IRON_LOCK = LOCK_ITEMS.get(Locks.id("iron_lock"));
		STEEL_LOCK = LOCK_ITEMS.get(Locks.id("steel_lock"));
		GOLD_LOCK = LOCK_ITEMS.get(Locks.id("gold_lock"));
		DIAMOND_LOCK = LOCK_ITEMS.get(Locks.id("diamond_lock"));
		NETHERITE_LOCK = LOCK_ITEMS.get(Locks.id("netherite_lock"));

		WOOD_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("wood_lock_pick"));
		COPPER_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("copper_lock_pick"));
		IRON_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("iron_lock_pick"));
		STEEL_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("steel_lock_pick"));
		GOLD_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("gold_lock_pick"));
		DIAMOND_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("diamond_lock_pick"));
		NETHERITE_LOCK_PICK = LOCKPICK_ITEMS.get(Locks.id("netherite_lock_pick"));

		ITEMS.register(modBus);
	}

	public static Map<ResourceLocation, DeferredItem<Item>> getLockItems()
	{
		return Collections.unmodifiableMap(LOCK_ITEMS);
	}

	public static Map<ResourceLocation, DeferredItem<Item>> getLockPickItems()
	{
		return Collections.unmodifiableMap(LOCKPICK_ITEMS);
	}
}
