package melonslise.locks.common.item;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nullable;

import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.migration.LegacyStacks;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * The only class that touches Locks' data components.
 *
 * Every accessor reads the typed component first and falls back to the 1.20.1 NBT key inside
 * minecraft:custom_data, so a stack that has not been migrated yet still answers correctly. Nothing here ever
 * writes a legacy key; migrateLegacy converts and then strips them.
 */
public final class LocksItemData
{
	// The 1.20.1 NBT keys, kept only so the migration path can recognise them.
	public static final String KEY_ID = "Id", KEY_OPEN = "Open", KEY_LENGTH = "Length", KEY_OWNER = "Owner",
		KEY_STRENGTH = "Strength", KEY_ITEMS = "Items", KEY_SLOT = "Slot";

	private LocksItemData() {}

	@Nullable
	private static CompoundTag legacyTag(ItemStack stack)
	{
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null ? null : data.getUnsafe();
	}

	// ---- lock id ----

	public static OptionalInt getLockId(ItemStack stack)
	{
		Integer id = stack.get(LocksDataComponents.LOCK_ID.get());
		if(id != null)
			return OptionalInt.of(id);
		CompoundTag legacy = legacyTag(stack);
		return legacy != null && legacy.contains(KEY_ID, Tag.TAG_INT) ? OptionalInt.of(legacy.getInt(KEY_ID)) : OptionalInt.empty();
	}

	public static boolean hasLockId(ItemStack stack)
	{
		return getLockId(stack).isPresent();
	}

	public static void setLockId(ItemStack stack, int id)
	{
		stack.set(LocksDataComponents.LOCK_ID.get(), id);
	}

	/**
	 * Read-write counterpart used by the crafting and lock-creation paths. Never hand it a stack that might be
	 * empty: a component set on ItemStack.EMPTY is discarded, so the freshly rolled id would be lost.
	 */
	public static int getOrSetLockId(ItemStack stack)
	{
		OptionalInt existing = getLockId(stack);
		if(existing.isPresent())
			return existing.getAsInt();
		int id = ThreadLocalRandom.current().nextInt();
		setLockId(stack, id);
		return id;
	}

	public static ItemStack copyLockId(ItemStack from, ItemStack to)
	{
		setLockId(to, getOrSetLockId(from));
		return to;
	}

	// ---- open ----

	public static boolean isOpen(ItemStack stack)
	{
		Boolean open = stack.get(LocksDataComponents.OPEN.get());
		if(open != null)
			return open;
		CompoundTag legacy = legacyTag(stack);
		return legacy != null && legacy.getBoolean(KEY_OPEN);
	}

	public static void setOpen(ItemStack stack, boolean open)
	{
		stack.set(LocksDataComponents.OPEN.get(), open);
	}

	// ---- length ----

	public static OptionalInt getLength(ItemStack stack)
	{
		Integer length = stack.get(LocksDataComponents.LOCK_LENGTH.get());
		if(length != null)
			return OptionalInt.of(length);
		CompoundTag legacy = legacyTag(stack);
		return legacy != null && legacy.contains(KEY_LENGTH, Tag.TAG_BYTE) ? OptionalInt.of(legacy.getByte(KEY_LENGTH)) : OptionalInt.empty();
	}

	public static void setLength(ItemStack stack, int length)
	{
		stack.set(LocksDataComponents.LOCK_LENGTH.get(), length);
	}

	/** Bakes the registry length into the stack on first use, exactly as 1.7.4's getOrSetLength did. */
	public static int getOrSetLength(ItemStack stack, int fallback)
	{
		OptionalInt existing = getLength(stack);
		if(existing.isPresent())
			return existing.getAsInt();
		setLength(stack, fallback);
		return fallback;
	}

	// ---- owner ----

	public static Optional<UUID> getOwner(ItemStack stack)
	{
		UUID owner = stack.get(LocksDataComponents.OWNER.get());
		if(owner != null)
			return Optional.of(owner);
		CompoundTag legacy = legacyTag(stack);
		return legacy != null && legacy.hasUUID(KEY_OWNER) ? Optional.of(legacy.getUUID(KEY_OWNER)) : Optional.empty();
	}

	public static void setOwner(ItemStack stack, UUID owner)
	{
		stack.set(LocksDataComponents.OWNER.get(), owner);
	}

	// ---- legacy pick strength ----

	public static OptionalDouble getLegacyPickStrength(ItemStack stack)
	{
		Float strength = stack.get(LocksDataComponents.LEGACY_PICK_STRENGTH.get());
		if(strength != null)
			return OptionalDouble.of(strength);
		CompoundTag legacy = legacyTag(stack);
		return legacy != null && legacy.contains(KEY_STRENGTH, Tag.TAG_ANY_NUMERIC) ? OptionalDouble.of(legacy.getFloat(KEY_STRENGTH)) : OptionalDouble.empty();
	}

