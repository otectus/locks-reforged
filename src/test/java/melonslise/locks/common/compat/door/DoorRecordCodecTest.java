package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.network.toclient.UpdateLockableGeometryPayload;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.LockOrigin;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LockableInfo;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/**
 * Lock records carrying a door binding, through every representation the NeoForge build gives them: the chunk save,
 * the wire form (add/sync packets and the picking snapshot share one codec), the geometry update and structure
 * templates. The Forge build can only test the binding codecs on their own, since its harness cannot build an
 * ItemStack; this one bootstraps the item registry, so the complete record round-trips here.
 */
public class DoorRecordCodecTest
{
	private static final RegistryAccess REGISTRIES = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

	private static DoorBinding garage()
	{
		BlockPos top = new BlockPos(10, 70, -4);
		long[] controls = { top.asLong(), top.east().asLong() };
		long[] members = { top.asLong(), top.below().asLong(), top.below(2).asLong(), top.east().asLong(), top.east().below().asLong() };
		CompoundTag extra = new CompoundTag();
		extra.putString("Block", "mcwdoors:garage_white");
		return DoorBinding.of("locks:mcwdoors_retracting", 1, top, controls, members, 7, extra);
	}

	private static Lockable record(int id, DoorBinding binding)
	{
		ItemStack stack = new ItemStack(LocksItems.STEEL_LOCK.get());
		LocksItemData.setLockId(stack, id);
		return new Lockable(new Cuboid6i(0, 0, 0, 1, 1, 1), binding, Lock.generate(new Credential.Legacy(id), 6, true, new java.util.Random(5)), Transform.NORTH_MID, stack, id, LockOrigin.PLAYER);
	}

	private static <T> T roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value)
	{
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), REGISTRIES);
		codec.encode(buf, value);
		T decoded = codec.decode(buf);
		assertFalse(buf.isReadable(), "the codec must consume exactly what it wrote");
		return decoded;
	}

	@Test
	void aBoundRecordTakesItsBroadBoundsFromTheBinding()
	{
		DoorBinding binding = garage();
		Lockable lkb = record(41, binding);
		assertEquals(binding.bounds(), lkb.bb);
		assertTrue(lkb.covers(new BlockPos(10, 68, -4)), "a panel is protected");
		assertFalse(lkb.covers(new BlockPos(11, 68, -4)), "a gap inside the broad bounds is not");
	}

	@Test
	void saveRoundTripKeepsTheBindingAndTheRecord()
	{
		DoorBinding binding = garage();
		Lockable lkb = record(42, binding);
		Lockable back = Lockable.fromNbt(REGISTRIES, Lockable.toNbt(REGISTRIES, lkb));
		assertEquals(42, back.id);
		assertEquals(lkb.bb, back.bb);
		assertTrue(binding.sameGeometry(back.binding));
		assertEquals(binding.revision, back.binding.revision);
		assertEquals("mcwdoors:garage_white", back.binding.extra().getString("Block"));
		assertEquals(lkb.lock.credential, back.lock.credential);
	}

	@Test
	void aRecordWithoutABindingSavesAsBefore()
	{
		Lockable lkb = record(43, null);
		CompoundTag nbt = Lockable.toNbt(REGISTRIES, lkb);
		assertFalse(nbt.contains(Lockable.KEY_BINDING), "plain locks gain no new data");
		assertNull(Lockable.fromNbt(REGISTRIES, nbt).binding);
	}

	@Test
	void anUnreadableBindingIsKeptVerbatimAndTheRecordFallsBackToItsBounds()
	{
		CompoundTag nbt = Lockable.toNbt(REGISTRIES, record(44, garage()));
		CompoundTag broken = new CompoundTag();
		broken.putString(DoorBinding.KEY_PROVIDER, "locks:mcwdoors_retracting");
		broken.putInt("Future", 3);
		nbt.put(Lockable.KEY_BINDING, broken);
		Lockable back = Lockable.fromNbt(REGISTRIES, nbt);
		assertNull(back.binding, "an undecodable binding is not trusted");
		assertEquals(broken, Lockable.toNbt(REGISTRIES, back).getCompound(Lockable.KEY_BINDING), "and is written back unchanged, never dropped");
	}

	@Test
	void wireFormCarriesOnlyTheClientCopyOfTheBinding()
	{
		DoorBinding binding = garage();
		Lockable back = roundTrip(Lockable.STREAM_CODEC, record(45, binding));
		assertEquals(45, back.id);
		assertNotNull(back.binding);
		assertArrayEquals(binding.members(), back.binding.members());
		assertEquals(binding.anchor, back.binding.anchor);
		assertEquals(binding.revision, back.binding.revision);
		assertEquals(1, back.binding.controlCount(), "controls stay on the server; the client knows only the anchor");
		assertNull(back.binding.extra(), "provider data stays on the server");
		assertNull(roundTrip(Lockable.STREAM_CODEC, record(46, null)).binding);
	}

	@Test
	void geometryUpdateRoundTrips()
	{
		DoorBinding binding = garage();
		UpdateLockableGeometryPayload out = roundTrip(UpdateLockableGeometryPayload.STREAM_CODEC, new UpdateLockableGeometryPayload(47, binding.bounds(), binding));
		assertEquals(47, out.id());
		assertEquals(binding.bounds(), out.bb());
		assertArrayEquals(binding.members(), out.binding().members());
		assertNull(roundTrip(UpdateLockableGeometryPayload.STREAM_CODEC, new UpdateLockableGeometryPayload(48, new Cuboid6i(0, 0, 0, 1, 2, 1), null)).binding());
	}

	@Test
	void templateEntriesKeepTheirBindingAndDropAnUnreadableOne()
	{
		DoorBinding relative = DoorTemplates.offset(garage(), -10, -70, 4);
		LockableInfo info = new LockableInfo(relative.bounds(), Lock.generate(new Credential.Legacy(49), 5, true, new java.util.Random(9)), Transform.NORTH_MID, new ItemStack(LocksItems.IRON_LOCK.get()), 49, relative);
		CompoundTag nbt = LockableInfo.toNbt(REGISTRIES, info);
		LockableInfo back = LockableInfo.fromNbt(REGISTRIES, nbt);
		assertTrue(relative.sameGeometry(back.binding));
		CompoundTag broken = new CompoundTag();
		broken.putString(DoorBinding.KEY_PROVIDER, "locks:mcwdoors_retracting");
		nbt.put(Lockable.KEY_BINDING, broken);
		assertNull(LockableInfo.fromNbt(REGISTRIES, nbt), "a partial door would otherwise lock its whole bounding box");
	}

	@Test
	void clickGuardsRunOnlyWhereTheBlockActs()
	{
		// 1.21 splits a click into useItemOn and useWithoutItem; the dispatcher guard runs only on the half the class
		// itself implements. Vanilla doors open in useWithoutItem.
		assertFalse(DoorAdapterRegistry.handlesUseItemOn(Blocks.OAK_DOOR));
		assertTrue(DoorAdapterRegistry.handlesUseWithoutItem(Blocks.OAK_DOOR));
		assertFalse(DoorAdapterRegistry.handlesUseItemOn(Blocks.STONE));
		assertFalse(DoorAdapterRegistry.handlesUseWithoutItem(Blocks.STONE));
		assertTrue(DoorAdapterRegistry.handlesUseItemOn(Blocks.CAKE), "a class overriding the item half is seen");
	}
}
