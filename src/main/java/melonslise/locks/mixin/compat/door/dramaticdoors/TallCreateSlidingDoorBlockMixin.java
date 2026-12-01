package melonslise.locks.mixin.compat.door.dramaticdoors;

import javax.annotation.Nullable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.door.DoorGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Dramatic Doors' Create-style tall sliding doors replace the tall-door setter without calling it and open their
 * partner leaf from inside it, so the setter is guarded again here, with the partner planned as part of the request.
 */
@Pseudo
@Mixin(targets = "com.fizzware.dramaticdoors.neoforge.blocks.TallCreateSlidingDoorBlock", remap = false)
public abstract class TallCreateSlidingDoorBlockMixin
{
	@Inject(method = "setOpen(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardSetOpen(@Nullable Entity entity, Level level, BlockState state, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(DoorGuard.denySetOpen(level, state, pos, open, entity))
			ci.cancel();
	}
}
