package melonslise.locks.mixin.compat.door.mcwdoors;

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
 * Macaw's Doors Japanese, shoji, sliding-glass and (through inheritance) stable doors. In 1.1.5 {@code JapaneseDoors}
 * overrides {@code DoorBlock#setOpen} without calling the base method, so the vanilla door guard never sees AI or other
 * mods opening them; this guards the override itself. The method overrides a Minecraft method, so it is targeted by
 * both its development and its production name. 1.1.2 has no override and needs no hook (the plugin records why).
 */
@Pseudo
@Mixin(targets = "com.mcwdoors.kikoz.objects.JapaneseDoors", remap = false)
public abstract class JapaneseDoorsMixin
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
