package melonslise.locks.mixin.compat.door.mcwdoors;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.door.DoorGuard;
import melonslise.locks.common.compat.door.DoorOperationContext;
import melonslise.locks.common.compat.door.DoorRequest;
import melonslise.locks.common.compat.door.adapter.MacawGarageAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Macaw's Doors 1.1.2 persistent-panel garage doors. Backstops on the private diagonal-capable {@code garageDoor}
 * recursion and on the public single-panel {@code openDoor}, which external code may call directly; the click and
 * redstone paths are guarded earlier, at the block-state dispatcher. Also exposes the recursion so Locks can close a
 * bound door through the door's own code.
 */
@Pseudo
@Mixin(targets = "com.mcwdoors.kikoz.objects.GarageDoor", remap = false)
public abstract class PersistentGarageDoorMixin implements MacawGarageAccess.Persistent
{
	@Shadow(remap = false)
	private void garageDoor(Level level, BlockPos pos, boolean open, Direction facing) {}

	@Override
	public void locks$garageDoor(Level level, BlockPos pos, boolean open, Direction facing)
	{
		this.garageDoor(level, pos, open, facing);
	}

	@Inject(method = "garageDoor(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ZLnet/minecraft/core/Direction;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardGarageDoor(Level level, BlockPos pos, boolean open, Direction facing, CallbackInfo ci)
	{
		if(DoorGuard.consumeReentry(this, pos) || level.isClientSide || !level.hasChunkAt(pos))
			return;
		BlockState state = level.getBlockState(pos);
		if(state.getBlock() != (Object) this)
			return;
		DoorGuard.Verdict verdict = DoorGuard.onHelper(level, state, pos, DoorRequest.helper(open, facing));
		switch(verdict.kind())
		{
			case DENY -> ci.cancel();
			case SCOPED ->
			{
				try(DoorOperationContext.Scope scope = DoorGuard.open(level, verdict))
				{
					DoorGuard.markReentry(this, pos);
					this.garageDoor(level, pos, open, facing);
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

	@Inject(method = "openDoor(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardOpenDoor(Level level, BlockState state, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(!open || level.isClientSide || !level.hasChunkAt(pos))
			return;
		BlockState current = level.getBlockState(pos);
		if(current.getBlock() != (Object) this)
			return;
		if(DoorGuard.onHelper(level, current, pos, DoorRequest.helper(true, null)).kind() == DoorGuard.Kind.DENY)
			ci.cancel();
	}
}
