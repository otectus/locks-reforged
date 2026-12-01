package melonslise.locks.common.compat.door;

import java.util.HashMap;
import java.util.Map;

import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;

/**
 * Keeps bound door locks in step with their blocks. Block changes request a reconciliation by record id; requests are
 * coalesced and run once per record at the end of the server tick, however many panels moved, so a garage retracting
 * fifty panels reconciles its lock once. Reconciling never loads a chunk:
 * <ul>
 * <li>panels that appeared or retracted change the member set and the broad bounds, under the same record, key,
 * combination, owner and enchantments;</li>
 * <li>a destroyed control shrinks the door; the anchor moves to a surviving control only when its own is gone;</li>
 * <li>only when no durable control survives is the lock dropped, once, and the record removed;</li>
 * <li>a door that cannot be read right now (an unloaded column) keeps its binding untouched, and so does a binding
 * from a provider this build does not know.</li>
 * </ul>
 */
public final class DoorBindingReconciler
{
	private DoorBindingReconciler() {}

	private static final Map<ResourceKey<Level>, IntSet> PENDING = new HashMap<>();
	// A geometry move refused because a chunk it needs is unloaded is retried a few times, then left for the next change.
	private static final Map<ResourceKey<Level>, Map<Integer, Integer>> RETRIES = new HashMap<>();
	private static final int MAX_RETRIES = 20;

	/** Server thread only. */
	public static void request(ServerLevel level, int lockableId)
	{
		PENDING.computeIfAbsent(level.dimension(), k -> new IntLinkedOpenHashSet()).add(lockableId);
	}

	public static void tick(MinecraftServer server)
	{
		if(PENDING.isEmpty())
			return;
		Map<ResourceKey<Level>, IntSet> batch = new HashMap<>(PENDING);
		PENDING.clear();
		for(Map.Entry<ResourceKey<Level>, IntSet> entry : batch.entrySet())
		{
			ServerLevel level = server.getLevel(entry.getKey());
			if(level == null)
				continue;
			ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
			if(handler == null)
				continue;
			for(int id : entry.getValue())
			{
				Lockable lkb = handler.getLoaded().get(id);
				if(lkb == null || lkb.binding == null)
					continue;
				try
				{
					reconcile(level, handler, lkb);
				}
				catch(RuntimeException e)
				{
					// Never let one record take the server tick down; the binding simply stays as it was.
					Locks.LOGGER.error("Reconciling door lock {} failed; keeping it unchanged", id, e);
				}
			}
		}
	}

	public static void clear()
	{
		PENDING.clear();
		RETRIES.clear();
	}

	private static void reconcile(ServerLevel level, ILockableHandler handler, Lockable lkb)
	{
		DoorBinding binding = lkb.binding;
		DoorAdapter adapter = DoorAdapterRegistry.forProvider(binding.provider);
		if(adapter == null)
			return;
		DoorBinding next;
		try
		{
			next = adapter.reconcile(level, binding);
		}
		catch(DoorAdapter.IncompleteException e)
		{
			return;
		}
		catch(RuntimeException e)
		{
			Locks.LOGGER.warn("Could not reconcile door lock {} ({}); keeping it unchanged", lkb.id, binding, e);
			return;
		}
		if(next == null)
		{
			drop(level, handler, lkb);
			return;
		}
		if(next == binding || next.sameGeometry(binding))
			return;
		if(handler.updateGeometry(lkb, next))
		{
			Map<Integer, Integer> retries = RETRIES.get(level.dimension());
			if(retries != null)
				retries.remove(lkb.id);
			DoorCompat.diagnostic("reconciled:" + lkb.id, "Door lock {} now has {} members (revision {})", lkb.id, next.memberCount(), next.revision);
			return;
		}
		Map<Integer, Integer> retries = RETRIES.computeIfAbsent(level.dimension(), k -> new HashMap<>());
		int attempts = retries.merge(lkb.id, 1, Integer::sum);
		if(attempts <= MAX_RETRIES)
			request(level, lkb.id);
		else
			retries.remove(lkb.id);
	}

	/** The door is gone: drop its lock once, where it was attached, and remove the record. */
	private static void drop(ServerLevel level, ILockableHandler handler, Lockable lkb)
	{
		BlockPos at = lkb.binding.anchorPos();
		level.playSound(null, at, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 0.8f + level.random.nextFloat() * 0.4f);
		level.addFreshEntity(new ItemEntity(level, at.getX() + 0.5d, at.getY() + 0.5d, at.getZ() + 0.5d, lkb.stack));
		handler.remove(lkb.id);
	}
}
