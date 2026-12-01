package melonslise.locks.common.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.key.Credential;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * A diamond lock smithed into netherite keeps everything that makes it the same lock (so its keys still fit) and drops
 * the pin count baked in by its old tier, which vanilla's NBT copy would otherwise carry over.
 */
public class LockUpgradePolicyTest
{
	@Test
	void keepsIdentityAndMetadataAndDropsTheBakedLength()
	{
		UUID owner = UUID.randomUUID();
		Credential credential = new Credential.Modern(UUID.randomUUID());
		CompoundTag tag = new CompoundTag();
		Credential.write(tag, credential);
		tag.putByte("Length", (byte) 11);
		tag.putBoolean("Open", true);
		tag.putUUID("Owner", owner);
		CompoundTag display = new CompoundTag();
		display.putString("Name", "{\"text\":\"Vault Door\"}");
		tag.put("display", display);
		ListTag enchantments = new ListTag();
		CompoundTag ench = new CompoundTag();
		ench.putString("id", "locks:sturdy");
		ench.putShort("lvl", (short) 2);
		enchantments.add(ench);
		tag.put("Enchantments", enchantments);

		LockUpgradePolicy.rebake(tag);

		assertFalse(tag.contains("Length"), "the new tier's own pin count applies");
		assertEquals(credential, Credential.read(tag).credential(), "existing keys still fit");
		assertTrue(tag.getBoolean("Open"));
		assertEquals(owner, tag.getUUID("Owner"));
		assertEquals("{\"text\":\"Vault Door\"}", tag.getCompound("display").getString("Name"));
		assertEquals(1, tag.getList("Enchantments", 10).size());
	}

	@Test
	void legacyCredentialsSurviveToo()
	{
		CompoundTag tag = new CompoundTag();
		tag.putInt("Id", -12345);
		tag.putByte("Length", (byte) 11);
		LockUpgradePolicy.rebake(tag);
		assertEquals(new Credential.Legacy(-12345), Credential.read(tag).credential());
	}

	@Test
	void aLockWithoutDataIsLeftAlone()
	{
		LockUpgradePolicy.rebake(null);
		CompoundTag empty = new CompoundTag();
		LockUpgradePolicy.rebake(empty);
		assertTrue(empty.isEmpty());
	}
}
