package melonslise.locks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.create.CreateVaultLocks;
import melonslise.locks.common.compat.create.CreateVaults;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Create 6.0 {@code ItemVaultBlockEntity}: the controller builds one combined inventory for the whole vault and wraps it in
 * Create's {@code VersionedInventoryWrapper}, which every member then shares through its capability holder. Locks' guard
 * goes in between, so every consumer (funnels, chutes, arms, packagers, hatches, other mods) reaches the vault through
 * it, and Create's version tracking stays outermost and intact. Create's own saving, loading, comparator and rebuild code
 * works on the per-block inventories directly and is not affected.
 *
 * <p>The holder's type is Create's own ({@code ICapabilityProvider}), so it is read through {@link CreateVaults} rather
 * than shadowed: no Create type appears in Locks' bytecode.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity", remap = false)
public abstract class ItemVaultBlockEntityMixin
{
	@Unique
	private CreateVaultLocks.VaultInventoryGuard locks$pendingGuard;

	@ModifyArg(method = "initCapability()V", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/VersionedInventoryWrapper;<init>(Lnet/neoforged/neoforge/items/IItemHandlerModifiable;)V", remap = false), index = 0, remap = false)
	private IItemHandlerModifiable locks$guardInventory(IItemHandlerModifiable inventory)
	{
		CreateVaultLocks.VaultInventoryGuard guard = CreateVaultLocks.guard((BlockEntity) (Object) this, inventory);
		this.locks$pendingGuard = guard;
		return guard;
	}

	// The holder Create has just stored: when a rebuild replaces it, the guard inside it retires.
	@Inject(method = "initCapability()V", at = @At("TAIL"), remap = false)
	private void locks$attachGuard(CallbackInfo ci)
	{
		CreateVaultLocks.VaultInventoryGuard guard = this.locks$pendingGuard;
		if(guard != null)
		{
			guard.attach(CreateVaults.capabilityHolder((BlockEntity) (Object) this));
			this.locks$pendingGuard = null;
		}
	}
}
