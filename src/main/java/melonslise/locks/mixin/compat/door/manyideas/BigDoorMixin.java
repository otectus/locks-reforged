package melonslise.locks.mixin.compat.door.manyideas;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.door.DoorGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * ManyIdeas big doors: switching the redstone-key mode ({@code opened_by}) rewrites every block of the door and its
 * pair. While any lock on the door is shut, that is refused ("unlock this door before changing it"), so a mode change
 * can never become a way around a lock. Opening itself is guarded at the block-state dispatcher.
 */
@Pseudo
@Mixin(targets = "de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.BigDoor", remap = false)
public abstract class BigDoorMixin
{
	@Inject(method = "setBlockStateValue(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardMode(Level level, BlockState state, BlockPos pos, int stateIndex, Player player, CallbackInfo ci)
	{
		if(DoorGuard.denyModify(level, pos, player))
			ci.cancel();
	}
}
