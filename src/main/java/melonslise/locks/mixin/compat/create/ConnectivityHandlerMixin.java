package melonslise.locks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.create.CreateVaultLocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * Create 0.5.1 / 6.0 {@code ConnectivityHandler}: while {@code formMulti} merges vaults (a vault was placed, or a split
 * vault re-forms), every vault member that carries a lock is invisible to its search. A new vault next to a locked one
 * therefore stays a separate vault instead of extending the locked inventory, and a locked vault is never absorbed into a
 * bigger one. Vaults without a lock, tanks and every other use of the handler behave exactly as before.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.api.connectivity.ConnectivityHandler", remap = false)
public abstract class ConnectivityHandlerMixin
{
	@Inject(method = "formMulti(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", at = @At("HEAD"), remap = false)
	private static void locks$enterFormation(BlockEntity be, CallbackInfo ci)
	{
		CreateVaultLocks.enterFormation();
	}

	@Inject(method = "formMulti(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", at = @At("RETURN"), remap = false)
	private static void locks$exitFormation(BlockEntity be, CallbackInfo ci)
	{
		CreateVaultLocks.exitFormation();
	}

	@Inject(method = "partAt(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;", at = @At("RETURN"), cancellable = true, remap = false)
	private static void locks$hideLockedVaults(BlockEntityType<?> type, BlockGetter level, BlockPos pos, CallbackInfoReturnable<BlockEntity> cir)
	{
		if(CreateVaultLocks.formationHides(cir.getReturnValue()))
			cir.setReturnValue(null);
	}
}
