package melonslise.locks.common.loot;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksLootModifiers;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/*
 * Replaces the 1.20.1 LootTableLoadEvent handler, which read locks:loot_tables/inject/<path>.json off the resource
 * manager, deserialized its pools with a hand-built Gson and mutated the loaded table. NeoForge wants loot additions
 * expressed as Global Loot Modifiers (doc §69), so the inject files are ordinary loot tables now and this modifier
 * rolls the matching one into the drops.
 *
 * The built-in neoforge:add_table modifier cannot be used: which tables get injected is driven by the server config's
 * "Loot Table Injection Patterns" list, which a static table id in JSON cannot express.
 */
public class LocksLootModifier extends LootModifier
{
	public static final MapCodec<LocksLootModifier> CODEC =
		RecordCodecBuilder.mapCodec(inst -> LootModifier.codecStart(inst).apply(inst, LocksLootModifier::new));

	// Path prefix under the locks namespace that holds the injected tables. Also the recursion guard: rolling an
	// inject table produces a nested LootContext whose queried id is the inject table itself, and that id would
	// otherwise match the same config patterns and inject into itself forever.
	private static final String INJECT_PREFIX = "inject/";

	public LocksLootModifier(LootItemCondition[] conditions)
	{
		super(conditions);
	}

	@Override
	protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> generatedLoot, LootContext context)
	{
		ResourceLocation id = context.getQueriedLootTableId();
		if(id == null || (Locks.ID.equals(id.getNamespace()) && id.getPath().startsWith(INJECT_PREFIX)))
			return generatedLoot;
		if(!LocksServerConfig.matchesLootTablePattern(id))
			return generatedLoot;
		// The 1.20.1 handler keyed the inject file off the queried table's PATH alone and ignored its namespace, so
		// e.g. both minecraft:chests/simple_dungeon and any other namespace's chests/simple_dungeon resolve to
		// locks:inject/chests/simple_dungeon. That mapping is preserved verbatim.
		ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, Locks.id(INJECT_PREFIX + id.getPath()));
		LootTable table = context.getLevel().getServer().reloadableRegistries().getLootTable(key);
		if(table == LootTable.EMPTY)
			return generatedLoot;
		// The LootContext overload reuses this roll's params, random source and luck rather than starting a fresh
		// one, so the injected pools roll under the same conditions as the table they are joining. The stack
		// splitter is what LootTable#getRandomItems does around its own raw roll -- and what neoforge:add_table
		// does -- so an oversized inject stack is split into stack-sized pieces exactly as the 1.20.1 addPool
		// path did, instead of landing in the drops as one illegal stack.
		table.getRandomItemsRaw(context, LootTable.createStackSplitter(context.getLevel(), generatedLoot::add));
		return generatedLoot;
	}

	@Override
	public MapCodec<? extends IGlobalLootModifier> codec()
	{
		return LocksLootModifiers.INJECT.get();
	}
}
