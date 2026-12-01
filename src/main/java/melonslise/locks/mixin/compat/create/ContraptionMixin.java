package melonslise.locks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.door.CreateMovementCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 0.5.1 / 6.0 {@code Contraption#movementAllowed}: every contraption (bearings, pistons, gantries, pulleys and
 * elevators, minecart assemblers, trains) asks this for each block before anything is captured or removed from the
 * world. Locks answers first and cannot be overridden by another mod's registered movement check: a locked block, a
 * door with a lock, a fixed (non-removable) lock, and every member of a vault carrying a lock stay where they are, and the
 * assembly fails with a message saying which block and why.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.Contraption", remap = false)
public abstract class ContraptionMixin
{
	@Inject(method = "movementAllowed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$refuseLockedBlocks(BlockState state, Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir)
	{
		if(CreateMovementCompat.refusesMovement(level, pos))
		{
			// Create's own assembly error carries the explanation to the player; plain refusal is the fallback.
			CreateMovementCompat.throwAssemblyRefusal(pos);
			cir.setReturnValue(false);
		}
	}
}
