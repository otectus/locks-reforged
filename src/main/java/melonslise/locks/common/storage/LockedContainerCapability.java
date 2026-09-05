package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;

import melonslise.locks.Locks;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.IBlockCapabilityProvider;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

/*
 * Replaces the three 1.20.1 getCapability mixins (ChestBlockEntity, BaseContainerBlockEntity,
 * AbstractFurnaceBlockEntity), which no longer have an injection point: NeoForge resolves block capabilities
 * externally, so automation is denied by a provider instead (doc §21).
 *
 * BlockCapability keeps one provider list per Block and returns the FIRST NON-NULL answer, so this provider only
 * works if it is registered ahead of the vanilla ones. RegisterCapabilitiesEvent is dispatched priority-major
 * (EventPriority HIGHEST -> LOWEST as the outer loop, mods in load order inside), and NeoForge's own vanilla
 * providers go on at NORMAL, so HIGH puts this in front of every one of them -- and in front of any other mod's
 * default-priority container provider too.
 *
 * Returning null while unlocked is what lets the real handler run; a locked block answers with a genuine but
 * 0-slot handler, which is what stops hoppers, pipes and modded extractors: a null answer there would simply
 * fall through to the next provider. LockableHandler invalidates the affected positions on every add, remove and
 * lock state change so BlockCapabilityCache holders re-query.
 *
 * Only Capabilities.ItemHandler.BLOCK is covered, matching the 1.20.1 scope -- fluids and energy were never
 * blocked there either.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LockedContainerCapability
{
	private LockedContainerCapability() {}

	private static final IBlockCapabilityProvider<IItemHandler, Direction> PROVIDER =
		(world, pos, state, blockEntity, side) -> LocksUtil.locked(world, pos) ? EmptyItemHandler.INSTANCE : null;

	@SubscribeEvent(priority = EventPriority.HIGH)
	public static void registerCapabilities(RegisterCapabilitiesEvent event)
	{
		// The block registry is frozen by the time this fires, so every container-carrying block -- vanilla and
		// modded alike -- is visible here. That is wider than the 1.20.1 mixins, which only reached three vanilla
		// block entity classes. WorldlyContainerHolder catches the composter, which has no block entity at all.
		List<Block> blocks = new ArrayList<>();
		for(Block block : BuiltInRegistries.BLOCK)
			if(block instanceof EntityBlock || block instanceof WorldlyContainerHolder)
				blocks.add(block);
		event.registerBlock(Capabilities.ItemHandler.BLOCK, PROVIDER, blocks.toArray(new Block[0]));
	}
}
