package melonslise.locks.common.item;

import java.util.function.Supplier;

import com.google.common.base.Suppliers;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.common.loot.LootModifier;

/**
 * Adds Locks' extra structure loot (lock picks, mechanisms) to the tables named by 'Loot Table Injection Patterns'.
 *
 * <p>When a matching table rolls, the companion table {@code locks:inject/<path>} (from
 * {@code data/locks/loot_tables/inject/<path>.json}) is rolled into the same loot with the same context. Tables without a
 * companion get nothing. Decided at roll time, so the server config is always loaded, a config change applies at once,
 * and a datapack can override or add companion tables like any other loot table.
 *
 * <p>This replaces the {@code LootTableLoadEvent} injection used since the port, which never took effect: on the first
 * data load the server config and the server did not exist yet, and on {@code /reload} parsing a pool outside Forge's
 * loot-table context threw for every table.
 */
public class InjectedChestLootModifier extends LootModifier
{
	public static final Supplier<Codec<InjectedChestLootModifier>> CODEC = Suppliers.memoize(() ->
		RecordCodecBuilder.create(inst -> codecStart(inst).apply(inst, InjectedChestLootModifier::new)));

	public InjectedChestLootModifier(LootItemCondition[] conditions)
	{
		super(conditions);
	}

	@Override
	protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext ctx)
	{
		ResourceLocation id = ctx.getQueriedLootTableId();
		if(id == null || Locks.ID.equals(id.getNamespace()) || !LocksServerConfig.matchesLootTablePattern(id))
			return loot;
		LootTable extra = ctx.getResolver().getLootTable(new ResourceLocation(Locks.ID, "inject/" + id.getPath()));
		// Split like LootTable#getRandomItems does around its own roll: modifiers run after that split, so an
		// injected stack larger than its item's stack size would otherwise land in the chest as one illegal stack.
		if(extra != LootTable.EMPTY)
			extra.getRandomItemsRaw(ctx, LootTable.createStackSplitter(ctx.getLevel(), loot::add));
		return loot;
	}

	@Override
	public Codec<? extends IGlobalLootModifier> codec()
	{
		return CODEC.get();
	}
}
