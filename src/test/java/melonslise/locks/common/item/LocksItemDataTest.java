package melonslise.locks.common.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * The one accessor layer over Locks' data components, and the one-way conversion of a 1.7.4 stack into them.
 *
 * A 1.20.1 lock or key carries its state as loose NBT keys that 1.21 files away under minecraft:custom_data. Every
 * accessor therefore reads the typed component first and the legacy key second, and migrateLegacy converts and
 * strips. The failure modes these guard against are both silent and permanent: a legacy key that outranked the
 * typed component would make a migrated lock revert on the next read, and a re-rolled id would orphan a lock from
 * every key already cut from it.
 */
public class LocksItemDataTest
{
	private static final UUID OWNER = UUID.fromString("0000dead-beef-4000-8000-00000000c0de");

	private static ItemStack legacyLock()
	{
		ItemStack stack = new ItemStack(LocksItems.IRON_LOCK.get());
		CompoundTag tag = new CompoundTag();
		tag.putInt(LocksItemData.KEY_ID, 42);
		tag.putBoolean(LocksItemData.KEY_OPEN, true);
		tag.putByte(LocksItemData.KEY_LENGTH, (byte) 5);
		tag.putUUID(LocksItemData.KEY_OWNER, OWNER);
		tag.putFloat(LocksItemData.KEY_STRENGTH, 0.75f);
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
		return stack;
	}

	private static CompoundTag customData(ItemStack stack)
	{
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null ? new CompoundTag() : data.copyTag();
	}

	// --- reading ---

	@Test
	void anUnmigratedStackStillAnswersOffItsLegacyKeys()
	{
		// This is what makes migration safe to defer: nothing needs the conversion to have happened first.
		ItemStack stack = legacyLock();
		assertEquals(42, LocksItemData.getLockId(stack).getAsInt());
		assertTrue(LocksItemData.isOpen(stack));
		assertEquals(5, LocksItemData.getLength(stack).getAsInt());
		assertEquals(OWNER, LocksItemData.getOwner(stack).orElseThrow());
		assertEquals(0.75d, LocksItemData.getLegacyPickStrength(stack).getAsDouble(), 1e-6d);
	}

	@Test
	void theTypedComponentOutranksTheLegacyKey()
	{
		// The order that matters: if the legacy key won, every write after a migration would read back stale.
		ItemStack stack = legacyLock();
		UUID other = UUID.nameUUIDFromBytes(new byte[] { 1 });
		LocksItemData.setLockId(stack, 7);
		LocksItemData.setOpen(stack, false);
		LocksItemData.setLength(stack, 3);
		LocksItemData.setOwner(stack, other);

		assertEquals(7, LocksItemData.getLockId(stack).getAsInt());
		assertFalse(LocksItemData.isOpen(stack));
		assertEquals(3, LocksItemData.getLength(stack).getAsInt());
		assertEquals(other, LocksItemData.getOwner(stack).orElseThrow());
	}

	@Test
	void aStackWithNeitherReadsAsAbsentRatherThanZero()
	{
		ItemStack stack = new ItemStack(LocksItems.KEY.get());
		assertTrue(LocksItemData.getLockId(stack).isEmpty());
		assertTrue(LocksItemData.getLength(stack).isEmpty());
		assertTrue(LocksItemData.getOwner(stack).isEmpty());
		assertTrue(LocksItemData.getLegacyPickStrength(stack).isEmpty());
		assertFalse(LocksItemData.isOpen(stack));
	}

	// --- migration ---

	@Test
	void migrateLegacyCopiesEveryKeyIntoItsComponent()
	{
		ItemStack stack = legacyLock();
		LocksItemData.migrateLegacy(stack);

		assertEquals(42, stack.get(LocksDataComponents.LOCK_ID.get()));
		assertEquals(Boolean.TRUE, stack.get(LocksDataComponents.OPEN.get()));
		assertEquals(5, stack.get(LocksDataComponents.LOCK_LENGTH.get()));
		assertEquals(OWNER, stack.get(LocksDataComponents.OWNER.get()));
		assertEquals(0.75f, stack.get(LocksDataComponents.LEGACY_PICK_STRENGTH.get()), 1e-6f);
	}

