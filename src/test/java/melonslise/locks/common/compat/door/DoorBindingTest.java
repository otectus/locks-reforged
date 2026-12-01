package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Door bindings as pure data: invariants, exact membership versus the broad bounds, revisions, and bounded, lossless
 * codecs. A complete lock-record round trip involves an ItemStack, so that part is a runtime check, not a unit test.
 */
public class DoorBindingTest
{
	private static long p(int x, int y, int z)
	{
		return new BlockPos(x, y, z).asLong();
	}

	private static DoorBinding garage()
	{
		long[] controls = { p(0, 4, 0), p(1, 4, 0), p(3, 4, 0) };
		long[] members = { p(0, 4, 0), p(0, 3, 0), p(1, 4, 0), p(3, 4, 0), p(3, 3, 0) };
		CompoundTag extra = new CompoundTag();
		extra.putString("Block", "mcwdoors:garage_white_door");
		return DoorBinding.of("locks:mcwdoors_retracting", 1, new BlockPos(1, 4, 0), controls, members, 3, extra);
	}

	@Test
	void membershipIsExactAndTheBoundsAreOnlyABroadPhase()
	{
		DoorBinding b = garage();
		assertTrue(b.isMember(new BlockPos(3, 3, 0)));
		assertFalse(b.isMember(new BlockPos(2, 4, 0)), "the gap column is inside the bounds but not a member");
		assertEquals(new Cuboid6i(new BlockPos(0, 3, 0), new BlockPos(3, 4, 0)), b.bounds());
		assertTrue(b.anyMemberIn(new Cuboid6i(new BlockPos(3, 3, 0), new BlockPos(3, 3, 0))));
		assertFalse(b.anyMemberIn(new Cuboid6i(new BlockPos(2, 3, 0), new BlockPos(2, 4, 0))));
	}

	@Test
	void invariantsAreEnforcedNotRepaired()
	{
		long[] controls = { p(0, 4, 0) };
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.of("locks:x", 1, new BlockPos(9, 9, 9), controls, controls, 1, null), "the anchor must be a control");
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.of("", 1, new BlockPos(0, 4, 0), controls, controls, 1, null));
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.of("locks:x", 1, new BlockPos(0, 4, 0), new long[0], new long[0], 1, null));
		// Controls are always members, even when the member list leaves one out.
		DoorBinding b = DoorBinding.of("locks:x", 1, new BlockPos(0, 4, 0), controls, new long[0], 1, null);
		assertTrue(b.isMember(new BlockPos(0, 4, 0)));
	}

	@Test
	void nbtRoundTripKeepsEverythingIncludingAnUnknownProvider()
	{
		DoorBinding b = garage();
		DoorBinding back = DoorBinding.fromNbt(DoorBinding.toNbt(b));
		assertTrue(back.sameGeometry(b));
		assertEquals(b.revision, back.revision);
		assertEquals("mcwdoors:garage_white_door", back.extra().getString("Block"));

		DoorBinding unknown = DoorBinding.of("othermod:future_door", 7, new BlockPos(0, 4, 0), new long[] { p(0, 4, 0) }, new long[] { p(0, 4, 0) }, 1, null);
		DoorBinding unknownBack = DoorBinding.fromNbt(DoorBinding.toNbt(unknown));
		assertEquals("othermod:future_door", unknownBack.provider, "an unknown provider is kept, never discarded");
		assertEquals(7, unknownBack.schema);
	}

	@Test
	void malformedOrOversizedNbtIsRejected()
	{
		CompoundTag missing = DoorBinding.toNbt(garage());
		missing.remove(DoorBinding.KEY_CONTROLS);
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.fromNbt(missing));

		CompoundTag huge = DoorBinding.toNbt(garage());
		huge.put(DoorBinding.KEY_MEMBERS, new LongArrayTag(new long[DoorBinding.MAX_CODEC_MEMBERS + 1]));
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.fromNbt(huge));
	}

	@Test
	void theClientCopyCarriesMembersButNoControlsOrProviderData()
	{
		DoorBinding b = garage();
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		DoorBinding.toBuf(buf, b);
		DoorBinding client = DoorBinding.fromBuf(buf);
		assertArrayEquals(b.members(), client.members());
		assertEquals(b.anchor, client.anchor);
		assertEquals(1, client.controlCount(), "the client knows only the anchor as a control");
		assertEquals(null, client.extra());
		assertEquals(0, buf.readableBytes());
	}

	@Test
	void aMalformedPacketIsRejected()
	{
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		buf.writeUtf("locks:x", DoorBinding.MAX_PROVIDER_LENGTH);
		buf.writeVarInt(1);
		buf.writeLong(p(0, 0, 0));
		buf.writeVarInt(1);
		buf.writeVarInt(DoorBinding.MAX_CODEC_MEMBERS + 1);
		assertThrows(IllegalArgumentException.class, () -> DoorBinding.fromBuf(buf), "a member count past the hard limit is refused before allocating");
	}

	@Test
	void geometryChangesBumpTheRevisionButNotTheIdentity()
	{
		DoorBinding b = garage();
		DoorBinding opened = b.withMembers(b.controls());
		assertEquals(b.revision + 1, opened.revision);
		assertEquals(b.anchor, opened.anchor);
		assertEquals(3, opened.memberCount());
		assertFalse(opened.sameGeometry(b));
		assertTrue(b.sameGeometry(DoorBinding.fromNbt(DoorBinding.toNbt(b))));

		DoorBinding wrap = DoorBinding.of("locks:x", 1, new BlockPos(0, 4, 0), new long[] { p(0, 4, 0) }, new long[0], Integer.MAX_VALUE, null);
		assertEquals(1, wrap.nextRevision(), "the revision wraps to 1, never to zero or a negative number");
	}

	@Test
	void sharedMembersAreFoundWithoutABoundingBoxFalsePositive()
	{
		DoorBinding a = DoorBinding.of("locks:x", 1, new BlockPos(0, 4, 0), new long[] { p(0, 4, 0), p(2, 4, 0) }, new long[0], 1, null);
		DoorBinding b = DoorBinding.of("locks:x", 1, new BlockPos(1, 4, 0), new long[] { p(1, 4, 0) }, new long[0], 1, null);
		assertFalse(a.sharesMember(b), "b sits in a's gap");
		DoorBinding c = DoorBinding.of("locks:x", 1, new BlockPos(2, 4, 0), new long[] { p(2, 4, 0) }, new long[0], 1, null);
		assertNotNull(c);
		assertTrue(a.sharesMember(c));
	}
}
