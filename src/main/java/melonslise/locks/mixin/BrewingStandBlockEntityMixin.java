package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.service.GuardedCapabilities;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;

/**
 * Brewing stands answer sided item-handler lookups themselves, before the base container's lookup that Locks guards. The
 * same rules apply here: no handler while locked, and a guarded handler otherwise.
 */
@Mixin(BrewingStandBlockEntity.class)
public class BrewingStandBlockEntityMixin
{
	@Inject(at = @At("HEAD"), method = "getCapability(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;", cancellable = true, remap = false)
	private void locks$vetoLocked(Capability cap, Direction side, CallbackInfoReturnable<LazyOptional> cir)
	{
		BlockEntity te = (BlockEntity) (Object) this;
		if(!te.isRemoved() && cap == ForgeCapabilities.ITEM_HANDLER && te.hasLevel() && LocksUtil.locked(te.getLevel(), te.getBlockPos()))
			cir.setReturnValue(LazyOptional.empty());
	}

	@Inject(at = @At("RETURN"), method = "getCapability(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;", cancellable = true, remap = false)
	private void locks$guardHandler(Capability cap, Direction side, CallbackInfoReturnable<LazyOptional> cir)
	{
		if(cap == ForgeCapabilities.ITEM_HANDLER)
			cir.setReturnValue(GuardedCapabilities.guard((BlockEntity) (Object) this, cir.getReturnValue()));
	}
}
