package melonslise.locks.mixin.compat.door.dramaticdoors;

import javax.annotation.Nullable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.door.DoorGuard;
import melonslise.locks.common.compat.door.DoorRequest;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Dramatic Doors short doors (one block) ({@code com.fizzware.dramaticdoors.neoforge.blocks.ShortDoorBlock}). They extend {@code Block}, not {@code DoorBlock}, and have their own
 * setter (used by AI), their own toggle helper and their own double-door helper, which writes the neighbouring leaf
 * directly when a coupling mod is installed. Each is guarded here; clicks and redstone are guarded earlier, at the
 * block-state dispatcher. These are the mod's own methods, so their names are not remapped. Verified against
 * Dramatic Doors 1.21.1-3.3.1 and 3.3.2 (NeoForge).
 */
@Pseudo
@Mixin(targets = "com.fizzware.dramaticdoors.neoforge.blocks.ShortDoorBlock", remap = false)
public abstract class ShortDoorBlockMixin
{
	@Inject(method = "setOpen(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardSetOpen(@Nullable Entity entity, Level level, BlockState state, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(DoorGuard.denySetOpen(level, state, pos, open, entity))
			ci.cancel();
	}

	@Inject(method = "toggleDoor(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$guardToggle(Level level, BlockPos pos, boolean open, CallbackInfo ci)
	{
		if(!open || level.isClientSide || !level.hasChunkAt(pos))
			return;
		if(DoorGuard.onHelper(level, level.getBlockState(pos), pos, DoorRequest.helper(true, null)).kind() == DoorGuard.Kind.DENY)
			ci.cancel();
	}

	@Inject(method = "tryOpenDoubleDoor(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"), cancellable = true, remap = false)
	private static void locks$guardCoupling(Level level, BlockState state, BlockPos pos, CallbackInfo ci)
	{
		if(DoorGuard.denyDramaticCoupling(level, state, pos, false))
			ci.cancel();
	}
}
