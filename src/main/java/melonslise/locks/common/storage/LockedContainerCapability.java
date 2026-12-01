package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import melonslise.locks.Locks;
import melonslise.locks.common.service.GuardedItemHandler;
import melonslise.locks.common.util.LockEpoch;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.WorldlyContainerHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.IBlockCapabilityProvider;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

/*
 * Replaces the 1.20.1 getCapability mixins (ChestBlockEntity, BaseContainerBlockEntity, AbstractFurnaceBlockEntity,
 * BrewingStandBlockEntity), which no longer have an injection point: NeoForge resolves block capabilities externally, so
 * automation is denied by a provider instead (doc §21).
 *
 * BlockCapability keeps one provider list per Block and returns the FIRST NON-NULL answer, so this provider only
 * works if it is registered ahead of the vanilla ones. RegisterCapabilitiesEvent is dispatched priority-major
 * (EventPriority HIGHEST -> LOWEST as the outer loop, mods in load order inside), and NeoForge's own vanilla
 * providers go on at NORMAL, so HIGH puts this in front of every one of them -- and in front of any other mod's
 * default-priority container provider too.
 *
 * A locked block answers with a genuine but 0-slot handler, which is what stops hoppers, pipes and modded extractors: a
 * null answer there would simply fall through to the next provider. While unlocked, a container block entity
 * (BaseContainerBlockEntity: chests, barrels, hoppers, dispensers, droppers, shulker boxes, furnaces, brewing stands,
 * crafters and modded containers built on it) gets the handler the providers behind this one give, wrapped in a
 * GuardedItemHandler that re-checks the lock on every operation: other mods often keep a handler they fetched once, and a
 * check made only at lookup would let such a holder keep moving items after the container was locked again (an arena
 * reset). The guard covers both halves of a joined chest. Anything else answers null and falls through untouched, as
 * before. LockableHandler also invalidates the affected positions on every add, remove and lock state change so
 * BlockCapabilityCache holders re-query.
 *
 * Only Capabilities.ItemHandler.BLOCK is covered, matching the 1.20.1 scope -- fluids and energy were never
 * blocked there either.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LockedContainerCapability
{
	private LockedContainerCapability() {}

	// The position this provider is asking the providers behind it about, so it does not answer that one query itself.
	// A provider further down that looks up some other position is still answered normally.
	private record Resolving(Level level, BlockPos pos) {}

	private static final ThreadLocal<Resolving> RESOLVING = new ThreadLocal<>();

	private static final IBlockCapabilityProvider<IItemHandler, Direction> PROVIDER = (world, pos, state, blockEntity, side) ->
	{
		Resolving outer = RESOLVING.get();
		if(outer != null && outer.level() == world && outer.pos().equals(pos))
			return null;
		if(LocksUtil.locked(world, pos))
			return EmptyItemHandler.INSTANCE;
		if(world.isClientSide || !(blockEntity instanceof BaseContainerBlockEntity container))
			return null;
		IItemHandler inner;
		RESOLVING.set(new Resolving(world, pos.immutable()));
		try
		{
			inner = world.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, blockEntity, side);
		}
		finally
		{
			RESOLVING.set(outer);
		}
		// Already guarded (a nested query that resolved through here): never wrap twice.
		if(inner == null || inner instanceof GuardedItemHandler)
			return inner;
		Protection protection = new Protection(container, positions(container));
		ChestType type = chestType(container);
		return new GuardedItemHandler(inner, protection, () -> !container.isRemoved() && chestType(container) == type);
	};

	@SubscribeEvent(priority = EventPriority.HIGH)
	public static void registerCapabilities(RegisterCapabilitiesEvent event)
	{
		// The block registry is frozen by the time this fires, so every container-carrying block -- vanilla and
		// modded alike -- is visible here. That is wider than the 1.20.1 mixins, which only reached a few vanilla
		// block entity classes. WorldlyContainerHolder catches the composter, which has no block entity at all.
		List<Block> blocks = new ArrayList<>();
		for(Block block : BuiltInRegistries.BLOCK)
			if(block instanceof EntityBlock || block instanceof WorldlyContainerHolder)
				blocks.add(block);
		event.registerBlock(Capabilities.ItemHandler.BLOCK, PROVIDER, blocks.toArray(new Block[0]));
	}

	// A chest's single/left/right state: the handler of a joined chest covers both halves, so one made before the chest
	// was joined or split is obsolete. Null for anything that is not a chest.
	private static ChestType chestType(BlockEntity be)
	{
		if(!(be instanceof ChestBlockEntity))
			return null;
		BlockState state = be.getBlockState();
		return state.hasProperty(ChestBlock.TYPE) ? state.getValue(ChestBlock.TYPE) : null;
	}

	// The container's own position, plus the other half of a joined chest: the chest's item handler covers both.
	private static List<BlockPos> positions(BlockEntity be)
	{
		List<BlockPos> out = new ArrayList<>(2);
		BlockPos pos = be.getBlockPos().immutable();
		out.add(pos);
		if(be instanceof ChestBlockEntity)
		{
			BlockState state = be.getBlockState();
			if(state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE)
				out.add(pos.relative(ChestBlock.getConnectedDirection(state)).immutable());
		}
		return out;
	}

	/**
	 * Whether the container is locked right now, for automation (no player, so an Awareness owner's lock still counts).
	 * Answered from the world on the server thread, every time. Another thread may not read the world, so there the
	 * server thread's last answer is used while no lock anywhere has changed since ({@link LockEpoch}), and the container
	 * is refused otherwise.
	 */
	private static final class Protection implements BooleanSupplier
	{
		private record Answer(long epoch, boolean locked) {}

		private final BlockEntity be;
		private final List<BlockPos> positions;
		private volatile Answer last;

		private Protection(BlockEntity be, List<BlockPos> positions)
		{
			this.be = be;
			this.positions = positions;
		}

		@Override
		public boolean getAsBoolean()
		{
			Level level = this.be.getLevel();
			if(level == null || level.isClientSide)
				return false;
			if(level instanceof ServerLevel server && !server.getServer().isSameThread())
			{
				Answer last = this.last;
				return last == null || last.epoch() != LockEpoch.current() || last.locked();
			}
			long epoch = LockEpoch.current();
			// Never load a chunk to answer: the other half of a joined chest lives in a loaded chunk while this one is used.
			List<BlockPos> loaded = new ArrayList<>(this.positions.size());
			for(BlockPos pos : this.positions)
				if(level.hasChunkAt(pos))
					loaded.add(pos);
			boolean locked = LocksUtil.lockedAny(level, loaded);
			Answer last = this.last;
			if(last == null || last.epoch() != epoch || last.locked() != locked)
				this.last = new Answer(epoch, locked);
			return locked;
		}
	}
}
