package melonslise.locks.common.migration;

import com.mojang.datafixers.DataFixer;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import javax.annotation.Nullable;
import melonslise.locks.common.storage.PendingGeneratedLocks;

/*
 * Reads legacy Forge 1.20.1 chunk lockables and republishes them as the locks:lockable_storage attachment.
 *
 * Forge stored chunk capabilities in a "ForgeCaps" compound inside the chunk tag, keyed by the ResourceLocation the
 * capability provider was registered under -- for this mod "locks:lockable_storage", whose value is the ListTag that
 * LockableStorage#serializeNBT produced. NeoForge does not read ForgeCaps at all, so without this the locks in every
 * existing world would silently disappear.
 *
 * Runs on the chunk IO worker (ChunkDataEvent.Load), where the chunk is not yet visible to anything, so setting the
 * attachment is safe; NeoForge copies chunk attachments from the ProtoChunk to the LevelChunk on promotion. This
 * handler deliberately never touches LockableHandler -- handler registration stays in ChunkEvent.Load.
 *
 * Forge 1.8.0 added two more pieces of chunk data, imported the same way: generated locks still queued on a chunk that
 * had not finished generating ("locks:PendingLockables" on the chunk tag itself), and the generated-container
 * bookkeeping capability ("locks:pending_generated_locks" in ForgeCaps), whose NBT is the attachment's own format.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LegacyChunkMigration
{
	// The Forge 1.20.1 chunk-tag key for serialized capabilities, and the id LocksCapabilities#attachToChunk used.
	public static final String KEY_FORGE_CAPS = "ForgeCaps";
	public static final String KEY_LEGACY_STORAGE = Locks.ID + ":lockable_storage";
	// Forge 1.8.0: lockables queued on an unfinished proto chunk, and the generated-container bookkeeping capability.
	public static final String KEY_LEGACY_PENDING_LOCKABLES = Locks.ID + ":PendingLockables";
	public static final String KEY_LEGACY_PENDING_GENERATED = Locks.ID + ":pending_generated_locks";
	private static final String KEY_DATA_VERSION = "DataVersion";

	private LegacyChunkMigration() {}

	@SubscribeEvent
	public static void onChunkDataLoad(ChunkDataEvent.Load event)
	{
		ChunkAccess chunk = event.getChunk();
		CompoundTag tag = event.getData();
		CompoundTag caps = tag.contains(KEY_FORGE_CAPS, Tag.TAG_COMPOUND) ? tag.getCompound(KEY_FORGE_CAPS) : null;
		migrateGenerationState(chunk, caps);
		// Idempotent: a chunk already saved by the NeoForge port carries the attachment and must never be re-read from ForgeCaps.
		if(chunk.hasData(LocksAttachments.LOCKABLE_STORAGE.get()))
			return;

		ListTag legacy = new ListTag();
		if(caps != null && caps.contains(KEY_LEGACY_STORAGE, Tag.TAG_LIST))
			legacy.addAll(caps.getList(KEY_LEGACY_STORAGE, Tag.TAG_COMPOUND));
		if(tag.contains(KEY_LEGACY_PENDING_LOCKABLES, Tag.TAG_LIST))
			legacy.addAll(tag.getList(KEY_LEGACY_PENDING_LOCKABLES, Tag.TAG_COMPOUND));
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
		int toVersion = LegacyStacks.currentDataVersion();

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

	// A new-chunk pass that had not run yet, and decisions waiting for a neighbouring chunk, saved by Forge 1.8.0. Never
	// replaces bookkeeping the chunk already carries as an attachment.
	private static void migrateGenerationState(ChunkAccess chunk, @Nullable CompoundTag caps)
	{
		if(caps == null || !caps.contains(KEY_LEGACY_PENDING_GENERATED, Tag.TAG_COMPOUND) || chunk.hasData(LocksAttachments.PENDING_GENERATED_LOCKS.get()))
			return;
		PendingGeneratedLocks pending = new PendingGeneratedLocks();
		pending.load(caps.getCompound(KEY_LEGACY_PENDING_GENERATED));
		if(pending.isBlank())
			return;
		chunk.setData(LocksAttachments.PENDING_GENERATED_LOCKS.get(), pending);
		chunk.setUnsaved(true);
	}

	// Runs the embedded 1.20.1 ItemStack through vanilla's item_stack data fixer (see LegacyStacks) and returns a
	// copy of the lockable compound with the fixed stack substituted in.
	private static CompoundTag fixStack(DataFixer fixer, CompoundTag lockable, int fromVersion, int toVersion)
	{
		CompoundTag out = lockable.copy();
		CompoundTag stack = lockable.getCompound(Lockable.KEY_STACK);
		out.put(Lockable.KEY_STACK, LegacyStacks.fix(fixer, stack, fromVersion, toVersion));
		return out;
	}
}
