package melonslise.locks.common.key;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import melonslise.locks.common.key.Credential.Status;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The credential codec every key, ring, lock and record reads through. Reading must never write, malformed data must
 * never become a usable credential (least of all 0), and the two formats must never match each other.
 */
public class CredentialTest
{
	@Test
	void legacyIntegersReadExactlyIncludingZeroAndNegatives()
	{
		for(int value : new int[] { 0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE, 123456 })
		{
			CompoundTag tag = new CompoundTag();
			tag.putInt(Credential.KEY_LEGACY, value);
			Credential.Read read = Credential.read(tag);
			assertEquals(Status.VALID, read.status());
			assertEquals(new Credential.Legacy(value), read.credential());
		}
	}

	@Test
	void modernUuidRoundTrips()
	{
		UUID uuid = UUID.randomUUID();
		CompoundTag tag = new CompoundTag();
		Credential.write(tag, new Credential.Modern(uuid));
		assertEquals(new Credential.Modern(uuid), Credential.read(tag).credential());
		assertFalse(tag.contains(Credential.KEY_LEGACY), "a modern credential is never also written as an integer");
	}

	@Test
	void missingIsNotMalformed()
	{
		assertEquals(Status.MISSING, Credential.read(null).status());
		assertEquals(Status.MISSING, Credential.read(new CompoundTag()).status());
		CompoundTag unrelated = new CompoundTag();
		unrelated.putString("display", "foreign item data");
		assertEquals(Status.MISSING, Credential.read(unrelated).status());
	}

	@Test
	void wronglyTypedDataIsMalformedAndNeverCredentialZero()
	{
		CompoundTag string = new CompoundTag();
		string.putString(Credential.KEY_LEGACY, "0");
		CompoundTag asLong = new CompoundTag();
		asLong.putLong(Credential.KEY_LEGACY, 5L);
		CompoundTag list = new CompoundTag();
		list.put(Credential.KEY_LEGACY, new ListTag());
		CompoundTag shortArray = new CompoundTag();
		shortArray.putIntArray(Credential.KEY_MODERN, new int[] { 1, 2, 3 });
		CompoundTag longArray = new CompoundTag();
		longArray.putIntArray(Credential.KEY_MODERN, new int[] { 1, 2, 3, 4, 5 });
		CompoundTag modernAsString = new CompoundTag();
		modernAsString.put(Credential.KEY_MODERN, StringTag.valueOf(UUID.randomUUID().toString()));
		for(CompoundTag tag : new CompoundTag[] { string, asLong, list, shortArray, longArray, modernAsString })
		{
			Credential.Read read = Credential.read(tag);
			assertEquals(Status.MALFORMED, read.status(), tag.toString());
			assertNull(read.credential());
		}
	}

	@Test
	void aMalformedModernTagWinsOverAStrayLegacyInteger()
	{
		CompoundTag tag = new CompoundTag();
		tag.putInt(Credential.KEY_LEGACY, 7);
		tag.putIntArray(Credential.KEY_MODERN, new int[] { 9 });
		assertEquals(Status.MALFORMED, Credential.read(tag).status(), "a broken new credential must not fall back to an old one");
	}

	@Test
	void aWellFormedModernTagWinsOverAStrayLegacyInteger()
	{
		// An older build may add a random integer beside a 1.8.2 credential; the original stays authoritative.
		UUID uuid = UUID.randomUUID();
		CompoundTag tag = new CompoundTag();
		tag.putIntArray(Credential.KEY_MODERN, UUIDUtil.uuidToIntArray(uuid));
		tag.putInt(Credential.KEY_LEGACY, 99);
		assertEquals(new Credential.Modern(uuid), Credential.read(tag).credential());
	}

	@Test
	void formatsNeverMatchEachOther()
	{
		UUID uuid = new UUID(0L, 5L);
		assertNotEquals(new Credential.Legacy(5), new Credential.Modern(uuid));
		assertNotEquals(new Credential.Modern(uuid), new Credential.Legacy((int) uuid.getLeastSignificantBits()), "a UUID is never truncated into an integer");
		assertEquals(new Credential.Legacy(5), new Credential.Legacy(5));
	}

	@Test
	void writingOneFormatRemovesTheOther()
	{
		CompoundTag tag = new CompoundTag();
		Credential.write(tag, new Credential.Modern(UUID.randomUUID()));
		Credential.write(tag, new Credential.Legacy(3));
		assertFalse(tag.contains(Credential.KEY_MODERN));
		assertEquals(new Credential.Legacy(3), Credential.read(tag).credential());
	}

	@Test
	void networkRoundTripKeepsTheFormat()
	{
		Credential modern = new Credential.Modern(UUID.randomUUID()), legacy = new Credential.Legacy(-42);
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		Credential.toBuf(buf, modern);
		Credential.toBuf(buf, legacy);
		Credential.toBuf(buf, null);
		assertEquals(modern, Credential.fromBuf(buf));
		assertEquals(legacy, Credential.fromBuf(buf));
		assertNull(Credential.fromBuf(buf));
		FriendlyByteBuf bad = new FriendlyByteBuf(Unpooled.buffer());
		bad.writeByte(77);
		assertThrows(RuntimeException.class, () -> Credential.fromBuf(bad));
	}

	@Test
	void generatedCredentialsAreModernAndDistinct()
	{
		Set<Credential> seen = new HashSet<>();
		for(int i = 0; i < 1000; ++i)
		{
			Credential c = Credential.generate();
			assertTrue(c instanceof Credential.Modern);
			assertTrue(seen.add(c));
		}
	}

	@Test
	void displayIsShortAndNeverUsedForMatching()
	{
		assertEquals("12", new Credential.Legacy(12).display());
		assertEquals(8, new Credential.Modern(UUID.randomUUID()).display().length());
	}
}
