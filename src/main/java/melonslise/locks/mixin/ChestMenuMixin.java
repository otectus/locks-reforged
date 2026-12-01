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
import net.minecraft.world.inventory.ChestMenu;

/**
 * Makes a chest or barrel view invalid once the inventory it shows is locked against its viewer.
 *
 * <p>The server checks {@code stillValid} before applying every slot click and closes any invalid menu on the
 * player's next tick, through the normal close path that returns the carried cursor stack. So a lock applied after
 * the menu opened — by another player's key or by {@code /locks relock} — stops the view from moving any more items,
 * and a click packet that was already in flight is refused instead of slipping past the reset.
 *
 * <p>Narrow on purpose: only {@link ChestMenu} views whose container is a block entity or a joined double chest,
 * matched by the inventory's actual position, never by distance. The Awareness owner is exempt exactly as at the
 * block. Hopper, dispenser/dropper and shulker box menus get the same check from their own mixins; other menu types are
 * untouched. The explicit close in a reset covers the same views.
 */
@Mixin(ChestMenu.class)
public abstract class ChestMenuMixin
{
	@Shadow
	@Final
	private Container container;

	@Inject(at = @At("RETURN"), method = "stillValid(Lnet/minecraft/world/entity/player/Player;)Z", cancellable = true)
	private void locks$stillValid(Player player, CallbackInfoReturnable<Boolean> cir)
	{
		if(cir.getReturnValueZ() && ContainerViewGuard.isLockedAgainst(this.container, player))
			cir.setReturnValue(false);
	}
}
