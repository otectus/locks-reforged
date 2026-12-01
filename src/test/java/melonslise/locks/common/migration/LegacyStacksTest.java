package melonslise.locks.common.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.mojang.datafixers.DataFixer;

import melonslise.locks.common.key.Credential;
import melonslise.locks.common.item.KeyRingContents;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * The three 1.20.1 payloads vanilla's own componentization never reaches, read back from SNBT fixtures captured in
 * the shape 1.7.4 wrote: a lock stack with enchantments, a key ring whose keys live in a nested Items list, and the
 * chunk ForgeCaps blob NeoForge does not read at all. If any of these stops parsing, the locks in every existing
 * world disappear on upgrade -- which is exactly the failure that is invisible until someone loads an old save.
 *
 * The registries here are the built-in ones (VanillaRegistries), so the mod's items resolve but datapack-driven
 * registries do not. Locks' enchantments are datapack entries in 1.21, so the enchanted fixture is asserted on the
 * raw minecraft:enchantments tag the fixer produced rather than on the parsed component -- resolving the holder
 * needs a server. See §129 for the parts that stay manual QA.
 */
public class LegacyStacksTest
{
	private static final HolderLookup.Provider PROVIDER = VanillaRegistries.createLookup();
	private static final DataFixer FIXER = DataFixers.getDataFixer();

