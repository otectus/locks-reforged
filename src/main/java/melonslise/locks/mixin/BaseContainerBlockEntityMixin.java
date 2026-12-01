package melonslise.locks.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.common.service.GuardedCapabilities;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

/**
 * Container item handlers and locks. A new lookup on a locked container finds no handler at all, as before; every handler
 * handed out is a {@link melonslise.locks.common.service.GuardedItemHandler} that re-checks the lock on each operation, so
 * one fetched while the container was unlocked stops working the moment it is locked. Subclasses that override the
 * lookup (chests, furnaces, brewing stands) wrap theirs in their own mixins, through the cache this adds.
 */
@Mixin(BaseContainerBlockEntity.class)
public class BaseContainerBlockEntityMixin implements GuardedCapabilities.Holder
{
	@Unique
	private Map<LazyOptional<?>, LazyOptional<?>> locks$guarded;

	@Inject(at = @At("HEAD"), method = "getCapability(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;", cancellable = true, remap = false)
	private void getCapability(Capability cap, Direction side, CallbackInfoReturnable<LazyOptional> cir)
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

	@Override
	public Map<LazyOptional<?>, LazyOptional<?>> locks$guardCache()
	{
		Map<LazyOptional<?>, LazyOptional<?>> cache = this.locks$guarded;
		if(cache == null)
			this.locks$guarded = cache = GuardedCapabilities.newCache();
		return cache;
	}
}
