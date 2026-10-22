package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.enchantment.EnchantmentPolicy;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Refuses an anvil result that would newly add, or raise, a disabled Locks Reforged enchantment — whichever path
 * produced it (vanilla merging, creative mode, book on book, or another mod's anvil recipe). Checked as a
 * post-condition on the finished result, so repairs, renames and merges that merely keep an existing disabled
 * enchantment are allowed and keep its NBT. Runs after vanilla's own logic, so the lock-pick stack protection
 * (LockPickItem#isBookEnchantable) is unaffected.
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin
{
	@Shadow
	@Final
	private DataSlot cost;

	@Inject(at = @At("RETURN"), method = "createResult()V")
	private void locks$refuseDisabledEnchantments(CallbackInfo ci)
	{
		AnvilMenu menu = (AnvilMenu) (Object) this;
		Slot result = menu.getSlot(menu.getResultSlot());
		ItemStack output = result.getItem();
		if(output.isEmpty() || !EnchantmentPolicy.raisesDisabledEnchantment(menu.getSlot(0).getItem(), output))
			return;
		result.set(ItemStack.EMPTY);
		this.cost.set(0);
	}
}
