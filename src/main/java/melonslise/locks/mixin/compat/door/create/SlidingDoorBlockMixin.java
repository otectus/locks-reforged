package melonslise.locks.mixin.compat.door.create;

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
 * Create 6.0's stationary sliding and folding doors. {@code SlidingDoorBlock} overrides {@code DoorBlock#setOpen}
 * without calling it, changes {@code open}/{@code visible} and opens its partner from inside; train stations and
 * elevators call it for world doors. The override is guarded here with the pair planned as one request; clicks and
 * redstone are guarded at the block-state dispatcher. Moving contraption doors are not supported: assembling a locked
 * door into a contraption is refused instead (see {@code CreateMovementCompat}).
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock", remap = false)
public abstract class SlidingDoorBlockMixin
{
	@Inject(method = { "setOpen(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V",
		"m_153165_(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V" },
		at = @At("HEAD"), cancellable = true, remap = false, require = 1)
	private void locks$guardSetOpen(@Nullable Entity entity, Level level, BlockState state, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(DoorGuard.denySetOpen(level, state, pos, open, entity))
			ci.cancel();
	}
}
