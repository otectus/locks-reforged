package melonslise.locks.common.init;

import melonslise.locks.Locks;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.storage.Selection;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class LocksAttachments
{
	public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, Locks.ID);

	// Chunk-local lockable storage. Replaces the 1.20.1 LOCKABLE_STORAGE chunk capability; the registry path is
	// deliberately identical to the old capability key so LegacyChunkMigration can recognise legacy Forge chunks.
	public static final DeferredHolder<AttachmentType<?>, AttachmentType<ChunkLockData>> LOCKABLE_STORAGE =
		ATTACHMENTS.register("lockable_storage", () -> AttachmentType.builder(ChunkLockData::new).serialize(ChunkLockData.SERIALIZER).build());

	// The player's pending lock selection. Purely transient: no serializer, and explicitly NOT copyOnDeath.
	public static final DeferredHolder<AttachmentType<?>, AttachmentType<Selection>> SELECTION =
		ATTACHMENTS.register("selection", () -> AttachmentType.builder(Selection::new).build());

	private LocksAttachments() {}

	public static void register(IEventBus modBus)
	{
		ATTACHMENTS.register(modBus);
	}
}
