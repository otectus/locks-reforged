package melonslise.locks.common.compat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.capability.ILockableStorage;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.service.LockMutationService;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;

/**
 * Gives every Lootr chest its own lock when a lock was placed on a vanilla double chest that Lootr later converted.
 *
 * <p>Generation locks a joined vanilla double chest with one record over both halves. Lootr replaces each loot chest
 * with an independent single Lootr chest some ticks after its chunk loads, and the record used to stay behind over two
 * separate chests. Now such a record is replaced by two single-chest records carrying the same lock: the same
 * credential (every key that opened the pair opens both), combination, locked state, item, origin and removal policy.
 *
 * <p>Two triggers queue a check, both on the server thread: a Lootr chest appearing in a live level (Lootr's own
 * conversion, through {@code ServerLevelMixin}), and a chunk loading with a two-block record in it, which repairs worlds
 * converted before this fix. The queue drains at the end of the server tick. A record whose two blocks are not both
 * loaded is left alone; the other chunk queues it again when it loads. Nothing is loaded to decide.
 */
public final class LootrChestLocks
{
	private LootrChestLocks() {}

	private static final String LOOTR = "lootr";
	private static final Map<ResourceKey<Level>, LongSet> PENDING = new HashMap<>();
	private static volatile Boolean lootrLoaded;

	private static boolean lootrLoaded()
	{
		Boolean loaded = lootrLoaded;
		if(loaded == null)
			lootrLoaded = loaded = ModList.get() != null && ModList.get().isLoaded(LOOTR);
		return loaded;
	}

	/** Whether this state is a Lootr chest (chest-shaped, from the {@code lootr} namespace). */
	public static boolean isLootrChest(BlockState state)
	{
		return state.hasProperty(ChestBlock.TYPE) && state.hasProperty(ChestBlock.FACING) && LockTargetResolver.isLootrTarget(state);
	}

	/** Server thread only. Queues the records covering this position for a check at the end of the tick. */
	public static void request(ServerLevel level, BlockPos pos)
	{
		PENDING.computeIfAbsent(level.dimension(), k -> new LongLinkedOpenHashSet()).add(pos.asLong());
	}

	/** Server thread only. Queues every two-block horizontal record of a chunk that just loaded; no-op without Lootr. */
	public static void requestChunk(ServerLevel level, ILockableStorage storage)
	{
		if(!lootrLoaded())
			return;
		for(Lockable lkb : storage.get().values())
		{
			if(lkb.binding != null)
				continue;
			BlockPos[] pair = LootrChestSplit.pair(lkb.bb);
			if(pair != null)
				request(level, pair[0]);
		}
	}

	public static void tick(MinecraftServer server)
	{
		if(PENDING.isEmpty())
			return;
		Map<ResourceKey<Level>, LongSet> batch = new HashMap<>(PENDING);
		PENDING.clear();
		for(Map.Entry<ResourceKey<Level>, LongSet> entry : batch.entrySet())
		{
			ServerLevel level = server.getLevel(entry.getKey());
			if(level == null)
				continue;
			ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
			if(handler == null)
				continue;
			for(long packed : entry.getValue())
			{
				BlockPos pos = BlockPos.of(packed);
				Int2ObjectMap<Lockable> inChunk = handler.getInChunk(pos);
				if(inChunk == null || inChunk.isEmpty())
					continue;
				List<Lockable> candidates = new ArrayList<>();
				for(Lockable lkb : inChunk.values())
					if(lkb.binding == null && lkb.covers(pos))
						candidates.add(lkb);
				for(Lockable lkb : candidates)
				{
					try
					{
						trySplit(level, handler, lkb);
					}
					catch(RuntimeException e)
					{
						// Never let one record take the server tick down; it simply stays as it was.
						Locks.LOGGER.error("Splitting lock {} over two Lootr chests failed; keeping it unchanged", lkb.id, e);
					}
				}
			}
		}
	}

	public static void clear()
	{
		PENDING.clear();
		lootrLoaded = null;
	}

	private static void trySplit(ServerLevel level, ILockableHandler handler, Lockable lkb)
	{
		if(handler.getLoaded().get(lkb.id) != lkb)
			return;
		BlockPos[] pair = LootrChestSplit.pair(lkb.bb);
		if(pair == null || !level.hasChunkAt(pair[0]) || !level.hasChunkAt(pair[1]))
			return;
		BlockState a = level.getBlockState(pair[0]), b = level.getBlockState(pair[1]);
		if(!LootrChestSplit.shouldSplit(half(a), half(b), a.is(b.getBlock())))
			return;
		// A picking session works against this record's identity; it ends rather than carry over to either new record.
		LockMutationService.closePickingSessions(level, lkb);
		Lockable first = copyAt(level, lkb, pair[0]), second = copyAt(level, lkb, pair[1]);
		if(!handler.remove(lkb.id))
			return;
		if(handler.add(first))
		{
			if(handler.add(second))
			{
				Locks.LOGGER.info("Lock {} covered two separate Lootr chests at {} and {}; each now has its own lock ({} and {})",
					lkb.id, pair[0].toShortString(), pair[1].toShortString(), first.id, second.id);
				return;
			}
			handler.remove(first.id);
		}
		// Something else claimed one of the blocks: put the original back exactly as it was.
		if(!handler.add(lkb))
			Locks.LOGGER.error("Lock {} at {} could not be split or restored; its blocks are already covered by another lock", lkb.id, pair[0].toShortString());
	}

	private static LootrChestSplit.Half half(BlockState state)
	{
		boolean chest = state.hasProperty(ChestBlock.TYPE) && state.hasProperty(ChestBlock.FACING);
		return new LootrChestSplit.Half(chest, chest && LockTargetResolver.isLootrTarget(state),
			chest ? state.getValue(ChestBlock.TYPE) : null, chest ? state.getValue(ChestBlock.FACING) : null);
	}

	private static Lockable copyAt(ServerLevel level, Lockable lkb, BlockPos pos)
	{
		Lockable copy = new Lockable(new Cuboid6i(pos, pos), null, lkb.lock.copy(), lkb.tr, lkb.stack.copy(), level, lkb.origin);
		copy.removable = lkb.removable;
		return copy;
	}
}
