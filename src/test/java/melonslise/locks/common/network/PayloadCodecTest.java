package melonslise.locks.common.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import melonslise.locks.common.key.Credential;
import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.network.toclient.AddLockablePayload;
import melonslise.locks.common.network.toclient.AddLockableToChunkPayload;
import melonslise.locks.common.network.toclient.RemoveLockablePayload;
import melonslise.locks.common.network.toclient.TryPinResultPayload;
import melonslise.locks.common.network.toclient.UpdateLockablePayload;
import melonslise.locks.common.network.toserver.TryPinPayload;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * Wire round-trips for every payload the mod sends. On 1.21 a payload is a record plus a StreamCodec, and the
 * composite codecs read their fields back in declaration order -- a field written in one order and read in another
 * still decodes, just into the wrong values, which shows up as a lock at the wrong position rather than as an
 * exception. Round-tripping is the only cheap way to catch that.
 *
 * The payloads carrying an ItemStack need a real RegistryAccess to resolve the item id against; the rest are happy
 * with EMPTY, and are exercised that way deliberately, since that is the weaker environment.
 */
public class PayloadCodecTest
{
	private static final RegistryAccess REGISTRIES = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

	private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value, RegistryAccess registries)
	{
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
		codec.encode(buf, value);
		T decoded = codec.decode(buf);
		assertFalse(buf.isReadable(), "the codec must consume exactly what it wrote");
		return decoded;
	}

	private static Lockable lockable(int id)
	{
		ItemStack stack = new ItemStack(LocksItems.IRON_LOCK.get());
		LocksItemData.setLockId(stack, id);
		return new Lockable(new Cuboid6i(1, -60, 2, 2, -59, 4), Lock.generate(new Credential.Legacy(id), 5, true, new java.util.Random(123)), Transform.NORTH_MID, stack, id);
	}

	// --- payloads that need no registries ---

	@Test
	void tryPinRoundTrips()
	{
		for(byte pin = -1; pin < 8; ++pin)
			assertEquals(pin, roundTrip(TryPinPayload.STREAM_CODEC, new TryPinPayload(12, 42, pin), RegistryAccess.EMPTY).pin());
	}

	@Test
	void tryPinResultRoundTripsEveryCombination()
	{
		// Two booleans in a row is exactly the shape a swapped field order would hide in.
		for(boolean correct : new boolean[] { false, true })
			for(boolean reset : new boolean[] { false, true })
			{
				TryPinResultPayload out = roundTrip(TryPinResultPayload.STREAM_CODEC, new TryPinResultPayload(12, 42, 3, 4, correct, reset, true), RegistryAccess.EMPTY);
				assertEquals(12, out.containerId());
				assertEquals(42, out.sequence());
				assertEquals(3, out.pin());
				assertEquals(4, out.progress());
				assertTrue(out.terminal());
				assertEquals(correct, out.correct());
				assertEquals(reset, out.reset());
			}
	}

	@Test
	void removeLockableRoundTrips()
	{
		assertEquals(1001, roundTrip(RemoveLockablePayload.STREAM_CODEC, new RemoveLockablePayload(1001), RegistryAccess.EMPTY).id());
		assertEquals(Integer.MIN_VALUE, roundTrip(RemoveLockablePayload.STREAM_CODEC, new RemoveLockablePayload(Integer.MIN_VALUE), RegistryAccess.EMPTY).id());
	}

	@Test
	void updateLockableRoundTrips()
	{
		UpdateLockablePayload out = roundTrip(UpdateLockablePayload.STREAM_CODEC, new UpdateLockablePayload(1001, true, false), RegistryAccess.EMPTY);
		assertEquals(1001, out.id());
		assertTrue(out.locked());
		assertFalse(out.removable(), "a fixed lock's policy reaches the client");
		UpdateLockablePayload open = roundTrip(UpdateLockablePayload.STREAM_CODEC, new UpdateLockablePayload(1001, false, true), RegistryAccess.EMPTY);
		assertFalse(open.locked());
		assertTrue(open.removable());
	}

	// --- payloads carrying a lockable, and so an ItemStack ---

	@Test
	void addLockableRoundTripsTheWholeLockable()
	{
		Lockable out = roundTrip(AddLockablePayload.STREAM_CODEC, new AddLockablePayload(lockable(1001)), REGISTRIES).lockable();

		assertEquals(1001, out.id);
		assertEquals(new Credential.Legacy(1001), out.lock.credential);
		assertTrue(out.lock.isLocked());
		assertEquals(5, out.lock.getLength());
		assertFalse(out.lock.hasCombo());
		assertEquals(Transform.NORTH_MID, out.tr);
		assertEquals(LocksItems.IRON_LOCK.get(), out.stack.getItem());
		assertEquals(1001, LocksItemData.getLockId(out.stack).getAsInt());
		assertEquals(new Cuboid6i(1, -60, 2, 2, -59, 4), out.bb);
	}

	@Test
	void addLockableToChunkKeepsItsChunkCoordinates()
	{
		AddLockableToChunkPayload out = roundTrip(AddLockableToChunkPayload.STREAM_CODEC,
			new AddLockableToChunkPayload(lockable(1001), -3, 7), REGISTRIES);

		assertEquals(-3, out.x());
		assertEquals(7, out.z());
		assertEquals(1001, out.lockable().id);
	}

	// --- identity ---

	@Test
	void everyPayloadTypeIsNamespacedToThisMod()
	{
		// A type id collision with another mod is a silent handler mix-up rather than an error.
		assertEquals(Locks.ID, TryPinPayload.TYPE.id().getNamespace());
		assertEquals(Locks.ID, TryPinResultPayload.TYPE.id().getNamespace());
		assertEquals(Locks.ID, AddLockablePayload.TYPE.id().getNamespace());
		assertEquals(Locks.ID, AddLockableToChunkPayload.TYPE.id().getNamespace());
		assertEquals(Locks.ID, RemoveLockablePayload.TYPE.id().getNamespace());
		assertEquals(Locks.ID, UpdateLockablePayload.TYPE.id().getNamespace());
	}
}
