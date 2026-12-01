package melonslise.locks.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.nbt.CompoundTag;

/**
 * Optional record provenance. Records saved before 1.8.0 have no origin and must read as unknown — never as
 * generated, which would let a structure respawn treat a player's lock as its own. Pure CompoundTag, no Bootstrap.
 */
public class LockOriginTest
{
	@Test
	void missingOriginIsLegacyUnknown()
	{
		assertEquals(LockOrigin.LEGACY_UNKNOWN, LockOrigin.fromNbt(new CompoundTag()));
	}

	@Test
	void everyOriginRoundTrips()
	{
		for(LockOrigin origin : LockOrigin.values())
		{
			CompoundTag nbt = new CompoundTag();
			LockOrigin.toNbt(nbt, origin);
			assertEquals(origin, LockOrigin.fromNbt(nbt), origin.name());
		}
	}

	@Test
	void unknownIsWrittenAsNoTagAtAll()
	{
		CompoundTag nbt = new CompoundTag();
		LockOrigin.toNbt(nbt, LockOrigin.LEGACY_UNKNOWN);
		assertFalse(nbt.contains(LockOrigin.KEY), "an old record round-trips without gaining a tag");
	}

	@Test
	void unrecognizedOrMistypedValuesAreUnknown()
	{
		CompoundTag future = new CompoundTag();
		future.putString(LockOrigin.KEY, "SOMETHING_NEWER");
		assertEquals(LockOrigin.LEGACY_UNKNOWN, LockOrigin.fromNbt(future));
		CompoundTag mistyped = new CompoundTag();
		mistyped.putInt(LockOrigin.KEY, 1);
		assertEquals(LockOrigin.LEGACY_UNKNOWN, LockOrigin.fromNbt(mistyped));
	}

	@Test
	void onlyGeneratedOriginsAreClaimedByAutomation()
	{
		assertTrue(LockOrigin.WORLDGEN.isAutomatic());
		assertTrue(LockOrigin.STRUCTURE_TEMPLATE.isAutomatic());
		assertFalse(LockOrigin.PLAYER.isAutomatic());
		assertFalse(LockOrigin.COMMAND.isAutomatic());
		assertFalse(LockOrigin.LEGACY_UNKNOWN.isAutomatic(), "a missing origin is not proof a record was generated");
	}
}
