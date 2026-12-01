package melonslise.locks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.compat.create.CreateVaultLocks;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Create 0.5.1 / 6.0 {@code ItemVaultBlock#onWrenched}: a wrench on a vault's top or bottom splits it, on a side rotates
 * a member. Either would change a protected vault's footprint, so both are refused while any lock is attached to the
 * vault. (Dismantling with a sneaking wrench goes through a block-break event, which Locks refuses the same way.)
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.vault.ItemVaultBlock", remap = false)
public abstract class ItemVaultBlockMixin
{
	@Inject(method = "onWrenched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;", at = @At("HEAD"), cancellable = true, remap = false)
	private void locks$refuseLockedVault(BlockState state, UseOnContext context, CallbackInfoReturnable<InteractionResult> cir)
	{
		if(CreateVaultLocks.refuseStructureChange(context.getLevel(), context.getClickedPos(), context.getPlayer()))
			cir.setReturnValue(InteractionResult.FAIL);
	}
}