	@Test
	void migrateLegacyStripsTheKeysItConverted()
	{
		// Leaving them behind would double the state, and the stack would never stop looking like a 1.20.1
		// stack to the migration path.
		ItemStack stack = legacyLock();
		LocksItemData.migrateLegacy(stack);

		CompoundTag left = customData(stack);
		assertFalse(left.contains(LocksItemData.KEY_ID));
		assertFalse(left.contains(LocksItemData.KEY_OPEN));
		assertFalse(left.contains(LocksItemData.KEY_LENGTH));
		assertFalse(left.contains(LocksItemData.KEY_OWNER));
		assertFalse(left.contains(LocksItemData.KEY_STRENGTH));
	}

	@Test
	void migrateLegacyLeavesForeignKeysAlone()
	{
		// custom_data is shared ground; another mod's key in the same compound is not ours to delete.
		ItemStack stack = legacyLock();
		CompoundTag tag = customData(stack);
		tag.putString("SomeOtherMod", "keep me");
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

		LocksItemData.migrateLegacy(stack);
		assertEquals("keep me", customData(stack).getString("SomeOtherMod"));
	}

	@Test
	void migrateLegacyNeverOverwritesAComponentThatIsAlreadySet()
	{
		// A stack half-migrated by an earlier pass must not be pulled back to its legacy values.
		ItemStack stack = legacyLock();
		LocksItemData.setLockId(stack, 7);
		LocksItemData.migrateLegacy(stack);
		assertEquals(7, LocksItemData.getLockId(stack).getAsInt());
	}

	@Test
	void migrateLegacyIsIdempotent()
	{
		ItemStack stack = legacyLock();
		LocksItemData.migrateLegacy(stack);
		ItemStack once = stack.copy();
		LocksItemData.migrateLegacy(stack);
		LocksItemData.migrateLegacy(stack);

		assertTrue(ItemStack.matches(once, stack), "a second pass must be a no-op");
		assertEquals(42, LocksItemData.getLockId(stack).getAsInt());
	}

	@Test
	void migrateLegacyIgnoresAStackThatNeverHadLegacyNbt()
	{
		ItemStack stack = new ItemStack(LocksItems.KEY.get());
		LocksItemData.setLockId(stack, 11);
		LocksItemData.migrateLegacy(stack);
		assertEquals(11, LocksItemData.getLockId(stack).getAsInt());
		assertFalse(stack.has(DataComponents.CUSTOM_DATA));
	}

	// --- credentials ---

	@Test
	void initializingALockNeverReplacesACredentialItAlreadyHas()
	{
		ItemStack typed = new ItemStack(LocksItems.IRON_LOCK.get());
		LocksItemData.setLockId(typed, 7);
		assertEquals(new Credential.Legacy(7), KeyCredentials.initializeLock(typed).orElseThrow());
		assertEquals(new Credential.Legacy(7), KeyCredentials.initializeLock(typed).orElseThrow());

		// Including while the credential is still only in the legacy NBT.
		ItemStack legacy = legacyLock();
		assertEquals(new Credential.Legacy(42), KeyCredentials.initializeLock(legacy).orElseThrow());
	}

	@Test
	void aFreshLockGetsOneModernCredentialAndKeepsIt()
	{
		ItemStack stack = new ItemStack(LocksItems.IRON_LOCK.get());
		Credential rolled = KeyCredentials.initializeLock(stack).orElseThrow();
		assertTrue(rolled instanceof Credential.Modern, "new locks get a 128-bit credential");
		assertEquals(rolled, KeyCredentials.initializeLock(stack).orElseThrow());
		assertEquals(((Credential.Modern) rolled).value(), stack.get(LocksDataComponents.CREDENTIAL.get()));
		assertFalse(stack.has(LocksDataComponents.LOCK_ID.get()), "a stack carries one credential format only");
	}

