package melonslise.locks.mixin.compat.door.doubledoors;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.door.DoorGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Serilum's Double Doors 7.x for NeoForge 1.21.1. {@code Util.processDoor} opens coupled trapdoors and fence gates by
 * writing their states directly, from clicks, villager AI and pressure plates alike; 7.4 writes coupled doors directly as
 * well, while 7.5 calls {@code DoorBlock#setOpen} for them, where the door setter guards check them. Each direct write is
 * checked here on its own target before it happens: an unlocked leaf still opens, a locked one stays shut and keeps its
 * state. The player Double Doors names (none for AI and plates) is validated like any other actor.
 */
@Pseudo
@Mixin(targets = "com.serilum.doubledoors_common_neoforge.util.Util", remap = false)
public abstract class DoubleDoorsUtilMixin
{
	private static final ThreadLocal<Player> LOCKS_ACTOR = new ThreadLocal<>();

	@Inject(method = "processDoor(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Ljava/lang/Boolean;)Z", at = @At("HEAD"), remap = false)
	private static void locks$rememberActor(Player player, Level level, BlockPos pos, BlockState state, Boolean isOpen, CallbackInfoReturnable<Boolean> cir)
	{
		LOCKS_ACTOR.set(player);
	}

	@Inject(method = "processDoor(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Ljava/lang/Boolean;)Z", at = @At("RETURN"), remap = false)
	private static void locks$forgetActor(Player player, Level level, BlockPos pos, BlockState state, Boolean isOpen, CallbackInfoReturnable<Boolean> cir)
	{
		LOCKS_ACTOR.remove();
	}

	@Redirect(method = "processDoor(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Ljava/lang/Boolean;)Z",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"), remap = false)
	private static boolean locks$guardWrite(Level level, BlockPos pos, BlockState next, int flags)
	{
		if(DoorGuard.denyCoupledWrite(level, pos, level.getBlockState(pos), next, LOCKS_ACTOR.get()))
			return false;
		return level.setBlock(pos, next, flags);
	}
}
