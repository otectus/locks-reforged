package melonslise.locks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.create.CreateVaultLocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

/**
 * Create 0.5.1 / 6.0 {@code ItemVaultBlockEntity}: the controller builds one combined inventory for the whole vault and
 * wraps it in Create's {@code VersionedInventoryWrapper}, which every member then shares. Locks' guard goes in between,
 * so every consumer (funnels, chutes, arms, packagers, hatches, other mods) reaches the vault through it, and Create's
 * version tracking stays outermost and intact. Create's own saving, loading, comparator and rebuild code works on the
 * per-block inventories directly and is not affected.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity", remap = false)
public abstract class ItemVaultBlockEntityMixin
{
	@Shadow(remap = false)
	protected LazyOptional<IItemHandler> itemCapability;

	@Unique
	private CreateVaultLocks.VaultInventoryGuard locks$pendingGuard;

	@ModifyArg(method = "initCapability()V", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/VersionedInventoryWrapper;<init>(Lnet/minecraftforge/items/IItemHandlerModifiable;)V", remap = false), index = 0, remap = false)
	private IItemHandlerModifiable locks$guardInventory(IItemHandlerModifiable inventory)
	{
		CreateVaultLocks.VaultInventoryGuard guard = CreateVaultLocks.guard((BlockEntity) (Object) this, inventory);
		this.locks$pendingGuard = guard;
		return guard;
	}

	// The optional Create has just stored: invalidating it on any rebuild retires the guard inside it.
	@Inject(method = "initCapability()V", at = @At("TAIL"), remap = false)
	private void locks$attachGuard(CallbackInfo ci)
	{
		CreateVaultLocks.VaultInventoryGuard guard = this.locks$pendingGuard;
		if(guard != null)
		{
			guard.attach(this.itemCapability);
			this.locks$pendingGuard = null;
		}
	}
}