	@Test
	void readingNeverPairsAKey()
	{
		// An unpaired key is inert: no read, ring scan or initialization path may give it a credential.
		ItemStack key = new ItemStack(LocksItems.KEY.get());
		assertEquals(Credential.Status.MISSING, KeyCredentials.read(key).status());
		assertTrue(KeyCredentials.initializeLock(key).isEmpty());
		assertTrue(KeyCredentials.keyCredential(key).isEmpty());
		assertTrue(key.getComponentsPatch().isEmpty());
		assertTrue(KeyCredentials.initializeLock(ItemStack.EMPTY).isEmpty());
	}

	@Test
	void writingOneFormatRemovesTheOther()
	{
		ItemStack stack = new ItemStack(LocksItems.KEY.get());
		LocksItemData.setLockId(stack, 9);
		Credential modern = new Credential.Modern(UUID.nameUUIDFromBytes(new byte[] { 9 }));
		LocksItemData.writeCredential(stack, modern);
		assertEquals(modern, LocksItemData.readCredential(stack).credential());
		assertFalse(stack.has(LocksDataComponents.LOCK_ID.get()));
		LocksItemData.writeCredential(stack, new Credential.Legacy(9));
		assertFalse(stack.has(LocksDataComponents.CREDENTIAL.get()));
		assertTrue(LocksItemData.getLockId(stack).isPresent());
	}

	@Test
	void aMalformedLegacyCredentialIsKeptAndNeverReplaced()
	{
		ItemStack lock = new ItemStack(LocksItems.IRON_LOCK.get());
		CompoundTag legacy = new CompoundTag();
		legacy.putString(LocksItemData.KEY_ID, "not-an-id");
		lock.set(DataComponents.CUSTOM_DATA, CustomData.of(legacy));
		LocksItemData.migrateLegacy(lock);
		assertEquals(Credential.Status.MALFORMED, KeyCredentials.read(lock).status());
		assertTrue(KeyCredentials.initializeLock(lock).isEmpty(), "a malformed credential is not permission to invent one");
		assertTrue(customData(lock).contains(LocksItemData.KEY_ID));
	}

	@Test
	void aForgeModernCredentialMigratesToItsComponent()
	{
		// Forge 1.8.2 stores new credentials as a 4-int "Credential" array; a stray older "Id" beside it is dropped.
		UUID uuid = UUID.nameUUIDFromBytes(new byte[] { 42 });
		ItemStack lock = new ItemStack(LocksItems.IRON_LOCK.get());
		CompoundTag legacy = new CompoundTag();
		legacy.putIntArray(Credential.KEY_MODERN, UUIDUtil.uuidToIntArray(uuid));
		legacy.putInt(LocksItemData.KEY_ID, 5);
		lock.set(DataComponents.CUSTOM_DATA, CustomData.of(legacy));
		assertEquals(new Credential.Modern(uuid), KeyCredentials.read(lock).credential(), "readable before migration");
		LocksItemData.migrateLegacy(lock);
		assertEquals(uuid, lock.get(LocksDataComponents.CREDENTIAL.get()));
		assertFalse(lock.has(LocksDataComponents.LOCK_ID.get()));
		assertFalse(customData(lock).contains(Credential.KEY_MODERN));
		assertFalse(customData(lock).contains(LocksItemData.KEY_ID));
	}

	// --- baked length ---

	@Test
	void getOrSetLengthBakesTheFallbackOnceAndThenLeavesItAlone()
	{
		ItemStack stack = new ItemStack(LocksItems.IRON_LOCK.get());
		assertEquals(5, LocksItemData.getOrSetLength(stack, 5));
		assertEquals(5, LocksItemData.getOrSetLength(stack, 9), "a baked length outranks a later registry default");
	}
	@org.junit.jupiter.api.Test
	void wrongTypedLegacyCredentialNeverBecomesZero()
	{
		ItemStack stack = new ItemStack(melonslise.locks.common.init.LocksItems.KEY.get());
		net.minecraft.nbt.CompoundTag legacy = new net.minecraft.nbt.CompoundTag();
		legacy.putString("Id", "not-an-id");
		stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(legacy));
		org.junit.jupiter.api.Assertions.assertTrue(LocksItemData.getLockId(stack).isEmpty());
		LocksItemData.migrateLegacy(stack);
		org.junit.jupiter.api.Assertions.assertTrue(LocksItemData.getLockId(stack).isEmpty());
	}
}