	// ---- key ring ----

	/**
	 * The contents of a key ring, padded out to size. A legacy ring is converted on first access, which needs a
	 * registry provider to parse the nested stacks with; on a client with no provider to hand the ring reads as
	 * empty until the server sends the migrated component.
	 */
	public static KeyRingContents getKeyRingContents(ItemStack stack, int size)
	{
		migrateKeyRing(stack, defaultProvider());
		KeyRingContents contents = stack.get(LocksDataComponents.KEY_RING_CONTENTS.get());
		if(contents == null)
			return KeyRingContents.empty(size);
		if(contents.size() >= size)
			return contents;
		List<ItemStack> slots = new ArrayList<>(contents.slots());
		while(slots.size() < size)
			slots.add(ItemStack.EMPTY);
		return new KeyRingContents(slots);
	}

	public static void setKeyRingContents(ItemStack stack, KeyRingContents contents)
	{
		stack.set(LocksDataComponents.KEY_RING_CONTENTS.get(), contents);
	}

	// ---- migration ----

	/**
	 * Converts every Locks key still sitting in minecraft:custom_data into its typed component and strips it.
	 * The typed component always wins and an existing id is never replaced, so this is safe to run repeatedly.
	 */
	public static void migrateLegacy(ItemStack stack)
	{
		if(stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA))
			return;
		CompoundTag legacy = legacyTag(stack);
		if(legacy == null)
			return;

		if(legacy.contains(KEY_ID, Tag.TAG_INT) && !stack.has(LocksDataComponents.LOCK_ID.get()))
			stack.set(LocksDataComponents.LOCK_ID.get(), legacy.getInt(KEY_ID));
		if(legacy.contains(KEY_OPEN) && !stack.has(LocksDataComponents.OPEN.get()))
			stack.set(LocksDataComponents.OPEN.get(), legacy.getBoolean(KEY_OPEN));
		if(legacy.contains(KEY_LENGTH, Tag.TAG_BYTE) && !stack.has(LocksDataComponents.LOCK_LENGTH.get()))
			stack.set(LocksDataComponents.LOCK_LENGTH.get(), (int) legacy.getByte(KEY_LENGTH));
		if(legacy.hasUUID(KEY_OWNER) && !stack.has(LocksDataComponents.OWNER.get()))
			stack.set(LocksDataComponents.OWNER.get(), legacy.getUUID(KEY_OWNER));
		if(legacy.contains(KEY_STRENGTH, Tag.TAG_ANY_NUMERIC) && !stack.has(LocksDataComponents.LEGACY_PICK_STRENGTH.get()))
			stack.set(LocksDataComponents.LEGACY_PICK_STRENGTH.get(), legacy.getFloat(KEY_STRENGTH));

		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag ->
		{
			tag.remove(KEY_ID);
			tag.remove(KEY_OPEN);
			tag.remove(KEY_LENGTH);
			tag.remove(KEY_OWNER);
			tag.remove(KEY_STRENGTH);
		});

		// The Items list is deliberately left alone here: parsing the nested stacks needs a registry provider,
		// which verifyComponentsAfterLoad does not have. migrateKeyRing finishes the job on first access.
		migrateKeyRing(stack, defaultProvider());
	}

	/** No-op unless the stack still carries a legacy Items list and a provider is available to parse it with. */
	public static void migrateKeyRing(ItemStack stack, @Nullable HolderLookup.Provider provider)
	{
		if(provider == null || stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA))
			return;
		CompoundTag legacy = legacyTag(stack);
		if(legacy == null || !legacy.contains(KEY_ITEMS, Tag.TAG_LIST))
			return;
		if(!stack.has(LocksDataComponents.KEY_RING_CONTENTS.get()))
		{
			ListTag list = legacy.getList(KEY_ITEMS, Tag.TAG_COMPOUND);
			List<ItemStack> slots = new ArrayList<>();
			for(int a = 0; a < list.size(); ++a)
			{
				CompoundTag entry = list.getCompound(a);
				int slot = entry.getInt(KEY_SLOT);
				if(slot < 0 || slot >= 256)
					continue;
				CompoundTag stackTag = entry.copy();
				stackTag.remove(KEY_SLOT);
				// Slot positions are exact, so a gap between two keys is padded rather than closed up.
				while(slots.size() <= slot)
					slots.add(ItemStack.EMPTY);
				slots.set(slot, ItemStack.parseOptional(provider, LegacyStacks.fix(stackTag)));
			}
			stack.set(LocksDataComponents.KEY_RING_CONTENTS.get(), new KeyRingContents(slots));
		}
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(KEY_ITEMS));
	}

	@Nullable
	private static HolderLookup.Provider defaultProvider()
	{
		MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
		return server == null ? null : server.registryAccess();
	}
}
