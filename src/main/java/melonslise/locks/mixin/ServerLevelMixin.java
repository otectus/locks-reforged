package melonslise.locks.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.LootrChestLocks;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorBindingReconciler;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorOperationContext;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Deferred cleanup of locks whose block was replaced by something that cannot be locked.
 *
 * <p>Door-aware since 1.8.1. A garage door retracting its panels replaces them with air as a matter of course; that is
 * not the destruction of the locked object. So:
 * <ul>
 * <li>a lock with a door binding is never popped here: the change only queues one coalesced reconciliation of that
 * record, which follows the door's panels and drops the lock (once) only when no durable control survives;</li>
 * <li>a plain lock on a recognised door is kept when the change was an expected transition of an operation Locks
 * authorized (the evidence is captured now, synchronously, and carried into the deferred task, since the scope that
 * vouched for it has ended by then);</li>
 * <li>everything else behaves exactly as before.</li>
 * </ul>
 */
@Mixin(ServerLevel.class)
public class ServerLevelMixin
{
	@Inject(at = @At("HEAD"), method = "sendBlockUpdated(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;I)V")
	private void sendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flag, CallbackInfo ci)
	{
		if(oldState.is(newState.getBlock()))
			return;
		ServerLevel world = (ServerLevel) (Object) this;
		BlockPos immutablePos = pos.immutable();
		// Evidence must be read now: by the time the deferred task runs, the operation's scope is long closed.
		boolean expectedDoorTransition = DoorOperationContext.expectsChange(world, immutablePos)
			&& (DoorAdapterRegistry.adapterFor(oldState) != null || DoorAdapterRegistry.adapterFor(newState) != null);
		// Lootr converting a loot chest: a lock still spanning a former double chest is split, one lock per chest.
		boolean lootrChest = LootrChestLocks.isLootrChest(newState);
		world.getServer().tell(new TickTask(world.getServer().getTickCount() + 1, () ->
		{
			// The handler is a side table now instead of a level capability; getExisting so a level that never
			// held a lockable is not given one from inside a block update.
			LockableHandler handler = LocksLevelServices.getExisting(world);
			if(handler == null)
				return;
			Int2ObjectMap<Lockable> chunkLockables = handler.getInChunk(immutablePos);
			if(chunkLockables == null || chunkLockables.isEmpty())
				return;
			if(lootrChest)
				LootrChestLocks.request(world, immutablePos);
			boolean lockable = LocksServerConfig.canLock(world, immutablePos);
			IntArrayList toRemove = new IntArrayList();
			for(Lockable lkb : chunkLockables.values())
			{
				DoorBinding binding = lkb.binding;
				if(binding != null)
				{
					// The bound door's own reconciliation decides; a change in one of its columns (a panel appearing
					// below a control, outside the current bounds) concerns it too.
					if(lkb.bb.intersects(immutablePos) || inColumn(binding, immutablePos))
						DoorBindingReconciler.request(world, lkb.id);
					continue;
				}
				if(!lkb.bb.intersects(immutablePos) || lockable)
					continue;
				if(expectedDoorTransition)
				{
					// Kept, and adopted into a door binding when its association is unambiguous.
					DoorCompat.diagnostic("retained:" + lkb.id, "Kept plain lock {} through an authorized door transition at {}", lkb.id, immutablePos.toShortString());
					DoorLockService.tryAdopt(world, lkb);
					continue;
				}
				toRemove.add(lkb.id);
			}
			for(int i = 0; i < toRemove.size(); i++)
			{
				Lockable lkb = handler.getLoaded().get(toRemove.getInt(i));
				if(lkb == null)
					continue;
				world.playSound(null, immutablePos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 0.8f + world.random.nextFloat() * 0.4f);
				world.addFreshEntity(new ItemEntity(world, immutablePos.getX() + 0.5d, immutablePos.getY() + 0.5d, immutablePos.getZ() + 0.5d, lkb.stack));
				handler.remove(lkb.id);
			}
		}));
	}

	/** Whether a position lies in one of the binding's control columns, within the door span below its control. */
	private static boolean inColumn(DoorBinding binding, BlockPos pos)
	{
		int span = DoorCompat.limits().maxSpan();
		for(long control : binding.controls())
			if(BlockPos.getX(control) == pos.getX() && BlockPos.getZ(control) == pos.getZ() && pos.getY() <= BlockPos.getY(control) && pos.getY() >= BlockPos.getY(control) - span)
				return true;
		return false;
	}
}
