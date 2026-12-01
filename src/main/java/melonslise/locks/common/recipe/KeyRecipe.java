package melonslise.locks.common.recipe;

import java.util.Optional;

import melonslise.locks.common.compat.create.CreateCrafting;
import melonslise.locks.common.compat.create.CreateCraftingCommit;
import melonslise.locks.common.init.LocksRecipeSerializers;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * {@code locks:crafting_key}: a Key Blank plus an unplaced lock or a paired key makes one new key with the source's
 * credential. One blank is consumed; exactly one source item goes back to the grid with all its data.
 *
 * <p>Every method only reads the grid and works from the same {@link KeyPairing.Plan}, so a recipe preview, a repeated
 * evaluation or an executor that asks for the remainder before the result can never make the two disagree, and nothing
 * here writes to an input stack.
 */
public class KeyRecipe extends CustomRecipe
{
	public KeyRecipe(ResourceLocation id, CraftingBookCategory category)
	{
		super(id, category);
	}

	@Override
	public RecipeSerializer<?> getSerializer()
	{
		return LocksRecipeSerializers.KEY.get();
	}

	@Override
	public boolean matches(CraftingContainer inv, Level world)
	{
		// A mechanical crafter without Locks' crafter hook would consume the source: no match there, nothing consumed.
		return !CreateCrafting.refusesPairing(inv) && KeyPairing.matches(inv);
	}

	@Override
	public ItemStack assemble(CraftingContainer inv, RegistryAccess registryAccess)
	{
		Optional<KeyPairing.Plan> plan = KeyPairing.plan(inv);
		if(plan.isEmpty())
			return ItemStack.EMPTY;
		// Create's mechanical crafter collects only item-level remainders, so it would consume the source. When this
		// assembly is the crafter's commit, hand it the source back through the crafting commit instead.
		CreateCraftingCommit.recordPairing(KeyPairing.sourceRemainder(inv, plan.get()));
		return KeyPairing.result(plan.get());
	}

	// The source lock or key goes back to its slot with all its NBT, enchantments, custom name and owner data: exactly
	// one of it, since the crafting executor already keeps whatever the slot held beyond the one item it consumes. Only the
	// blank is used up, one per craft, so shift-crafting a stack of blanks yields one key each.
	@Override
	public NonNullList<ItemStack> getRemainingItems(CraftingContainer inv)
	{
		NonNullList<ItemStack> list = NonNullList.withSize(inv.getContainerSize(), ItemStack.EMPTY);
		KeyPairing.plan(inv).ifPresent(plan -> list.set(plan.sourceSlot(), KeyPairing.sourceRemainder(inv, plan)));
		return list;
	}

	@Override
	public boolean canCraftInDimensions(int x, int y)
	{
		// Two occupied slots is all this needs, so it fits the 2x2 inventory grid as well as a table.
		// (Nothing in vanilla actually consults this for a CustomRecipe, which is always isSpecial and so
		// never reaches the recipe book — but the honest bound belongs here anyway.)
		return x * y >= 2;
	}
}
