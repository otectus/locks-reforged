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
 * Macaw's Doors 1.1.5 garage doors and portcullises. The click and redstone paths are guarded at the block-state
 * dispatcher before {@code useItemOn} or {@code neighborChanged} plays a sound or writes; this is the lower-level backstop on
 * the private {@code toggleDoor} itself, for anything that calls it directly. The native recursion of an operation
 * that was already authorized passes through; anything else is planned and checked on its own. Also exposes the
 * toggle so Locks can close a bound door through the door's own code.
 */
@Pseudo
@Mixin(targets = "com.mcwdoors.kikoz.objects.GarageDoor", remap = false)
public abstract class RetractingGarageDoorMixin implements MacawGarageAccess.Retracting
{
	@Shadow(remap = false)
	private void toggleDoor(Level level, BlockPos pos, boolean open, Direction facing) {}

	@Override
	public void locks$toggleDoor(Level level, BlockPos pos, boolean open, Direction facing)
	{
		this.toggleDoor(level, pos, open, facing);
	}

	@Inject(method = "toggleDoor(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ZLnet/minecraft/core/Direction;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardToggle(Level level, BlockPos pos, boolean open, Direction facing, CallbackInfo ci)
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
					this.toggleDoor(level, pos, open, facing);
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
}
