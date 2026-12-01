package melonslise.locks.common.util;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.worldgen.locks.Completeness;
import melonslise.locks.common.worldgen.locks.ContainerContents;
import melonslise.locks.common.worldgen.locks.LootEstimate;
import melonslise.locks.common.worldgen.locks.LootTableModel;
import melonslise.locks.common.worldgen.locks.LootValueEstimator;
import melonslise.locks.common.worldgen.locks.LootValueSettings;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Runtime loot valuation for generated locks: the live side of {@link LootValueEstimator}.
 *
 * <p>Holds one immutable snapshot of the server's loot tables, as {@link LootTableModel}s read by the reload listener,
 * plus the set of table ids the server actually loaded. Estimates are cached per table for one snapshot and one set of
 * valuation settings, so a normal decision is a map lookup. A reload, a tag update or a config change publishes a new
 * snapshot or settings object, and the next lookup simply starts a new cache: no lock is held while estimating, and
 * world-generation threads (including C2ME's) never read the resource manager.
 */
public final class LootValueCalculator
{
	// Estimates for ids that are not loaded tables are cached too, but never more than this many per cache.
	private static final int MAX_CACHED = 65_536;

	private static volatile Snapshot snapshot = Snapshot.EMPTY;

	private LootValueCalculator() {}

	private static final class Snapshot
	{
		static final Snapshot EMPTY = new Snapshot(Map.of(), null);

		final Map<String, LootTableModel> models;
		// The ids the server's loot manager loaded, once known; null right after a reload until the server reports them.
		@Nullable
		final Set<String> loaded;
		volatile Cache cache;

		Snapshot(Map<String, LootTableModel> models, @Nullable Set<String> loaded)
		{
			this.models = models;
			this.loaded = loaded;
		}

		@Nullable
		LootTableModel table(String id)
		{
			LootTableModel model = this.models.get(id);
			if(this.loaded == null)
				return model;
			if(!this.loaded.contains(id))
				return null;
			// Loaded by the game but not readable here (not from a JSON file): it exists, so it is unknown, not missing.
			return model != null ? model : LootTableModel.INVALID;
		}
	}

	private record Cache(LootValueSettings settings, ConcurrentHashMap<String, LootEstimate> estimates) {}

	/** Publishes the models read by a data load. Called on the main thread in the reload's apply phase. */
	public static void publishModels(Map<String, LootTableModel> models)
	{
		snapshot = new Snapshot(Map.copyOf(models), null);
	}

	/**
	 * Called once the server's loot tables and tags are in place (world load, and after every {@code /reload}): records
	 * which tables the server actually loaded, drops cached estimates (tag contents may have changed) and logs one
	 * summary of how the chest tables were read.
	 */
	public static void onServerDataReady(@Nullable MinecraftServer server)
	{
		if(server == null)
			return;
		Set<String> loaded = new HashSet<>();
		for(ResourceLocation id : server.getLootData().getKeys(LootDataType.TABLE))
			loaded.add(id.toString());
		Snapshot next = new Snapshot(snapshot.models, Set.copyOf(loaded));
		snapshot = next;
		logSummary(next);
	}

	public static void clear()
	{
		snapshot = Snapshot.EMPTY;
	}

	/** The estimate for a loot table under the current settings. Safe on any thread. */
	public static LootEstimate estimate(ResourceLocation lootTable)
	{
		return estimate(lootTable.toString());
	}

	public static LootEstimate estimate(String lootTable)
	{
		Snapshot snap = snapshot;
		LootValueSettings settings = LocksConfig.generation().lootValues();
		Cache cache = snap.cache;
		if(cache == null || cache.settings() != settings)
		{
			// Benign race: two threads may each start a cache; both hold correct estimates.
			cache = new Cache(settings, new ConcurrentHashMap<>());
			snap.cache = cache;
		}
		LootEstimate cached = cache.estimates().get(lootTable);
		if(cached != null)
			return cached;
		LootEstimate computed = LootValueEstimator.estimate(lootTable, snap::table, new RegistryPricing(settings), settings.overrides());
		if(cache.estimates().size() >= MAX_CACHED)
			return computed;
		LootEstimate raced = cache.estimates().putIfAbsent(lootTable, computed);
		return raced != null ? raced : computed;
	}

	/** Values a prefilled container's stored items under the current settings. */
	public static LootEstimate valueContents(List<ContainerContents.ItemFact> items)
	{
		return LootValueEstimator.valueContents(items, new RegistryPricing(LocksConfig.generation().lootValues()));
	}

	/** Whether the server reported this loot table as loaded. True while that is not known yet. */
	public static boolean isLoaded(String lootTable)
	{
		Set<String> loaded = snapshot.loaded;
		return loaded == null ? snapshot.models.containsKey(lootTable) : loaded.contains(lootTable);
	}

	private static void logSummary(Snapshot snap)
	{
		Map<String, Integer> unpriced = new TreeMap<>();
		int chests = 0, complete = 0, partial = 0, unknown = 0;
		for(String id : snap.models.keySet())
		{
			if(!id.substring(id.indexOf(':') + 1).startsWith("chests/") || (snap.loaded != null && !snap.loaded.contains(id)))
				continue;
			++chests;
			LootEstimate estimate = estimate(id);
			if(estimate.completeness() == Completeness.COMPLETE)
				++complete;
			else if(estimate.completeness() == Completeness.PARTIAL)
				++partial;
			else
				++unknown;
			for(String type : estimate.unsupportedEntryTypes())
				unpriced.merge(type, 1, Integer::sum);
		}
		if(unpriced.isEmpty())
			Locks.LOGGER.info("Loot valuation read {} chest loot tables ({} loot tables in total); all of them could be priced", chests, snap.models.size());
		else
		{
			List<String> types = new ArrayList<>();
			unpriced.forEach((type, count) -> types.add(type + " (" + count + ")"));
			Locks.LOGGER.info("Loot valuation read {} chest loot tables ({} in total): {} priced, {} partly and {} not priceable. Entry types without a price: {}."
				+ " Such loot follows 'Unknown Loot Table Policy'; '/locks generation explain-loot <table>' explains one table.",
				chests, snap.models.size(), complete, partial, unknown, String.join(", ", types.subList(0, Math.min(types.size(), 12))));
		}
	}

	/** Item values from the registries and the compiled settings: the formula documented in '[Loot-Scaled Locks]'. */
	private record RegistryPricing(LootValueSettings settings) implements LootValueEstimator.Pricing
	{
		@Override
		public double stackValue(String item, double count, double enchantLevels)
		{
			ResourceLocation id = ResourceLocation.tryParse(item);
			if(id == null || count <= 0d || !ForgeRegistries.ITEMS.containsKey(id))
				return Double.NaN;
			Item value = ForgeRegistries.ITEMS.getValue(id);
			if(value == null || value == Items.AIR)
				return Double.NaN;
			double base = this.settings.itemValues().getOrDefault(item, this.settings.defaultItemValue());
			Rarity rarity = value.getDefaultInstance().getRarity();
			if(enchantLevels > 0d)
				rarity = switch(rarity)
				{
					case COMMON, UNCOMMON -> Rarity.RARE;
					case RARE -> Rarity.EPIC;
					default -> rarity;
				};
			double rarityMultiplier = switch(rarity)
			{
				case UNCOMMON -> this.settings.uncommonMultiplier();
				case RARE -> this.settings.rareMultiplier();
				case EPIC -> this.settings.epicMultiplier();
				default -> this.settings.commonMultiplier();
			};
			return base * rarityMultiplier * (1d + enchantLevels * this.settings.enchantBonus()) * Math.sqrt(count);
		}

		@Override
		public List<String> tagItems(String tag)
		{
			ResourceLocation id = ResourceLocation.tryParse(tag);
			if(id == null)
				return List.of();
			var named = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id));
			if(named.isEmpty())
				return List.of();
			List<String> items = new ArrayList<>();
			for(Holder<Item> holder : named.get())
			{
				ResourceLocation key = BuiltInRegistries.ITEM.getKey(holder.value());
				if(key != null)
					items.add(key.toString());
			}
			return items;
		}
	}
}