	private static CompoundTag fixture(String name)
	{
		try(InputStream in = LegacyStacksTest.class.getResourceAsStream("/legacy/" + name))
		{
			assertTrue(in != null, "missing fixture /legacy/" + name);
			return TagParser.parseTag(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
		}
		catch(IOException | com.mojang.brigadier.exceptions.CommandSyntaxException e)
		{
			throw new AssertionError(e);
		}
	}

	private static CompoundTag fix(CompoundTag stack)
	{
		return LegacyStacks.fix(FIXER, stack, LegacyStacks.DATA_VERSION_1_20_1, LegacyStacks.currentDataVersion());
	}

	private static ItemStack parse(CompoundTag stack)
	{
		ItemStack parsed = ItemStack.parseOptional(PROVIDER, fix(stack));
		// The mixin on ItemStack load does this for a stack that arrives through the world; a hand-parsed one is
		// migrated explicitly so the assertions below read the typed components either way.
		LocksItemData.migrateLegacy(parsed);
		return parsed;
	}

	private static CompoundTag customData(ItemStack stack)
	{
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data == null ? new CompoundTag() : data.copyTag();
	}

	// --- the fixer itself ---

	@Test
	void aTagFromTheCurrentVersionIsReturnedUntouched()
	{
		// Callers run every nested stack through fix() unconditionally, so the no-op path has to be a no-op.
		CompoundTag now = fix(fixture("enchanted_lock.snbt"));
		int current = LegacyStacks.currentDataVersion();
		assertTrue(now == LegacyStacks.fix(FIXER, now, current, current));
		assertTrue(now == LegacyStacks.fix(FIXER, now, 0, current), "an unknown from-version must not be guessed at");
		CompoundTag empty = new CompoundTag();
		assertTrue(empty == LegacyStacks.fix(FIXER, empty, LegacyStacks.DATA_VERSION_1_20_1, current));
	}

	@Test
	void legacyNestedStacksAreFixedEvenAfterTheEnclosingChunkVersionWasUpgraded()
	{
		CompoundTag legacy = fixture("enchanted_lock.snbt");
		int current = LegacyStacks.currentDataVersion();
		CompoundTag fixed = LegacyStacks.fix(FIXER, legacy, current, current);
		assertTrue(fixed.contains("components", Tag.TAG_COMPOUND));
		assertFalse(fixed.contains("Count"));
		assertTrue(LegacyStacks.fix(FIXER, legacy, 0, current).contains("components"));
	}

	// --- (a) an enchanted lock ---

	@Test
	void anEnchantedLockKeepsItsIdOpenStateAndLength()
	{
		ItemStack lock = parse(fixture("enchanted_lock.snbt"));

		assertFalse(lock.isEmpty(), "locks:iron_lock must still resolve");
		assertEquals(42, LocksItemData.getLockId(lock).getAsInt());
		assertFalse(LocksItemData.isOpen(lock));
		assertEquals(5, LocksItemData.getLength(lock).getAsInt());
	}

	@Test
	void anEnchantedLocksEnchantmentsSurviveTheFixerAsAComponent()
	{
		// Asserted on the fixed NBT: locks:shocking is a datapack enchantment in 1.21 and there is no server here
		// to resolve the holder against, so the parsed stack would show an empty ItemEnchantments.
		CompoundTag fixed = fix(fixture("enchanted_lock.snbt"));
		CompoundTag components = fixed.getCompound("components");

		assertFalse(components.contains("Enchantments"), "the 1.20.1 tag key must be gone");
		CompoundTag levels = components.getCompound("minecraft:enchantments").getCompound("levels");
		assertEquals(2, levels.getInt("locks:shocking"));
	}

	@Test
	void aLocksOwnKeysLandInCustomDataForLocksItemDataToPickUp()
	{
		// The fixer files every key it does not recognise under minecraft:custom_data. That is the contract the
		// whole accessor layer is built on, so it is worth asserting directly rather than only through migration.
		CompoundTag fixed = fix(fixture("enchanted_lock.snbt"));
		CompoundTag legacy = fixed.getCompound("components").getCompound("minecraft:custom_data");
		assertEquals(42, legacy.getInt(LocksItemData.KEY_ID));
		assertEquals(5, legacy.getByte(LocksItemData.KEY_LENGTH));
	}

	// --- (b) a key ring ---

	@Test
	void aKeyRingsNestedKeysKeepTheirIdsAndTheirSlots()
	{
		ItemStack ring = parse(fixture("key_ring.snbt"));
		LocksItemData.migrateKeyRing(ring, PROVIDER);

		KeyRingContents contents = LocksItemData.getKeyRingContents(ring, 3);
		assertEquals(7, LocksItemData.getLockId(contents.get(0)).getAsInt());
		assertEquals(7, LocksItemData.getLockId(contents.get(2)).getAsInt());
		// Slot 1 was empty in 1.7.4 and stays empty: slot positions are exact, gaps are padded not closed.
		assertTrue(contents.get(1).isEmpty());
		assertFalse(customData(ring).contains(LocksItemData.KEY_ITEMS), "the legacy Items list must be stripped");
	}

	@Test
	void unusableLegacyRingEntriesAreSetAsideNotDropped()
	{
		// A duplicate slot, a slot past the ring and an entry with no slot were silently lost before 1.8.2. They go to the
		// ring's quarantine instead, for its owner to get back; an entry whose item no longer exists stays verbatim.
		ItemStack ring = parse(TagParserHelper.parse("{id:\"locks:key_ring\",Count:1b,tag:{Items:["
			+ "{Slot:0,id:\"locks:key\",Count:1b,tag:{Id:7}},"
			+ "{Slot:0,id:\"locks:key\",Count:1b,tag:{Id:8}},"
			+ "{Slot:12,id:\"locks:key\",Count:1b,tag:{Id:9}},"
			+ "{id:\"minecraft:stone\",Count:2b},"
			+ "{Slot:3,id:\"nosuchmod:gone\",Count:1b}]}}"));
		LocksItemData.migrateKeyRing(ring, PROVIDER);

		KeyRingContents contents = LocksItemData.getKeyRingContents(ring, 9);
		assertEquals(7, LocksItemData.getLockId(contents.get(0)).getAsInt(), "the first claim on a slot wins");
		for(int s = 1; s < 9; ++s)
			assertTrue(contents.get(s).isEmpty(), "slot " + s);
		KeyRingContents quarantine = ring.get(melonslise.locks.common.init.LocksDataComponents.KEY_RING_QUARANTINE.get());
		assertEquals(3, quarantine.size(), "the duplicate, the out-of-range key and the slotless stone");
		assertEquals(1, customData(ring).getList(melonslise.locks.common.storage.KeyRingInventory.KEY_QUARANTINE, Tag.TAG_COMPOUND).size(),
			"an unknown item is kept verbatim");
		assertFalse(customData(ring).contains(LocksItemData.KEY_ITEMS));
	}

	@Test
	void aKeyRingIsLeftUntouchedWhenThereIsNoProviderToParseTheKeysWith()
	{
		// On a client with no registries to hand the ring has to stay convertible later rather than be emptied.
		ItemStack ring = ItemStack.parseOptional(PROVIDER, fix(fixture("key_ring.snbt")));
		LocksItemData.migrateKeyRing(ring, null);
		assertTrue(customData(ring).contains(LocksItemData.KEY_ITEMS));
	}

	// --- (c) the chunk ForgeCaps blob ---

	@Test
	void theChunkCapabilityBlobYieldsBothLockablesWithTheirIds()
	{
		// Mirrors LegacyChunkMigration#onChunkDataLoad, which needs a running server for its registries and so
		// cannot be called here: read ForgeCaps -> locks:lockable_storage, fix each embedded stack, read the entry.
		CompoundTag chunk = fixture("chunk_forge_caps.snbt");
		ListTag legacy = chunk.getCompound(LegacyChunkMigration.KEY_FORGE_CAPS)
			.getList(LegacyChunkMigration.KEY_LEGACY_STORAGE, Tag.TAG_COMPOUND);
		assertEquals(2, legacy.size());

		Lockable first = read(legacy.getCompound(0));
		assertEquals(1001, first.id);
		assertEquals(new Credential.Legacy(42), first.lock.credential);
		assertTrue(first.lock.isLocked());
		assertEquals(5, first.lock.getLength());
		assertEquals(42, LocksItemData.getLockId(first.stack).getAsInt());
		assertEquals(0, first.bb.x1);
		assertEquals(64, first.bb.y1);

		// The second is the cross-chunk case: a bounding box that spans the x=15/16 chunk border.
		Lockable second = read(legacy.getCompound(1));
		assertEquals(1002, second.id);
		assertEquals(new Credential.Legacy(99), second.lock.credential);
		assertFalse(second.lock.isLocked());
		assertEquals(2, second.bb.containedChunksTo((x, z) -> x, false).size(), "a border-spanning lockable must occupy two chunks");
	}

	@Test
	void aStoredComboIsRestoredRatherThanReshuffledFromTheIdSeed()
	{
		// The pin order is the player's learned combination. Regenerating it from the seed would silently change
		// the combination of every lock in an upgraded world.
		CompoundTag entry = fixture("chunk_forge_caps.snbt")
			.getCompound(LegacyChunkMigration.KEY_FORGE_CAPS)
			.getList(LegacyChunkMigration.KEY_LEGACY_STORAGE, Tag.TAG_COMPOUND)
			.getCompound(0);
		Lockable lkb = read(entry);
		assertEquals(3, lkb.lock.getPin(0));
		assertEquals(0, lkb.lock.getPin(1));
		assertEquals(4, lkb.lock.getPin(2));
		assertEquals(1, lkb.lock.getPin(3));
		assertEquals(2, lkb.lock.getPin(4));
	}

	@Test
	void aLegacyEntryCarriesNoVersionAndAMigratedOneDoes()
	{
		// Absent Version is how the migration recognises a legacy Forge entry; a re-saved one must never be re-read.
		CompoundTag entry = fixture("chunk_forge_caps.snbt")
			.getCompound(LegacyChunkMigration.KEY_FORGE_CAPS)
			.getList(LegacyChunkMigration.KEY_LEGACY_STORAGE, Tag.TAG_COMPOUND)
			.getCompound(0);
		assertFalse(entry.contains(Lockable.KEY_VERSION));
		assertEquals(1001, Lockable.idFromNbt(entry));

		CompoundTag resaved = Lockable.toNbt(PROVIDER, read(entry));
		assertEquals(Lockable.VERSION, resaved.getInt(Lockable.KEY_VERSION));
		assertEquals(1001, Lockable.idFromNbt(resaved));
	}

	private static Lockable read(CompoundTag entry)
	{
		CompoundTag out = entry.copy();
		out.put(Lockable.KEY_STACK, fix(entry.getCompound(Lockable.KEY_STACK)));
		Lockable lkb = Lockable.fromNbt(PROVIDER, out);
		LocksItemData.migrateLegacy(lkb.stack);
		return lkb;
	}

	private static final class TagParserHelper
	{
		static CompoundTag parse(String snbt)
		{
			try
			{
				return TagParser.parseTag(snbt);
			}
			catch(com.mojang.brigadier.exceptions.CommandSyntaxException e)
			{
				throw new AssertionError(e);
			}
		}
	}
}
