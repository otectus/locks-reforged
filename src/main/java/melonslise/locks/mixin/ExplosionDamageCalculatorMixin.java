package melonslise.locks.mixin;

import java.util.Optional;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.util.LocksPredicates;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Raises a locked block's blast resistance to the lock's own, never lowers it (doc §91).
 *
 * The lockable lookup and the Reinforced level both need a Level. 1.20.1 read Explosion#level through an access
 * transformer; 1.21.1 keeps that field private with no accessor, but the BlockGetter parameter IS the explosion's
 * level -- Explosion#explode is the only caller and passes this.level -- so the AT is gone and the reader is used
 * instead. Anything else that ever calls this with a non-Level reader simply gets vanilla resistance.
 */
@Mixin(ExplosionDamageCalculator.class)
public class ExplosionDamageCalculatorMixin
{
	@Inject(at = @At("RETURN"), method = "getBlockExplosionResistance(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)Ljava/util/Optional;", cancellable = true)
	private void getBlockExplosionResistance(Explosion ex, BlockGetter reader, BlockPos pos, BlockState state, FluidState fluid, CallbackInfoReturnable<Optional<Float>> cir)
	{
		if(!(reader instanceof Level world))
			return;
		cir.setReturnValue(cir.getReturnValue().map(r -> Math.max(r, LocksUtil.intersecting(world, pos).filter(LocksPredicates.LOCKED).findFirst().map(lkb -> {
			int base = LockItem.getResistance(lkb.stack);
			int reinforced = LocksServerConfig.ENABLE_REINFORCED.get() ? LocksEnchantments.getLevel(world, LocksEnchantments.REINFORCED, lkb.stack) : 0;
			return reinforced > 0 ? (int)(base * (1f + reinforced * 0.5f)) : base;
		}).orElse(0))));
	}
}
