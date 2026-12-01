package melonslise.locks.mixin.compat.door.quark;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.door.DoorGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Quark 4.1's double-door opening (NeoForge 1.21.1). Its server message forwards a client-supplied position to
 * {@code openBlock}, which reads that block (loading its chunk if needed) and then calls {@code BlockState#useWithoutItem}
 * on the neighbouring leaf, where
 * Locks' dispatcher guard checks the neighbour's lock with the player as a validated actor. This hook adds the checks
 * the message path lacks, before anything is read: the sender is in that level, the clicked block is loaded (a remote
 * chunk is never loaded for it) and within interaction reach. Only applied while the level has locks loaded.
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.content.tweaks.module.DoubleDoorOpeningModule", remap = false)
public abstract class DoubleDoorOpeningModuleMixin
{
	@Inject(method = "openBlock(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$validateRequest(Level level, Player player, BlockPos pos, CallbackInfoReturnable<Boolean> cir)
	{
		if(DoorGuard.rejectRemoteRequest(level, player, pos))
			cir.setReturnValue(false);
	}
}
