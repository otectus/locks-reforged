package melonslise.locks.common.item;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;

import javax.annotation.Nullable;

import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.migration.LegacyStacks;
import melonslise.locks.common.storage.KeyRingInventory;
import melonslise.locks.common.storage.RingLayout;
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

	// ---- credential ----

	/**
	 * The stack's credential and its status, read without any change: the typed component first (modern, then legacy),
	 * then an unmigrated 1.20.1 stack's {@code Credential} or {@code Id} key. A typed component is always well formed;
	 * a legacy key of the wrong type or shape reads as malformed and is never replaced by a made-up credential.
	 */
	public static Credential.Read readCredential(ItemStack stack)
	{
		if(stack.isEmpty())
			return Credential.read(null);
		UUID modern = stack.get(LocksDataComponents.CREDENTIAL.get());
		if(modern != null)
			return new Credential.Read(Credential.Status.VALID, new Credential.Modern(modern));
		Integer legacy = stack.get(LocksDataComponents.LOCK_ID.get());
		if(legacy != null)
			return new Credential.Read(Credential.Status.VALID, new Credential.Legacy(legacy));
		return Credential.read(legacyTag(stack));
	}

	/**
	 * Writes a credential, removing the other format (and any unmigrated legacy key) so a stack never carries two. Never
	 * hand it a stack that might be empty: a component set on ItemStack.EMPTY is discarded.
	 */
	public static void writeCredential(ItemStack stack, Credential credential)
	{
		if(credential instanceof Credential.Legacy legacy)
		{
			stack.remove(LocksDataComponents.CREDENTIAL.get());
			stack.set(LocksDataComponents.LOCK_ID.get(), legacy.value());
		}
		else if(credential instanceof Credential.Modern modern)
		{
			stack.remove(LocksDataComponents.LOCK_ID.get());
			stack.set(LocksDataComponents.CREDENTIAL.get(), modern.value());
		}
		CompoundTag legacyTag = legacyTag(stack);
		if(legacyTag != null && (legacyTag.contains(Credential.KEY_LEGACY) || legacyTag.contains(Credential.KEY_MODERN)))
			CustomData.update(DataComponents.CUSTOM_DATA, stack, tag ->
			{
				tag.remove(Credential.KEY_LEGACY);
				tag.remove(Credential.KEY_MODERN);
			});
	}

	/** The legacy integer credential only (lock_id, or an unmigrated "Id"); empty for a modern or missing one. */
	public static OptionalInt getLockId(ItemStack stack)
	{
		Credential.Read read = readCredential(stack);
		return read.credential() instanceof Credential.Legacy legacy ? OptionalInt.of(legacy.value()) : OptionalInt.empty();
	}

	/** Pairs the stack with a legacy integer credential (old saves and tests). New credentials use writeCredential. */
	public static void setLockId(ItemStack stack, int id)
	{
		writeCredential(stack, new Credential.Legacy(id));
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

	/** Drops a baked pin count (and an unmigrated legacy one), so the item's tier decides again. */
	public static void clearLength(ItemStack stack)
	{
		stack.remove(LocksDataComponents.LOCK_LENGTH.get());
		CompoundTag legacy = legacyTag(stack);
		if(legacy != null && legacy.contains(KEY_LENGTH))
			CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(KEY_LENGTH));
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

		// The credential. A typed component always wins and is never replaced. A well-formed legacy one (the 1.20.1 integer
		// "Id", or the 1.8.2 "Credential" UUID, which wins over a stray "Id" beside it) converts and goes. A malformed one on
		// a stack without a typed credential stays exactly where it is, so the stack keeps reading as malformed instead of
		// quietly becoming a fresh lock under a new credential that none of its keys match.
		boolean typedCredential = stack.has(LocksDataComponents.CREDENTIAL.get()) || stack.has(LocksDataComponents.LOCK_ID.get());
		Credential.Read legacyCredential = Credential.read(legacy);
		boolean stripCredential = typedCredential || legacyCredential.valid();
		if(!typedCredential && legacyCredential.credential() instanceof Credential.Modern modern)
			stack.set(LocksDataComponents.CREDENTIAL.get(), modern.value());
		else if(!typedCredential && legacyCredential.credential() instanceof Credential.Legacy legacyId)
			stack.set(LocksDataComponents.LOCK_ID.get(), legacyId.value());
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
			if(stripCredential)
			{
				tag.remove(KEY_ID);
				tag.remove(Credential.KEY_MODERN);
			}
			tag.remove(KEY_OPEN);
			tag.remove(KEY_LENGTH);
			tag.remove(KEY_OWNER);
			tag.remove(KEY_STRENGTH);
		});

		// The Items list is deliberately left alone here: parsing the nested stacks needs a registry provider,
		// which verifyComponentsAfterLoad does not have. migrateKeyRing finishes the job on first access.
		migrateKeyRing(stack, defaultProvider());
	}

	/**
	 * No-op unless the stack still carries a legacy Items list and a provider is available to parse it with. Each entry
	 * goes to its exact slot (a gap between two keys is padded, not closed up). Entries that cannot be used as they stand
	 * (a missing, duplicate or out-of-range slot, or one already set aside by a Forge 1.8.2 build) are never dropped: they
	 * go to the ring's quarantine, and the ring hands them back to its owner (KeyRingInventory#recoverQuarantine). Only an
	 * entry whose item no longer exists stays behind, verbatim, under custom_data's "Quarantine".
	 */
	public static void migrateKeyRing(ItemStack stack, @Nullable HolderLookup.Provider provider)
	{
		if(provider == null || stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA))
			return;
		CompoundTag legacy = legacyTag(stack);
		if(legacy == null || !legacy.contains(KEY_ITEMS, Tag.TAG_LIST))
			return;
		List<ItemStack> setAside = new ArrayList<>();
		ListTag unknown = new ListTag();
		if(!stack.has(LocksDataComponents.KEY_RING_CONTENTS.get()))
		{
			int size = stack.getItem() instanceof KeyRingItem ring ? ring.getSize() : 9;
			ListTag list = legacy.getList(KEY_ITEMS, Tag.TAG_COMPOUND);
			RingLayout.Decoded<ItemStack> decoded = RingLayout.decode(list, size, entry ->
			{
				ItemStack item = parseLegacyEntry(provider, entry);
				return item.isEmpty() ? null : item;
			});
			List<ItemStack> slots = new ArrayList<>(size);
			for(int s = 0; s < size; ++s)
			{
				ItemStack item = decoded.at(s);
				slots.add(item == null ? ItemStack.EMPTY : item);
			}
			stack.set(LocksDataComponents.KEY_RING_CONTENTS.get(), new KeyRingContents(slots));
			for(int index : decoded.rejected())
				sortAside(provider, list.getCompound(index), setAside, unknown);
		}
		if(legacy.contains(KeyRingInventory.KEY_QUARANTINE, Tag.TAG_LIST))
		{
			ListTag held = legacy.getList(KeyRingInventory.KEY_QUARANTINE, Tag.TAG_COMPOUND);
			for(int i = 0; i < held.size(); ++i)
				sortAside(provider, held.getCompound(i), setAside, unknown);
		}
		KeyRingInventory.quarantine(stack, setAside);
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag ->
		{
			tag.remove(KEY_ITEMS);
			if(unknown.isEmpty())
				tag.remove(KeyRingInventory.KEY_QUARANTINE);
			else
				tag.put(KeyRingInventory.KEY_QUARANTINE, unknown);
		});
	}

	private static void sortAside(HolderLookup.Provider provider, CompoundTag entry, List<ItemStack> setAside, ListTag unknown)
	{
		ItemStack item = parseLegacyEntry(provider, entry);
		if(item.isEmpty())
			unknown.add(entry.copy());
		else
			setAside.add(item);
	}

	/** One 1.20.1 ring entry ({Slot, id, Count, tag}) as a stack, or EMPTY when its item does not exist. */
	public static ItemStack parseLegacyEntry(HolderLookup.Provider provider, CompoundTag entry)
	{
		CompoundTag stackTag = entry.copy();
		stackTag.remove(KEY_SLOT);
		return ItemStack.parseOptional(provider, LegacyStacks.fix(stackTag));
	}

	@Nullable
	private static HolderLookup.Provider defaultProvider()
	{
		MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
		return server == null ? null : server.registryAccess();
	}
}
