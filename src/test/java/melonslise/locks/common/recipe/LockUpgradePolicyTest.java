package melonslise.locks.common.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.key.Credential;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

/**
 * A diamond lock smithed into netherite keeps everything that makes it the same lock (so its keys still fit) and drops
 * the pin count baked in by its old tier, which vanilla's component copy would otherwise carry over. Runs the recipe's
 * real assembly: the unit-test launch has the item registry, which is all a smithing transform needs.
 */
public class LockUpgradePolicyTest
{
	private static ItemStack upgrade(ItemStack base)
	{
		LockUpgradeRecipe recipe = new LockUpgradeRecipe(Ingredient.of(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE), Ingredient.of(LocksItems.DIAMOND_LOCK.get()),
			Ingredient.of(Items.NETHERITE_INGOT), new ItemStack(LocksItems.NETHERITE_LOCK.get()));
		return recipe.assemble(new SmithingRecipeInput(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE), base, new ItemStack(Items.NETHERITE_INGOT)), null);
	}

	@Test
	void keepsIdentityAndMetadataAndDropsTheBakedLength()
	{
		UUID owner = UUID.randomUUID();
		Credential credential = new Credential.Modern(UUID.randomUUID());
		ItemStack diamond = new ItemStack(LocksItems.DIAMOND_LOCK.get());
		LocksItemData.writeCredential(diamond, credential);
		LocksItemData.setLength(diamond, 11);
		LocksItemData.setOpen(diamond, true);
		LocksItemData.setOwner(diamond, owner);
		diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Vault Door"));

		ItemStack netherite = upgrade(diamond);

		assertEquals(LocksItems.NETHERITE_LOCK.get(), netherite.getItem());
		assertFalse(netherite.has(LocksDataComponents.LOCK_LENGTH.get()), "the new tier's own pin count applies");
		assertEquals(credential, LocksItemData.readCredential(netherite).credential(), "existing keys still fit");
		assertTrue(LocksItemData.isOpen(netherite));
		assertEquals(owner, LocksItemData.getOwner(netherite).orElseThrow());
		assertEquals("Vault Door", netherite.getHoverName().getString());
		assertEquals(1, netherite.getCount(), "one base in, one upgraded lock out");
	}

	@Test
	void legacyCredentialsSurviveToo()
	{
		ItemStack diamond = new ItemStack(LocksItems.DIAMOND_LOCK.get());
		LocksItemData.setLockId(diamond, -12345);
		LocksItemData.setLength(diamond, 11);
		ItemStack netherite = upgrade(diamond);
		assertEquals(new Credential.Legacy(-12345), LocksItemData.readCredential(netherite).credential());
		assertFalse(netherite.has(LocksDataComponents.LOCK_LENGTH.get()));
	}

	@Test
	void aLockWithoutDataIsLeftAlone()
	{
		LockUpgradePolicy.rebake(ItemStack.EMPTY);
		ItemStack plain = new ItemStack(LocksItems.NETHERITE_LOCK.get());
		LockUpgradePolicy.rebake(plain);
		assertTrue(plain.getComponentsPatch().isEmpty());
	}
}
