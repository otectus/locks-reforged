package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.service.ContainerViewGuard;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Denies the vanilla Container path over a locked position, which LockedContainerCapability cannot reach.
 *
 * NeoForge's capability hooks only half-cover the hopper. Extraction is fine without this: suckInItems calls
 * VanillaInventoryCodeHooks#extractHook first, and because the locked provider answers with a real (0-slot)
 * handler the hook returns Boolean.FALSE rather than null, so getSourceContainer is never reached. Insertion is
 * not: ejectItems calls insertHook, isFull() is vacuously true for a 0-slot handler, the hook returns false, and
 * ejectItems then falls through to getAttachedContainer and the plain Container interface. That fallback is what
 * this cancels. Container minecarts sitting on a locked position are covered here too; they have no block
 * capability at all.
 *
 * The 1.20.1 target was the (Level, double, double, double) overload, which no longer exists. Both remaining
 * overloads funnel into the private 6-arg one -- the public 2-arg getContainerAt(Level, BlockPos) delegates to
 * it, and getSourceContainer calls it directly -- so it is the single choke point.
 */
@Mixin(HopperBlockEntity.class)
public class HopperBlockEntityMixin
{
	@Inject(at = @At("HEAD"), method = "getContainerAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;DDD)Lnet/minecraft/world/Container;", cancellable = true)
	private static void getContainerAt(Level world, BlockPos pos, BlockState state, double x, double y, double z, CallbackInfoReturnable<Container> cir)
	{
		if(LocksUtil.locked(world, pos))
			cir.setReturnValue(null);
	}

	// A joined double chest is one inventory: a hopper at its open half must not reach the items of a locked other half.
	// (The capability path is covered by the guarded handler LockedContainerCapability hands out for the same chest.)
	@Inject(at = @At("RETURN"), method = "getContainerAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;DDD)Lnet/minecraft/world/Container;", cancellable = true)
	private static void locks$checkJoinedHalves(Level world, BlockPos pos, BlockState state, double x, double y, double z, CallbackInfoReturnable<Container> cir)
	{
		Container container = cir.getReturnValue();
		if(container != null && !world.isClientSide && ContainerViewGuard.isLockedForAutomation(container, world))
			cir.setReturnValue(null);
	}
}
