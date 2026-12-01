package melonslise.locks.common.init;

import java.util.UUID;

import com.mojang.serialization.Codec;

import melonslise.locks.Locks;
import melonslise.locks.common.item.KeyRingContents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The item state Locks used to keep in raw NBT. Each id here is the 1.20.1 tag key's replacement; the tag keys
 * themselves are read one last time by LocksItemData's migration path and never written again.
 */
public final class LocksDataComponents
{
	public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Locks.ID);

	// Replaces "Id": the legacy 32-bit credential (Credential.Legacy). Kept for every lock and key paired before 1.8.2.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> LOCK_ID =
		COMPONENTS.registerComponentType("lock_id", builder -> builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

	// The 128-bit credential (Credential.Modern) every lock created from 1.8.2 on gets; replaces the 1.20.1 "Credential"
	// int array. A stack carries this or lock_id, never both.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> CREDENTIAL =
		COMPONENTS.registerComponentType("credential", builder -> builder.persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC));

	// Replaces "Open".
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> OPEN =
		COMPONENTS.registerComponentType("open", builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

	// Replaces "Length", which was stored as a byte.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> LOCK_LENGTH =
		COMPONENTS.registerComponentType("lock_length", builder -> builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

	// Replaces "Owner".
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> OWNER =
		COMPONENTS.registerComponentType("owner", builder -> builder.persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC));

	// Replaces "Strength". Migration-only: the registry is the source of truth for a pick's strength as of 1.7.3,
	// so NeoForge code reads this component and never writes it.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<Float>> LEGACY_PICK_STRENGTH =
		COMPONENTS.registerComponentType("legacy_pick_strength", builder -> builder.persistent(Codec.FLOAT).networkSynchronized(ByteBufCodecs.FLOAT));

	// Replaces the "Items" list.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<KeyRingContents>> KEY_RING_CONTENTS =
		COMPONENTS.registerComponentType("key_ring_contents", builder -> builder.persistent(KeyRingContents.CODEC).networkSynchronized(KeyRingContents.STREAM_CODEC));

	// Replaces "Quarantine": stored ring entries that are not usable contents (a nested ring, a blank, an unpaired key, an
	// entry past the ring's size), set aside until the ring's owner opens it and gets them back. See KeyRingInventory.
	public static final DeferredHolder<DataComponentType<?>, DataComponentType<KeyRingContents>> KEY_RING_QUARANTINE =
		COMPONENTS.registerComponentType("key_ring_quarantine", builder -> builder.persistent(KeyRingContents.CODEC).networkSynchronized(KeyRingContents.STREAM_CODEC));

	private LocksDataComponents() {}

	public static void register(IEventBus modBus)
	{
		COMPONENTS.register(modBus);
	}
}
