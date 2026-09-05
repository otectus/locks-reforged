package melonslise.locks.common.init;

import melonslise.locks.Locks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Native steel ore blocks. These are ALWAYS registered under stable IDs regardless of the configured
 * {@link melonslise.locks.common.steel.SteelMaterialMode} or any installed steel mod — only their generation and
 * production recipes are gated by {@link melonslise.locks.common.steel.NativeSteelPolicy}. Registered from
 * {@link melonslise.locks.Locks} before {@code LocksItems} so the block items resolve.
 *
 * <p>Properties mirror vanilla iron / deepslate iron ore. The blocks drop themselves (standard Silk-Touch-safe
 * block loot) and are smelted/blasted into {@code locks:steel_ingot}.
 */
public final class LocksBlocks
{
	public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Locks.ID);
	public static final DeferredRegister.Items BLOCK_ITEMS = DeferredRegister.createItems(Locks.ID);

	public static final DeferredBlock<Block> STEEL_ORE = BLOCKS.register("steel_ore",
		() -> new Block(BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.requiresCorrectToolForDrops()
			.strength(3.0F, 3.0F)
			.sound(SoundType.STONE)));

	public static final DeferredBlock<Block> DEEPSLATE_STEEL_ORE = BLOCKS.register("deepslate_steel_ore",
		() -> new Block(BlockBehaviour.Properties.of()
			.mapColor(MapColor.DEEPSLATE)
			.requiresCorrectToolForDrops()
			.strength(4.5F, 3.0F)
			.sound(SoundType.DEEPSLATE)));

	public static final DeferredItem<Item> STEEL_ORE_ITEM = BLOCK_ITEMS.register("steel_ore",
		() -> new BlockItem(STEEL_ORE.get(), new Item.Properties()));

	public static final DeferredItem<Item> DEEPSLATE_STEEL_ORE_ITEM = BLOCK_ITEMS.register("deepslate_steel_ore",
		() -> new BlockItem(DEEPSLATE_STEEL_ORE.get(), new Item.Properties()));

	private LocksBlocks() {}

	public static void register(IEventBus modBus)
	{
		BLOCKS.register(modBus);
		BLOCK_ITEMS.register(modBus);
	}
}
