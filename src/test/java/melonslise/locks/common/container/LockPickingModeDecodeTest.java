package melonslise.locks.common.container;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * The menu's extra data, decoded the way {@code LockPickingContainer.FACTORY} decodes it.
 *
 * The mode rides as a bounded byte rather than a {@code readEnum}, because readEnum indexes the values array
 * unchecked and would throw inside the menu-open path -- a client-supplied byte must never be able to do that. The
 * factory itself cannot be called here (it needs a player inventory), so this exercises the same three reads in the
 * same order over a real buffer, which is where the bounding actually has to hold.
 */
public class LockPickingModeDecodeTest
{
	private static final RegistryAccess REGISTRIES = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

	private static Lockable lockable()
	{
		ItemStack stack = new ItemStack(LocksItems.IRON_LOCK.get());
		LocksItemData.setLockId(stack, 1001);
		return new Lockable(new Cuboid6i(1, -60, 2, 2, -59, 4), Lock.generate(new Credential.Legacy(1001), 5, true, new java.util.Random(123)), Transform.NORTH_MID, stack, 1001);
	}

	/** The bytes LockPickingContainer.Writer produces, with the mode byte overridable to a hostile value. */
	private static RegistryFriendlyByteBuf extraData(InteractionHand hand, int modeByte)
	{
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), REGISTRIES);
		buf.writeEnum(hand);
		buf.writeByte(modeByte);
		Lockable.STREAM_CODEC.encode(buf, lockable());
		return buf;
	}

	@Test
	void everyModeSurvivesTheMenusExtraData()
	{
		for(LockPickingMode mode : LockPickingMode.VALUES)
		{
			RegistryFriendlyByteBuf buf = extraData(InteractionHand.MAIN_HAND, mode.ordinal());
			assertEquals(InteractionHand.MAIN_HAND, buf.readEnum(InteractionHand.class));
			assertEquals(mode, LockPickingMode.byId(buf.readByte()));
			assertEquals(1001, Lockable.STREAM_CODEC.decode(buf).id);
			assertFalse(buf.isReadable());
		}
	}

	@Test
	void aHostileModeByteDecodesToTheRestrictiveModeAndLeavesTheTailIntact()
	{
		// Falling back to ITEM_BACKED means a garbled or forged byte yields a session that still demands a real
		// pick, rather than one that grants itemless access. The lockable behind it must still read back cleanly,
		// since the mode is a fixed-width field ahead of the variable-length tail.
		for(int hostile : new int[] { 0xFF, 0x7F, LockPickingMode.VALUES.length, 200 })
		{
			RegistryFriendlyByteBuf buf = extraData(InteractionHand.OFF_HAND, hostile);
			assertEquals(InteractionHand.OFF_HAND, buf.readEnum(InteractionHand.class));
			assertEquals(LockPickingMode.ITEM_BACKED, LockPickingMode.byId(buf.readByte()));

			Lockable tail = Lockable.STREAM_CODEC.decode(buf);
			assertEquals(1001, tail.id);
			assertTrue(tail.lock.isLocked());
			assertFalse(buf.isReadable());
		}
	}
}
