package melonslise.locks.common.recipe;

import com.google.gson.JsonObject;

import melonslise.locks.common.init.LocksRecipeSerializers;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;

/**
 * {@code locks:lock_smithing_transform}: vanilla's smithing transform for locks. Like vanilla it copies the base lock's
 * data onto the result, so the credential, name, enchantments and owner survive and existing keys still fit; then it
 * re-derives the tier's pin count ({@link LockUpgradePolicy}), which vanilla would carry over from the old tier.
 * Consumption is vanilla's: one template, one base and one addition per upgrade, no remainder.
 *
 * <p>Same JSON shape as {@code minecraft:smithing_transform}, and still a {@link SmithingTransformRecipe}, so the smithing
 * table and recipe viewers treat it like any other.
 */
public class LockUpgradeRecipe extends SmithingTransformRecipe
{
	private final Ingredient template, base, addition;
	private final ItemStack result;

	public LockUpgradeRecipe(ResourceLocation id, Ingredient template, Ingredient base, Ingredient addition, ItemStack result)
	{
		super(id, template, base, addition, result);
		this.template = template;
		this.base = base;
		this.addition = addition;
		this.result = result;
	}

	@Override
	public ItemStack assemble(Container container, RegistryAccess access)
	{
		ItemStack out = super.assemble(container, access);
		LockUpgradePolicy.rebake(out.getTag());
		return out;
	}

	@Override
	public RecipeSerializer<?> getSerializer()
	{
		return LocksRecipeSerializers.LOCK_UPGRADE.get();
	}

	public static class Serializer implements RecipeSerializer<LockUpgradeRecipe>
	{
		@Override
		public LockUpgradeRecipe fromJson(ResourceLocation id, JsonObject json)
		{
			Ingredient template = Ingredient.fromJson(GsonHelper.getNonNull(json, "template"));
			Ingredient base = Ingredient.fromJson(GsonHelper.getNonNull(json, "base"));
			Ingredient addition = Ingredient.fromJson(GsonHelper.getNonNull(json, "addition"));
			ItemStack result = ShapedRecipe.itemStackFromJson(GsonHelper.getAsJsonObject(json, "result"));
			return new LockUpgradeRecipe(id, template, base, addition, result);
		}

		@Override
		public LockUpgradeRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buf)
		{
			Ingredient template = Ingredient.fromNetwork(buf);
			Ingredient base = Ingredient.fromNetwork(buf);
			Ingredient addition = Ingredient.fromNetwork(buf);
			ItemStack result = buf.readItem();
			return new LockUpgradeRecipe(id, template, base, addition, result);
		}

		@Override
		public void toNetwork(FriendlyByteBuf buf, LockUpgradeRecipe recipe)
		{
			recipe.template.toNetwork(buf);
			recipe.base.toNetwork(buf);
			recipe.addition.toNetwork(buf);
			buf.writeItem(recipe.result);
		}
	}
}
