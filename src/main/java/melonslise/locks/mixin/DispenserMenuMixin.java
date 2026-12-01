package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.service.ContainerViewGuard;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.DispenserMenu;

/**
 * The same view rule as {@link ChestMenuMixin} for the DispenserMenu screen: once the inventory it shows is locked against
 * its viewer, the view is invalid, so no further click moves items and an in-flight click is refused. A reset also
 * closes it explicitly ({@link ContainerViewGuard#closeViews}).
 */
@Mixin(DispenserMenu.class)
public abstract class DispenserMenuMixin implements ContainerViewGuard.View
{
	@Shadow
	@Final
	private Container dispenser;

	@Inject(at = @At("RETURN"), method = "stillValid(Lnet/minecraft/world/entity/player/Player;)Z", cancellable = true)
	private void locks$stillValid(Player player, CallbackInfoReturnable<Boolean> cir)
	{
		if(cir.getReturnValueZ() && ContainerViewGuard.isLockedAgainst(this.dispenser, player))
			cir.setReturnValue(false);
	}

	@Override
	public Container locks$viewedContainer()
	{
		return this.dispenser;
	}
}
