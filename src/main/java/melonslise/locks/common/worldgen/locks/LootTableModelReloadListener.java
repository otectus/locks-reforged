package melonslise.locks.common.worldgen.locks;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonElement;

import melonslise.locks.Locks;
import melonslise.locks.common.util.LootValueCalculator;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Reads every loot table JSON during a data load or {@code /reload} and turns it into a compact
 * {@link LootTableModel}, on the reload's background executor. The models are published as one immutable snapshot in
 * the apply phase, so loot valuation never opens a resource during world generation and never sees a resource manager
 * that a reload is closing. Reads exactly the files the game's own loot loader reads: the same directory
 * ({@code data/<namespace>/loot_table/} in 1.21), with the same pack priority.
 */
public final class LootTableModelReloadListener extends SimplePreparableReloadListener<Map<String, LootTableModel>>
{
	private static final Gson GSON = new Gson();
	private static final FileToIdConverter FILES = FileToIdConverter.json(Registries.elementsDirPath(Registries.LOOT_TABLE));

	@Override
	protected Map<String, LootTableModel> prepare(ResourceManager manager, ProfilerFiller profiler)
	{
		Map<String, LootTableModel> models = new HashMap<>();
		int unreadable = 0;
		for(Map.Entry<ResourceLocation, Resource> file : FILES.listMatchingResources(manager).entrySet())
		{
			String id = FILES.fileToId(file.getKey()).toString();
			try(Reader reader = file.getValue().openAsReader())
			{
				LootTableModel model = LootTableModel.parse(GsonHelper.fromJson(GSON, reader, JsonElement.class));
				models.put(id, model);
				if(model.invalid)
					++unreadable;
			}
			catch(Exception e)
			{
				models.put(id, LootTableModel.INVALID);
				++unreadable;
			}
		}
		if(unreadable > 0)
			Locks.LOGGER.debug("Loot valuation could not read {} loot table file(s); containers using them are valued as unknown", unreadable);
		return models;
	}

	@Override
	protected void apply(Map<String, LootTableModel> models, ResourceManager manager, ProfilerFiller profiler)
	{
		LootValueCalculator.publishModels(models);
	}
}
