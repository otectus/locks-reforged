package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import melonslise.locks.common.recipe.KeyPairing;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

/**
 * The server's crafting-grid evaluation, shared by the crafting table and the player's 2x2 grid (InventoryMenu calls the
 * same static method). Before the result is computed, a freshly created lock that is the source of a key pairing gets its
 * credential here, once, on the server. The key recipe itself then only reads, so its result and the source returned to
 * the grid always agree.
 */
@Mixin(CraftingMenu.class)
public abstract class CraftingMenuMixin
{
	@Inject(at = @At("HEAD"), method = "slotChangedCraftingGrid(Lnet/minecraft/world/inventory/AbstractContainerMenu;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/inventory/CraftingContainer;Lnet/minecraft/world/inventory/ResultContainer;Lnet/minecraft/world/item/crafting/RecipeHolder;)V")
	private static void locks$prepareKeySources(AbstractContainerMenu menu, Level level, Player player, CraftingContainer grid, ResultContainer result, RecipeHolder<CraftingRecipe> recipe, CallbackInfo ci)
	{
		if(!level.isClientSide)
			KeyPairing.prepareSources(grid.getContainerSize(), grid::getItem);
	}
}
