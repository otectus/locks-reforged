package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorGuard;
import melonslise.locks.common.compat.door.DoorOperationContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The operation boundary for door blocks: every click, neighbour update and scheduled tick a door receives through the
 * block-state dispatcher is checked here, before the door's own code runs, plays a sound or writes anything. Covers
 * custom door classes that never call a vanilla door method, and other mods that call the dispatcher for a neighbouring
 * leaf (Quark's double doors).
 *
 * <p>Non-door blocks pay one cached class lookup. A request with no lock involved runs untouched. When a lock is
 * involved and the request is allowed, the native call is re-invoked inside an authorized scope, in a try/finally, so
 * its writes are recognised as an expected door transition and the scope always unwinds.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin
{
	@Inject(at = @At("HEAD"), method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;", cancellable = true)
	private void locks$guardUse(Level level, Player player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir)
	{
		BlockState self = (BlockState) (Object) this;
		if(DoorAdapterRegistry.adapterFor(self) == null)
			return;
		BlockPos pos = hit.getBlockPos();
		if(DoorGuard.consumeReentry(self, pos))
			return;
		DoorGuard.Verdict verdict = DoorGuard.onUse(self, level, player, pos, player.getItemInHand(hand));
		switch(verdict.kind())
		{
			case DENY -> cir.setReturnValue(DoorGuard.denied(level));
			case SCOPED ->
			{
				InteractionResult result;
				try(DoorOperationContext.Scope scope = DoorGuard.open(level, verdict))
				{
					DoorGuard.markReentry(self, pos);
					result = self.use(level, player, hand, hit);
				}
				finally
				{
					DoorGuard.clearReentry();
				}
				DoorGuard.afterOperation(level, verdict);
				cir.setReturnValue(result);
			}
			default -> {}
		}
	}

	@Inject(at = @At("HEAD"), method = "neighborChanged(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V", cancellable = true)
	private void locks$guardNeighborChanged(Level level, BlockPos pos, Block neighbor, BlockPos fromPos, boolean isMoving, CallbackInfo ci)
	{
		BlockState self = (BlockState) (Object) this;
		// The hottest path in the game: non-door blocks leave after one cached class lookup.
		if(level.isClientSide || DoorAdapterRegistry.adapterFor(self) == null || DoorGuard.consumeReentry(self, pos))
			return;
		DoorGuard.Verdict verdict = DoorGuard.onNeighborChanged(self, level, pos, neighbor);
		switch(verdict.kind())
		{
			// The whole update is refused, including its POWERED write; unlocking re-evaluates the door's power afresh.
			case DENY -> ci.cancel();
			case SCOPED ->
			{
				try(DoorOperationContext.Scope scope = DoorGuard.open(level, verdict))
				{
					DoorGuard.markReentry(self, pos);
					self.neighborChanged(level, pos, neighbor, fromPos, isMoving);
				}
				finally
				{
					DoorGuard.clearReentry();
				}
				DoorGuard.afterOperation(level, verdict);
				ci.cancel();
			}
			default -> {}
		}
	}

	@Inject(at = @At("HEAD"), method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V", cancellable = true)
	private void locks$guardTick(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci)
	{
		BlockState self = (BlockState) (Object) this;
		if(DoorAdapterRegistry.adapterFor(self) == null || DoorGuard.consumeReentry(self, pos))
			return;
		// A tick scheduled while the door was unlocked re-checks the lock as it is now, when it runs.
		if(DoorGuard.onTick(self, level, pos).kind() == DoorGuard.Kind.DENY)
			ci.cancel();
	}
}
