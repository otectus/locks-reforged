package melonslise.locks.common.storage;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

public class LocksSavedDataTest
{
	@Test
	void forgeCounterAndCombinationSaltSurviveNeoForgeSave()
	{
		CompoundTag forge = new CompoundTag();
		forge.putInt("LastId", 123456);
		forge.putLong("ComboSalt", -9182374512345L);
		LocksSavedData loaded = LocksSavedData.load(forge, RegistryAccess.EMPTY);
		assertEquals(123456, loaded.getLastId());
		assertEquals(-9182374512345L, loaded.getOrCreateComboSalt());
		assertEquals(forge, loaded.save(new CompoundTag(), RegistryAccess.EMPTY));
	}

	@Test
	void legacySaveGetsOnePersistentNonzeroSalt()
	{
		LocksSavedData loaded = LocksSavedData.load(new CompoundTag(), RegistryAccess.EMPTY);
		long salt = loaded.getOrCreateComboSalt();
		assertNotEquals(0L, salt);
		assertTrue(loaded.isDirty());
		assertEquals(salt, LocksSavedData.load(loaded.save(new CompoundTag(), RegistryAccess.EMPTY), RegistryAccess.EMPTY).getOrCreateComboSalt());
	}
}
