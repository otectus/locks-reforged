package melonslise.locks.common.recipe;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import melonslise.locks.common.init.LocksRecipeSerializers;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;

/**
 * {@code locks:lock_smithing_transform}: vanilla's smithing transform for locks. Like vanilla it copies the base lock's
 * components onto the result, so the credential, name, enchantments and owner survive and existing keys still fit; then
 * it re-derives the tier's pin count ({@link LockUpgradePolicy}), which vanilla would carry over from the old tier.
 * Consumption is vanilla's: one template, one base and one addition per upgrade, no remainder.
 *
 * <p>Same JSON shape as {@code minecraft:smithing_transform}, and still a {@link SmithingTransformRecipe}, so the smithing
 * table and recipe viewers treat it like any other.
 */
public class LockUpgradeRecipe extends SmithingTransformRecipe
{
	// Vanilla keeps its own copies package-private; these back the serializer.
	private final Ingredient template, base, addition;
	private final ItemStack result;

	public LockUpgradeRecipe(Ingredient template, Ingredient base, Ingredient addition, ItemStack result)
	{
		super(template, base, addition, result);
		this.template = template;
		this.base = base;
		this.addition = addition;
		this.result = result;
	}

	@Override
	public ItemStack assemble(SmithingRecipeInput input, HolderLookup.Provider provider)
	{
		ItemStack out = super.assemble(input, provider);
		LockUpgradePolicy.rebake(out);
		return out;
	}

	@Override
	public RecipeSerializer<?> getSerializer()
	{
		return LocksRecipeSerializers.LOCK_UPGRADE.get();
	}

	public static class Serializer implements RecipeSerializer<LockUpgradeRecipe>
	{
		private static final MapCodec<LockUpgradeRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
				Ingredient.CODEC.fieldOf("template").forGetter(r -> r.template),
				Ingredient.CODEC.fieldOf("base").forGetter(r -> r.base),
				Ingredient.CODEC.fieldOf("addition").forGetter(r -> r.addition),
				ItemStack.STRICT_CODEC.fieldOf("result").forGetter(r -> r.result))
			.apply(instance, LockUpgradeRecipe::new));

		private static final StreamCodec<RegistryFriendlyByteBuf, LockUpgradeRecipe> STREAM_CODEC = StreamCodec.composite(
			Ingredient.CONTENTS_STREAM_CODEC, r -> r.template,
			Ingredient.CONTENTS_STREAM_CODEC, r -> r.base,
			Ingredient.CONTENTS_STREAM_CODEC, r -> r.addition,
			ItemStack.STREAM_CODEC, r -> r.result,
			LockUpgradeRecipe::new);

		@Override
		public MapCodec<LockUpgradeRecipe> codec()
		{
			return CODEC;
		}

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, LockUpgradeRecipe> streamCodec()
		{
			return STREAM_CODEC;
		}
	}
}
