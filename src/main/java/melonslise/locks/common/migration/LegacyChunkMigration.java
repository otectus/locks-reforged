package melonslise.locks.common.migration;

import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Dynamic;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.util.Lockable;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/*
 * Reads pre-1.8.0 (Forge 1.20.1) chunk lockables and republishes them as the locks:lockable_storage attachment.
 *
 * Forge stored chunk capabilities in a "ForgeCaps" compound inside the chunk tag, keyed by the ResourceLocation the
 * capability provider was registered under -- for this mod "locks:lockable_storage", whose value is the ListTag that
 * LockableStorage#serializeNBT produced. NeoForge does not read ForgeCaps at all, so without this the locks in every
 * existing world would silently disappear.
 *
 * Runs on the chunk IO worker (ChunkDataEvent.Load), where the chunk is not yet visible to anything, so setting the
 * attachment is safe; NeoForge copies chunk attachments from the ProtoChunk to the LevelChunk on promotion. This
 * handler deliberately never touches LockableHandler -- handler registration stays in ChunkEvent.Load (Phase 6).
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LegacyChunkMigration
{
	// The Forge 1.20.1 chunk-tag key for serialized capabilities, and the id LocksCapabilities#attachToChunk used.
	public static final String KEY_FORGE_CAPS = "ForgeCaps";
	public static final String KEY_LEGACY_STORAGE = Locks.ID + ":lockable_storage";
	private static final String KEY_DATA_VERSION = "DataVersion";

	private LegacyChunkMigration() {}

	@SubscribeEvent
	public static void onChunkDataLoad(ChunkDataEvent.Load event)
	{
		ChunkAccess chunk = event.getChunk();
		// Idempotent: a chunk already saved by 1.8.0 carries the attachment and must never be re-read from ForgeCaps.
		if(chunk.hasData(LocksAttachments.LOCKABLE_STORAGE.get()))
			return;

		CompoundTag tag = event.getData();
		if(!tag.contains(KEY_FORGE_CAPS, Tag.TAG_COMPOUND))
			return;
		CompoundTag caps = tag.getCompound(KEY_FORGE_CAPS);
		if(!caps.contains(KEY_LEGACY_STORAGE, Tag.TAG_LIST))
			return;
		ListTag legacy = caps.getList(KEY_LEGACY_STORAGE, Tag.TAG_COMPOUND);
		if(legacy.isEmpty())
			return;

		// A ProtoChunk has no level, so fall back to the running server for the registries and the data fixer.
		MinecraftServer server = event.getLevel() instanceof ServerLevel sl ? sl.getServer() : ServerLifecycleHooks.getCurrentServer();
		if(server == null)
		{
			Locks.LOGGER.warn("Cannot migrate legacy lockables in chunk {}: no running server to resolve registries from", chunk.getPos());
			return;
		}
		HolderLookup.Provider provider = server.registryAccess();
		DataFixer fixer = server.getFixerUpper() != null ? server.getFixerUpper() : DataFixers.getDataFixer();
		int fromVersion = tag.contains(KEY_DATA_VERSION, Tag.TAG_INT) ? tag.getInt(KEY_DATA_VERSION) : 0;
		int toVersion = SharedConstants.getCurrentVersion().getDataVersion().getVersion();

		ChunkLockData data = new ChunkLockData();
		int migrated = 0;
		for(int a = 0; a < legacy.size(); ++a)
		{
			CompoundTag entry = legacy.getCompound(a);
			int id = Lockable.idFromNbt(entry);
			try
			{
				// One bad entry must never abort the chunk load.
				data.add(Lockable.fromNbt(provider, fixStack(fixer, entry, fromVersion, toVersion)));
				++migrated;
			}
			catch(Exception e)
			{
				Locks.LOGGER.warn("Skipping unreadable legacy lockable {} in chunk {}: {}", id, chunk.getPos(), e.toString());
			}
		}
		if(migrated == 0)
			return;

		chunk.setData(LocksAttachments.LOCKABLE_STORAGE.get(), data);
		chunk.setUnsaved(true);
		Locks.LOGGER.info("Migrated {} legacy lockable(s) in chunk {} from the Forge capability format", migrated, chunk.getPos());
	}

	// Runs the embedded 1.20.1 ItemStack ({id, Count, tag:{...}}) through vanilla's item_stack data fixer, which is
	// what componentizes it: tag.Enchantments becomes minecraft:enchantments and this mod's unknown keys
	// (Id/Open/Length/Owner/Strength/Items) land in minecraft:custom_data, where Phase 3's LocksItemData legacy path
	// picks them up. Returns a copy of the lockable compound with the fixed stack substituted in.
	private static CompoundTag fixStack(DataFixer fixer, CompoundTag lockable, int fromVersion, int toVersion)
	{
		CompoundTag out = lockable.copy();
		if(fromVersion <= 0 || fromVersion >= toVersion)
			return out;
		CompoundTag stack = lockable.getCompound(Lockable.KEY_STACK);
		if(stack.isEmpty())
			return out;
		Dynamic<Tag> fixed = fixer.update(References.ITEM_STACK, new Dynamic<>(NbtOps.INSTANCE, stack), fromVersion, toVersion);
		out.put(Lockable.KEY_STACK, fixed.getValue());
		return out;
	}
}
