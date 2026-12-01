package melonslise.locks.mixin.compat.create;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.compat.create.CreateCraftingCommit;
import melonslise.locks.common.compat.create.CreateCrafting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Create 0.5.1 / 6.0 {@code MechanicalCrafterBlockEntity#tick}, at the moment a crafter commits a craft. Create keeps
 * only item-level crafting remainders, so the source lock or key of a key pairing would be consumed. Around the recipe
 * evaluation a crafting commit is opened: a fresh lock in the grid gets its credential first (the same server-side
 * initialization the crafting table uses), the key recipe records the one source item to give back, and that item is added
 * to the crafter's output exactly once, next to the new key. Nothing changes for any other recipe.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity", remap = false)
public abstract class MechanicalCrafterBlockEntityMixin implements CreateCraftingCommit.Sink
{
	private static final String TRY_APPLY = "Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler;tryToApplyRecipe(Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler$GroupedItems;)Lnet/minecraft/world/item/ItemStack;";

	@Unique
	private ItemStack locks$pairingRemainder = ItemStack.EMPTY;

	@Inject(method = "tick()V", at = @At(value = "INVOKE", target = TRY_APPLY, remap = false), remap = false)
	private void locks$beginCommit(CallbackInfo ci)
	{
		BlockEntity self = (BlockEntity) (Object) this;
		this.locks$pairingRemainder = ItemStack.EMPTY;
		if(self.getLevel() == null || self.getLevel().isClientSide)
			return;
		CreateCrafting.prepareGrid(self);
		CreateCraftingCommit.begin(this);
	}

	@Inject(method = "tick()V", at = @At(value = "INVOKE", target = TRY_APPLY, shift = At.Shift.AFTER, remap = false), remap = false)
	private void locks$endCommit(CallbackInfo ci)
	{
		CreateCraftingCommit.end();
	}

	// The craft's remainder list, right where Create creates it (after the result was computed, before it is filled):
	// the source of a key pairing goes in once, beside any item-level remainders.
	@ModifyVariable(method = "tick()V", at = @At("STORE"), remap = false)
	private List<ItemStack> locks$addPairingRemainder(List<ItemStack> containers)
	{
		ItemStack remainder = this.locks$pairingRemainder;
		this.locks$pairingRemainder = ItemStack.EMPTY;
		if(!remainder.isEmpty())
			containers.add(remainder);
		return containers;
	}

	@Override
	public void acceptSourceRemainder(ItemStack remainder)
	{
		this.locks$pairingRemainder = remainder;
	}
}
