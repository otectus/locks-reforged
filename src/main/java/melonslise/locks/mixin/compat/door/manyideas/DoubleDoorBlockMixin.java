package melonslise.locks.mixin.compat.door.manyideas;

import javax.annotation.Nullable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.door.DoorGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * ManyIdeas' small double doors ({@code DoubleDoorBlock}, a {@code DoorBlock}). Its setter calls the vanilla one for
 * its own leaf and then writes the neighbouring leaf directly, so it is guarded at its head with both leaves planned
 * together. Redstone-key mode changes are refused while a lock on the door is shut.
 */
@Pseudo
@Mixin(targets = "de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.DoubleDoorBlock", remap = false)
public abstract class DoubleDoorBlockMixin
{
	@Inject(method = { "setOpen(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V",
		"m_153165_(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V" },
		at = @At("HEAD"), cancellable = true, remap = false, require = 1)
	private void locks$guardSetOpen(@Nullable Entity entity, Level level, BlockState state, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(DoorGuard.denySetOpen(level, state, pos, open, entity))
			ci.cancel();
	}

	@Inject(method = "setBlockStateValue(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardMode(Level level, BlockState state, BlockPos pos, int stateIndex, Player player, CallbackInfo ci)
	{
		if(DoorGuard.denyModify(level, pos, player))
			ci.cancel();
	}
}
