package melonslise.locks.common.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.common.compat.LootrChestLocks;
import melonslise.locks.common.compat.CarryOnCompat;
import melonslise.locks.common.compat.CuriosHelper;
import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorBindingReconciler;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorOperationContext;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.config.LocksClientConfig;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.container.LockPickingContainer;
import melonslise.locks.common.container.LockPickingMode;
import melonslise.locks.common.network.LocksSync;
import melonslise.locks.common.network.toclient.AddLockableToChunkPayload;
import melonslise.locks.common.init.LocksTagHelper;
import melonslise.locks.common.init.LockStatsReloadListener;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.steel.NativeSteelPolicy;
import melonslise.locks.common.steel.NativeSteelState;
import melonslise.locks.common.steel.SteelMaterialMode;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.storage.Selection;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.item.LockPickItem;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.storage.LocksSavedData;
import melonslise.locks.common.storage.LockRecordStore;
import melonslise.locks.common.compat.create.CreateCraftingCommit;
import melonslise.locks.common.compat.create.CreateVaultLocks;
import melonslise.locks.common.key.KeyCredentials;
import melonslise.locks.common.key.KeyUseDecision;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import melonslise.locks.common.util.LocksThreadUtil;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.util.PassiveLockPolicy;
import melonslise.locks.common.util.LootValueCalculator;
import melonslise.locks.common.util.ShockingHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.command.LocksCommands;
import melonslise.locks.common.worldgen.locks.GeneratedLockCoordinator;
import melonslise.locks.common.worldgen.locks.GeneratedLockDiagnostics;
import melonslise.locks.common.worldgen.locks.LootTableModelReloadListener;
import net.minecraft.world.level.block.DoorBlock;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/*
 * Game-bus handlers. Renamed from LocksForgeEvents; @EventBusSubscriber routes to the game bus on its own now, so
 * the deprecated bus= attribute is gone.
 *
 * The three AttachCapabilitiesEvent handlers are gone with the capabilities they attached (chunk/level/player state
 * is a data attachment or a level service now), and the LootTableLoadEvent injector is replaced by a GLM.
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksGameEvents
{
	public static final Component LOCKED_MESSAGE = Component.translatable(Locks.ID + ".status.locked");
	public static final Component KEY_BLANK_PAIRING_MESSAGE = Component.translatable(Locks.ID + ".status.key_blank_pairing");
	public static final Component FIXED_LOCK_MESSAGE = Component.translatable(Locks.ID + ".status.fixed_lock");
	// The common wrench tag (c:tools/wrench), which Create's wrench and other mods' wrenches are in.
	private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> WRENCHES = net.neoforged.neoforge.common.Tags.Items.TOOLS_WRENCH;

	private LocksGameEvents() {}

	// Server-side menu open, shared by the physical-pick and itemless entry points. The mode is decided
	// here, once, and shipped to the client purely so the screen renders the right tool; the client never
	// gets to tell the server which mode it is playing.
	private static void openPicking(Player player, Lockable lkb, LockPickingMode mode)
	{
		LockPickingContainer.open((ServerPlayer) player, lkb, mode, InteractionHand.MAIN_HAND);
	}

	@SubscribeEvent
	public static void addReloadListeners(AddReloadListenerEvent e)
	{
		e.addListener(new LockStatsReloadListener());
		e.addListener(new LootTableModelReloadListener());
	}

	@SubscribeEvent
	public static void registerCommands(RegisterCommandsEvent e)
	{
		LocksCommands.register(e.getDispatcher());
	}

	@SubscribeEvent
	public static void onLevelLoad(LevelEvent.Load e)
	{
		if (e.getLevel() instanceof ServerLevel level)
		{
			if (level.dimension() == Level.OVERWORLD)
			{
				// Initial tags loaded before SERVER config; publish the configured worldgen policy before chunks generate.
				NativeSteelPolicy.refresh(level.registryAccess(), LocksServerConfig.STEEL_MATERIAL_MODE.get());
				// Cache the overworld's secret before chunk IO can deserialize legacy locks in any dimension.
				LocksSavedData data = level.getDataStorage().computeIfAbsent(LocksSavedData.FACTORY, LocksSavedData.NAME);
				Lock.setMigrationSalt(data.getOrCreateComboSalt());
				DoorCompat.logStartupSummary();
				// Loot tables and tags are loaded by now; this records which tables exist and logs how they were read.
				LootValueCalculator.onServerDataReady(level.getServer());
			}
			// Resolve the persisted lockable id counter on the main thread before any chunk/structure generation can
			// allocate ids off-thread (C2ME), keeping ids unique across server restarts. This also loads the dimension's
			// record store, whose records are read with the migration salt cached above (the overworld loads first).
			LocksLevelServices.get(level).initIds();
		}
	}

	// The handler lives in a side table keyed on the Level now, not on the Level itself, so an unloaded level's
	// handler has to be dropped explicitly or it keeps the level's lockables (and their chunks) reachable.
	@SubscribeEvent
	public static void onLevelUnload(LevelEvent.Unload e)
	{
		if (e.getLevel() instanceof Level level)
			LocksLevelServices.clear(level);
	}

	@SubscribeEvent
	public static void onServerStopped(ServerStoppedEvent e)
	{
		LocksLevelServices.clearAll();
		Lock.setMigrationSalt(0L);
		LootValueCalculator.clear();
		GeneratedLockCoordinator.clear();
		GeneratedLockDiagnostics.onServerStopped();
		// Drop the steel snapshot so a stale state never leaks into the next world/server session.
		NativeSteelPolicy.clear();
		DoorBindingReconciler.clear();
		LootrChestLocks.clear();
	}

	/**
	 * Refresh the native-steel compatibility snapshot whenever tags are (re)loaded, and log a single diagnostic
	 * summary. Only the authoritative server-data load recomputes the snapshot and logs; the client packet update
	 * refreshes the snapshot too (so the client-side creative tab reflects the server), but never logs.
	 */
	@SubscribeEvent
	public static void onTagsUpdated(TagsUpdatedEvent e)
	{
		SteelMaterialMode mode = LocksServerConfig.SPEC.isLoaded()
			? LocksServerConfig.STEEL_MATERIAL_MODE.get()
			: SteelMaterialMode.AUTO;
		NativeSteelState state = NativeSteelPolicy.refresh(e.getRegistryAccess(), mode);

		if (e.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD)
			return;

		// After /reload: new loot tables and tags are in place. During the first load there is no server yet; the
		// overworld's LevelEvent.Load covers that case.
		LootValueCalculator.onServerDataReady(ServerLifecycleHooks.getCurrentServer());

		Locks.LOGGER.info("Steel material mode: {}", mode);
		Locks.LOGGER.info("Foreign ingots: {}", state.foreignIngots());
		Locks.LOGGER.info("Foreign nuggets: {}", state.foreignNuggets());
		Locks.LOGGER.info("Foreign ores: {}", state.foreignOres());
		Locks.LOGGER.info("Locks native fallback: ingot={}, nugget={}, oreGeneration={}",
			state.nativeIngotActive(), state.nativeNuggetActive(), state.nativeOreActive());

		if (mode == SteelMaterialMode.EXTERNAL_ONLY)
		{
			List<String> missing = NativeSteelPolicy.missingForms(state);
			if (!missing.isEmpty())
				Locks.LOGGER.warn("Steel Material Mode is EXTERNAL_ONLY but no steel provider supplies: {}. "
					+ "Affected Locks recipes will be uncraftable until a mod/datapack populates the common c: steel tags.", missing);
		}
	}

	// Single registration trigger for ALL chunk loads (disk + freshly generated). The chunk attachment
	// (ChunkLockData.SERIALIZER) is pure chunk-local parsing that may run on an async worker thread (C2ME);
	// moving the parsed lockables into the world-global handler is main-thread-only work, so it is deferred
	// here. Without async chunk mods this runs inline and behaviour is unchanged.
	//
	// ChunkEvent#getChunk is a ChunkAccess in 1.21.1 and the event also fires for ProtoChunks, so the LevelChunk
	// guard the 1.20.1 handler had is kept as-is: a ProtoChunk carries no level index to register into, and its
	// attachment is copied onto the LevelChunk on promotion, which fires this event again.
	@SubscribeEvent
	public static void onChunkLoad(ChunkEvent.Load e)
	{
		if(!(e.getChunk() instanceof LevelChunk ch))
			return;
		Level level = ch.getLevel();
		if(level.isClientSide)
			return; // the client populates its handler from packets, not chunk NBT
		// `ch` IS the live LevelChunk whose load fired this event, and its ChunkLockData was already populated by
		// the attachment serializer on the building thread. Capture both NOW and NEVER re-fetch via a blocking
		// Level#getChunk: under C2ME this handler can fire re-entrantly on the main thread while that thread is
		// draining the chunk executor (BlockableEventLoop#managedBlock), and getChunk(...,FULL,true) would re-park
		// on the very future this thread is in the middle of completing -> permanent hang.
		ChunkLockData storage = ChunkLockData.getExisting(ch);
		if(storage != null)
		{
			int chX = ch.getPos().x, chZ = ch.getPos().z;
			LocksThreadUtil.runOnServerThread(level.getServer(), () ->
			{
				// Non-blocking staleness guard for the deferred (worker -> next-tick) path: the chunk may have unloaded
				// before this task runs. hasChunk == ServerChunkCache#getChunkNow != null (no future await). NEVER call
				// level.getChunk(...) here.
				if(!level.hasChunk(chX, chZ))
					return;
				LocksLevelServices.get(level).registerChunkStorage(ch, storage, false);
				// A lock left over two chests that Lootr has since made independent is split, one lock per chest.
				if(level instanceof ServerLevel serverLevel)
					LootrChestLocks.requestChunk(serverLevel, storage);
			});
		}
		// Generated containers: a freshly generated chunk is queued for its one-time pass, and any decision that was
		// waiting for this chunk is replayed. Chunks read back from disk are never scanned. This also runs for chunks
		// without any lock yet, which are exactly the ones a new-chunk pass may lock.
		if(level instanceof ServerLevel serverLevel)
		{
			boolean newChunk = e.isNewChunk();
			if(serverLevel.getServer().isSameThread())
				GeneratedLockCoordinator.onChunkLoad(serverLevel, ch, newChunk);
			else
			{
				// Async chunk mods (C2ME) can fire this off the server thread. NeoForge creates the bookkeeping attachment
				// lazily and an attachment map is not thread-safe, so the marking moves to the server thread. By then the
				// chunk is fully loaded; one that was unloaded or replaced in that tick is skipped.
				int chX = ch.getPos().x, chZ = ch.getPos().z;
				LocksThreadUtil.runOnServerThread(serverLevel.getServer(), () ->
				{
					if(serverLevel.getChunkSource().getChunkNow(chX, chZ) == ch)
						GeneratedLockCoordinator.onChunkLoad(serverLevel, ch, newChunk);
				});
			}
		}
	}

	@SubscribeEvent
	public static void onServerTick(ServerTickEvent.Post e)
	{
		GeneratedLockCoordinator.tick(e.getServer());
		GeneratedLockDiagnostics.tick();
		DoorBindingReconciler.tick(e.getServer());
		LootrChestLocks.tick(e.getServer());
		// Nothing should ever be left here between ticks; this only guards against a scope abandoned by a crash.
		DoorOperationContext.clearThread();
		CreateCraftingCommit.clearThread();
		CreateVaultLocks.clearThread();
		// Chunk saves reported since the last tick cross deleted records off their tombstones.
		for(ServerLevel level : e.getServer().getAllLevels())
		{
			LockableHandler handler = LocksLevelServices.getExisting(level);
			LockRecordStore store = handler == null ? null : handler.store();
			if(store != null)
				store.drainSaved();
		}
	}

	// Generated locks handed to a chunk that is still being generated live in its lock-storage attachment, which
	// NeoForge saves with the proto chunk and copies to the full chunk on promotion, so a world never loses a lock it
	// already rolled even if the server stops in between. (The 1.20.1 build needed a ChunkDataEvent hook for this.)

	// A chunk written to disk tells the record authority which deleted records it no longer holds a copy of. Only the
	// saved NBT is read here (ChunkMap#save runs it on the server thread, but nothing here depends on that), and the store
	// queues the result for the main thread's next server tick.
	@SubscribeEvent
	public static void onChunkDataSave(ChunkDataEvent.Save e)
	{
		if(!(e.getChunk() instanceof LevelChunk saved) || !(e.getLevel() instanceof ServerLevel level))
			return;
		LockableHandler handler = LocksLevelServices.getExisting(level);
		LockRecordStore store = handler == null ? null : handler.store();
		if(store == null || store.tombstoneCount() == 0)
			return;
		CompoundTag attachments = e.getData().getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
		String key = LocksAttachments.LOCKABLE_STORAGE.getId().toString();
		ListTag records = attachments.contains(key, Tag.TAG_LIST) ? attachments.getList(key, Tag.TAG_COMPOUND) : null;
		store.reportSaved(saved.getPos().toLong(), LockRecordStore.idsIn(records));
	}

	// Zombies (BreakDoorGoal) ask CommonHooks#canEntityDestroy before they start breaking a door, which posts this
	// event. Narrow on purpose: doors only, only while a lock there is locked, and only with Protect Lockables on —
	// the same policy that stops players breaking locked blocks. Unprotected doors behave exactly as vanilla.
	@SubscribeEvent
	public static void onMobDestroyBlock(LivingDestroyBlockEvent e)
	{
		if(!(e.getState().getBlock() instanceof DoorBlock) && DoorAdapterRegistry.adapterFor(e.getState()) == null)
			return;
		Level level = e.getEntity().level();
		if(level.isClientSide || !LocksServerConfig.PROTECT_LOCKABLES.get())
			return;
		if(LocksUtil.locked(level, e.getPos()))
			e.setCanceled(true);
	}

	@SubscribeEvent
	public static void onChunkUnload(ChunkEvent.Unload e)
	{
		if(!(e.getChunk() instanceof LevelChunk ch))
			return;
		Level level = ch.getLevel();
		if(!level.isClientSide)
			GeneratedLockCoordinator.onChunkUnload(level, ch.getPos());
		// getExisting, not get: an unload must never be the thing that creates a handler for this level.
		LockableHandler handler = LocksLevelServices.getExisting(level);
		if(handler == null)
			return;
		ChunkLockData storage = ChunkLockData.getExisting(ch);
		if(storage == null)
			return;
		// Snapshot the storage now: reading the per-chunk map is thread-safe, but the handler mutation must
		// happen on the main thread, and the chunk's attachment may be gone by the time a deferred task runs.
		// A lockable straddling a chunk border is only dropped from the handler once no OTHER chunk it occupies
		// is still loaded — otherwise it vanishes from rendering/sync while a neighbour stays loaded.
		List<Lockable> present = storage.snapshot();
		if(present.isEmpty())
			return;
		int chX = ch.getPos().x, chZ = ch.getPos().z;
		if(level.isClientSide)
		{
			handler.unregisterChunkStorage(chX, chZ, present); // no server thread to defer to client-side
			return;
		}
		LocksThreadUtil.runOnServerThread(level.getServer(), () -> handler.unregisterChunkStorage(chX, chZ, present));
	}

	// Sends a chunk's locks to a player the moment the server sends them the chunk itself. Replaces ChunkMapMixin,
	// whose target (ChunkMap#playerLoadedChunk) no longer exists in 1.21.1. Folded in from LocksChunkSyncEvents.
	@SubscribeEvent
	public static void onChunkSent(ChunkWatchEvent.Sent e)
	{
		ChunkLockData storage = ChunkLockData.getExisting(e.getChunk());
		if(storage == null)
			return;
		// Snapshot (taken under the storage monitor) so iteration can't throw ConcurrentModificationException if
		// the handler/storage is mutated on another path while this player is being synced.
		for(Lockable lkb : storage.snapshot())
			LocksSync.sendTo(e.getPlayer(), new AddLockableToChunkPayload(lkb, e.getChunk()));
	}

	@SubscribeEvent
	public static void onRightClick(PlayerInteractEvent.RightClickBlock e)
	{
		BlockPos pos = e.getPos();
		Level world = e.getLevel();
		Player player = e.getEntity();
		LockableHandler handler = LocksLevelServices.getExisting(world);
		if(handler == null)
			return;
		// A chunk that never held a lock has no storage attached (where Forge always has an empty one). A recognised door
		// block there can still belong to a bound door indexed in a neighbouring chunk, and a Create vault member to a vault
		// whose lock is indexed elsewhere, so only those take the slower path.
		if(handler.getInChunk(pos) == null && (!world.hasChunkAt(pos) || !mayBelongElsewhere(world.getBlockState(pos))))
			return;
		// Every record this click is about, distinct and in record-id order: the ones protecting the block, every lock a
		// garage or big door's own operation would touch, and every lock on any member of a Create vault.
		List<Lockable> intersect = LocksUtil.interactionRecords(world, pos, player, e.getItemStack());
		// Self-heal a chunk-storage <-> world-index divergence before acting on a lock (server only, and only when
		// a lockable is actually here). Door-blocking reads the per-chunk storage, but rendering and the pick
		// minigame read the world index / client mirror. registerChunkStorage is idempotent and sends no packets;
		// it makes every lockable in this chunk the canonical, handler-observed instance (so lock-state changes
		// persist and sync), then we rebuild `intersect` from the now-canonical storage so we operate on those
		// instances. Without this a door could stay blocked by a lock that never reached the index (e.g. a missed
		// sync under async chunk loading), invisible and unpickable.
		LevelChunk lockChunk = null;
		if(!world.isClientSide && !intersect.isEmpty())
		{
			lockChunk = world.getChunkAt(pos);
			ChunkLockData st = ChunkLockData.getExisting(lockChunk);
			if(st != null)
			{
				handler.registerChunkStorage(lockChunk, st, false);
				intersect = LocksUtil.interactionRecords(world, pos, player, e.getItemStack());
			}
		}
		if(intersect.isEmpty())
		{
			// Adventure mode fallback: vanilla ItemStack.useOn() short-circuits when
			// !mayBuild, so LockItem.useOn() never fires. Invoke it directly on the
			// sneak-place gesture so lock placement works without changing gamemode.
			ItemStack held = e.getItemStack();
			if(e.getHand() == InteractionHand.MAIN_HAND
				&& !player.getAbilities().mayBuild
				&& player.isSecondaryUseActive()
				&& held.getItem() instanceof LockItem lockItem)
			{
				UseOnContext ctx = new UseOnContext(player, e.getHand(), e.getHitVec());
				InteractionResult result = lockItem.useOn(ctx);
				if(result != InteractionResult.PASS)
				{
					e.setCanceled(true);
					e.setCancellationResult(result);
				}
			}
			return;
		}
		// PlayerInteractEvent.RightClickBlock fires once per hand. We process only MAIN_HAND
		// and deny block interaction on OFFHAND to prevent double-firing. This is correct even
		// with shields or other offhand items — Forge fires the main-hand event independently.
		// Credentials are main-hand only: an offhand key does nothing here.
		if(e.getHand() != InteractionHand.MAIN_HAND)
		{
			e.setUseBlock(TriState.FALSE);
			return;
		}
		ItemStack stack = e.getItemStack();
		KeyCredentials.Kind kind = KeyCredentials.classify(stack);
		Vec3 clickedAt = e.getHitVec().getLocation();

		// 1. A held credential (the Master Key, a key, a key ring) acts on exactly the records it opens: all of them
		// unlock if any of them is locked, otherwise all of them lock. Records it does not open are left alone.
		KeyUseDecision.Actor held = heldActor(kind, stack);
		if(held != null)
		{
			KeyUseDecision.Outcome outcome = KeyUseDecision.decide(facts(intersect), held);
			if(outcome.acts())
			{
				e.setUseBlock(TriState.FALSE);
				e.setUseItem(TriState.FALSE);
				applyKeyUse(world, pos, player, intersect, outcome);
				consumeClick(e, player);
				return;
			}
		}

		Lockable locked = null;
		for(Lockable lkb : intersect)
			if(lkb.lock.isLocked()) { locked = lkb; break; }
		if(locked != null)
		{
			Lockable lkb = locked;
			boolean yieldToBlock = false;
			e.setUseBlock(TriState.FALSE);
			e.setUseItem(TriState.FALSE);

			// Self-heal the client: push the blocking lock to the interacting player so a desynced or missing
			// client copy re-renders and the pick minigame can resolve it. Bounded to actual blocked interactions.
			if(!world.isClientSide && lockChunk != null && player instanceof ServerPlayer sp)
			{
				LevelChunk syncChunk = lockChunk;
				LocksSync.sendTo(sp, new AddLockableToChunkPayload(lkb, syncChunk));
			}

			if(kind == KeyCredentials.Kind.LOCK_PICK)
			{
				// Lock pick: open lock picking minigame (or auto-pick if enchanted) on the first locked record.
				if(!LockPickItem.canPick(stack, lkb))
				{
					if(world.isClientSide)
						player.displayClientMessage(LockPickItem.TOO_COMPLEX_MESSAGE, true);
				}
				else
				{
					int autoPick = EnchantmentPolicy.level(LocksEnchantments.AUTO_PICK, lkb.stack);
					if(autoPick > 0 && !world.isClientSide && world.getRandom().nextFloat() < autoPick * 0.10f)
					{
						// Auto-Pick triggered: instant unlock without minigame
						LocksUtil.setLocked(world, lkb, false, player);
						world.playSound(null, pos, LocksSoundEvents.LOCK_OPEN.get(), SoundSource.BLOCKS, 1f, 1f);
						LocksUtil.resolveLootTables(world, lkb, player);
					}
					else if(!world.isClientSide)
					{
						openPicking(player, lkb, LockPickingMode.ITEM_BACKED);
					}
				}
			}
			else
			{
				// Awareness: a lock does not apply to the player who placed it. An ordinary click is handed
				// straight to the block and never touches the lock, so the chest or door opens while staying
				// shut to everyone else; sneaking is the one gesture that acts on the lock itself.
				//
				// Both tallies are taken before anything is mutated, so the client and the server decide
				// identically and neither can be steered by the order of the list.
				boolean awarenessHandled = false;
				boolean anyOwnedLocked = false, everyLockedOwned = true;
				for (Lockable l : intersect)
				{
					if (!l.lock.isLocked())
						continue;
					if (LocksUtil.ownsAwareness(l, player))
						anyOwnedLocked = true;
					else
						everyLockedOwned = false;
				}
				if (anyOwnedLocked)
				{
					PassiveLockPolicy.Action action = PassiveLockPolicy.onOwnedLocked(player.isShiftKeyDown(), stack.isEmpty(), everyLockedOwned);
					if (action == PassiveLockPolicy.Action.UNLOCK)
					{
						world.playSound(player, pos, LocksSoundEvents.LOCK_OPEN.get(), SoundSource.BLOCKS, 1f, 1f);
						if (!world.isClientSide)
							for (Lockable l : intersect)
								if (LocksUtil.ownsAwareness(l, player) && l.lock.isLocked())
								{
									// Explicit false, never a toggle: toggling per lockable would LOCK an
									// already-open lock of the player's own that overlaps this block, which is
									// its own endless flip-flop.
									LocksUtil.setLocked(world, l, false, player);
									LocksUtil.resolveLootTables(world, l, player);
								}
						awarenessHandled = true;
					}
					else if (action == PassiveLockPolicy.Action.PASS_THROUGH)
					{
						// The lock is deliberately left alone. resolveLootTables is idempotent and keeps a
						// generated loot chest unpacking on the owner's first access, as it did before.
						if (!world.isClientSide)
							for (Lockable l : intersect)
								if (LocksUtil.ownsAwareness(l, player))
									LocksUtil.resolveLootTables(world, l, player);
						awarenessHandled = true;
						yieldToBlock = true;
					}
					// NONE falls through: somebody else's lock is still shut here, and it is that lock
					// doing the denying.
				}
				if (!awarenessHandled)
				{
					// A worn (Curios) key ring acts only on a lock model the player is deliberately looking at.
					if (wornRingUse(world, pos, player, intersect, clickedAt))
					{
						// handled
					}
					else if(stack.isEmpty() && LocksServerConfig.ALLOW_ITEMLESS_LOCK_PICKING.get())
					{
						// Last resort, after every authorization path above: an empty main hand plays the
						// normal pin minigame with no item when the server allows it. A matching key, held
						// ring, Curios ring or Awareness lock still wins, so a player who can simply open the
						// lock is never forced into the minigame just because her hand is empty.
						//
						// Only an empty hand qualifies. Treating an arbitrary held item as a virtual pick
						// would hijack interactions with food, tools, blocks and other mods' items.
						//
						// This cannot shadow the sneak + empty-hand lock removal further down: that path is
						// only reachable when every lockable here is already unlocked, and this branch only
						// runs while one is locked.
						if(!world.isClientSide)
							openPicking(player, lkb, LockPickingMode.ITEMLESS);
					}
					else
					{
						// No matching item anywhere: rattle (unless Silent enchantment)
						lkb.swing(20);
						// Optional theft punishment: shock the player for interacting with a locked block without a key (off by default)
						ShockingHelper.tryShock(player, lkb.stack, Vec3.atCenterOf(pos), ShockingHelper.Trigger.UNAUTHORIZED_INTERACTION);
						boolean keyBlank = kind == KeyCredentials.Kind.KEY_BLANK;
						if(EnchantmentPolicy.level(LocksEnchantments.SILENT, lkb.stack) == 0)
						{
							world.playSound(player, pos, LocksSoundEvents.LOCK_RATTLE.get(), SoundSource.BLOCKS, 1f, 1f);
							if(world.isClientSide && !keyBlank && LocksClientConfig.DEAF_MODE.get())
								player.displayClientMessage(LOCKED_MESSAGE, true);
						}
						// A blank cannot copy a lock that is already placed — that would let any visitor cut a
						// matching key and defeat the point of the mod. Explain the pre-placement workflow
						// instead of the generic locked message. Nothing is read from or written to either the
						// lock or the stack. Instructional rather than an accessibility fallback, so unlike the
						// deaf-mode hint it always shows; one click fires the event once per side, so there is
						// nothing to rate-limit.
						if(world.isClientSide && keyBlank)
							player.displayClientMessage(KEY_BLANK_PAIRING_MESSAGE, true);
					}
				}
			}

			// The owner cannot stop presenting an Awareness credential, so this click must not be spent
			// purely on the lock or the block could never be opened at all. Hand its own interaction back
			// to vanilla: DEFAULT rather than ALLOW, so a sneak-place still behaves normally, and useItem
			// stays DENY so the click opens the chest or door but can never place or consume what is held.
			// No swing — vanilla swings from the InteractionResult. Returns before the lock-removal branch
			// so one click cannot both open the chest and pry the lock off it.
			if(yieldToBlock)
			{
				e.setUseBlock(TriState.DEFAULT);
				return;
			}

			consumeClick(e, player);
			return;
		}

		// Every lock here is open.
		// No Awareness re-lock branch here on purpose. An owner's plain click already passes through
		// to the block, and sneaking with an empty hand belongs to lock removal below — claiming it
		// here is what made an owner's own lock impossible to take off. Re-lock by picking the lock
		// up and placing it again; a placed lock is locked.
		boolean removalGesture = PassiveLockPolicy.isRemovalGesture(
			LocksServerConfig.ALLOW_REMOVING_LOCKS.get(), player.isShiftKeyDown(), stack.isEmpty());
		// A worn ring relocks only a lock model the player is looking at, so it never relocks a chest as its owner
		// opens it, and it stands aside for the lock-removal gesture instead of swallowing it.
		if(!removalGesture && wornRingUse(world, pos, player, intersect, clickedAt))
		{
			e.setUseBlock(TriState.FALSE);
			e.setUseItem(TriState.FALSE);
			consumeClick(e, player);
			return;
		}
		if(LocksServerConfig.ALLOW_REMOVING_LOCKS.get() && player.isShiftKeyDown() && stack.isEmpty())
		{
			List<Lockable> match = new ArrayList<>(4);
			boolean anyFixed = false;
			for(Lockable lkb : intersect)
				if(!lkb.lock.isLocked())
				{
					if(lkb.removable)
						match.add(lkb);
					else
						anyFixed = true;
				}
			if(match.isEmpty() && !anyFixed)
				return;
			e.setUseBlock(TriState.FALSE);
			player.swing(InteractionHand.MAIN_HAND);
			if(match.isEmpty())
			{
				// A fixed lock (an arena fixture): it can be picked and unlocked like any other, but not taken off.
				if(world.isClientSide)
					player.displayClientMessage(FIXED_LOCK_MESSAGE, true);
				return;
			}
			world.playSound(player, pos, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 0.8f + world.random.nextFloat() * 0.4f);
			if(!world.isClientSide)
				for(Lockable lkb : match)
				{
					world.addFreshEntity(new ItemEntity(world, pos.getX() + 0.5d, pos.getY() + 0.5d, pos.getZ() + 0.5d, lkb.stack.copy()));
					handler.remove(lkb.id);
				}
		}
	}

	private static boolean mayBelongElsewhere(net.minecraft.world.level.block.state.BlockState state)
	{
		return DoorAdapterRegistry.adapterFor(state) != null || CreateVaultLocks.isVault(state);
	}

	// The credentials a held item presents: the Master Key's explicit universal authority, an ordinary key's credential,
	// or a held key ring's validated keys. Null for anything else, including an unpaired or malformed key.
	@javax.annotation.Nullable
	private static KeyUseDecision.Actor heldActor(KeyCredentials.Kind kind, ItemStack stack)
	{
		return switch(kind)
		{
			case MASTER_KEY -> KeyUseDecision.Actor.master();
			case KEY -> KeyCredentials.keyCredential(stack).map(c -> KeyUseDecision.Actor.of(List.of(c))).orElse(null);
			case KEY_RING ->
			{
				var creds = KeyCredentials.ringCredentials(stack);
				yield creds.isEmpty() ? null : KeyUseDecision.Actor.of(creds);
			}
			default -> null;
		};
	}

	private static List<KeyUseDecision.RecordFact> facts(List<Lockable> records)
	{
		List<KeyUseDecision.RecordFact> out = new ArrayList<>(records.size());
		for(Lockable lkb : records)
			out.add(new KeyUseDecision.RecordFact(lkb.id, lkb.lock.isLocked(), lkb.lock.credential));
		return out;
	}

	// A worn Curios key ring: acts, like a held credential, on the records whose lock model the player is aiming at and
	// that one of the worn rings opens. Returns whether it acted.
	private static boolean wornRingUse(Level world, BlockPos pos, Player player, List<Lockable> intersect, Vec3 clickedAt)
	{
		java.util.Set<melonslise.locks.common.key.Credential> worn = CuriosHelper.wornCredentials(player);
		if(worn.isEmpty())
			return false;
		List<Lockable> aimed = new ArrayList<>(2);
		for(Lockable lkb : intersect)
			if(worn.contains(lkb.lock.credential) && CuriosHelper.isAimingAt(player, lkb, clickedAt))
				aimed.add(lkb);
		if(aimed.isEmpty())
			return false;
		KeyUseDecision.Outcome outcome = KeyUseDecision.decide(facts(aimed), KeyUseDecision.Actor.of(worn));
		if(!outcome.acts())
			return false;
		applyKeyUse(world, pos, player, aimed, outcome);
		return true;
	}

	// Applies one key decision: every authorized record is set to the decided state, explicitly, never toggled one by
	// one. One sound per gesture. Unlocking resolves loot tables on the records that actually opened; locking closes doors
	// first and leaves a lock open (with a message) when its door cannot close.
	private static void applyKeyUse(Level world, BlockPos pos, Player player, List<Lockable> records, KeyUseDecision.Outcome outcome)
	{
		List<Lockable> targets = new ArrayList<>(outcome.authorized().size());
		for(Lockable lkb : records)
			if(outcome.authorized().contains(lkb.id) && !targets.contains(lkb))
				targets.add(lkb);
		if(outcome.unlock())
		{
			world.playSound(player, pos, LocksSoundEvents.LOCK_OPEN.get(), SoundSource.BLOCKS, 1f, 1f);
			if(!world.isClientSide)
				for(Lockable l : targets)
				{
					boolean wasLocked = l.lock.isLocked();
					LocksUtil.setLocked(world, l, false, player);
					if(wasLocked)
						LocksUtil.resolveLootTables(world, l, player);
				}
		}
		else
		{
			relockSound(world, pos, player, targets);
			if(!world.isClientSide)
				relockAll(world, pos, player, targets);
		}
	}

	private static void consumeClick(PlayerInteractEvent.RightClickBlock e, Player player)
	{
		player.swing(InteractionHand.MAIN_HAND);
		e.setCancellationResult(InteractionResult.SUCCESS);
		e.setCanceled(true);
	}

	private static boolean relock(Level world, Lockable lkb, Player player)
	{
		LockStateResult result = LocksUtil.setLocked(world, lkb, true, player);
		if(result.succeeded())
			return true;
		player.displayClientMessage(Component.translatable(result.messageKey()), true);
		return false;
	}

	// The close sound of a relock. A bound door (a garage, a big door) can refuse to close, so it gets no optimistic
	// sound on the client: the server plays it for everyone once the door is verified closed (relockAll).
	private static void relockSound(Level world, BlockPos pos, Player player, List<Lockable> targets)
	{
		if(targets.stream().noneMatch(l -> l.binding != null))
			world.playSound(player, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
	}

	private static void relockAll(Level world, BlockPos pos, Player player, List<Lockable> targets)
	{
		boolean anyBound = false, anyRelocked = false;
		for(Lockable l : targets)
		{
			anyBound |= l.binding != null;
			anyRelocked |= relock(world, l, player);
		}
		if(anyBound && anyRelocked)
			world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
	}

	// A garage panel or big-door block placed against a locked bound door would change that door's structure: refused,
	// with a clear message, until every lock on it is open. Unlocked doors may grow; a later relock by someone allowed to
	// lock them adopts the new columns.
	@SubscribeEvent
	public static void onBlockPlaced(BlockEvent.EntityPlaceEvent e)
	{
		// A multi-block placement is never a single new garage panel; and NeoForge also reports the blocks an item
		// changes while it is used as a multi-place, which must not be mistaken for someone extending a door.
		if(e instanceof BlockEvent.EntityMultiPlaceEvent || !(e.getLevel() instanceof Level level) || level.isClientSide)
			return;
		net.minecraft.world.level.block.state.BlockState placed = e.getPlacedBlock();
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(placed);
		if(adapter == null || !adapter.usesBinding() || !DoorLockService.anyLockables(level))
			return;
		BlockPos pos = e.getPos();
		// A change to a block that already belongs to a locked door is that door working, not the door being extended.
		for(Lockable lkb : DoorLockService.locksAt(level, pos))
			if(lkb.binding != null)
				return;
		for(BlockPos n : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1)))
		{
			if(n.equals(pos) || !level.hasChunkAt(n) || !level.getBlockState(n).is(placed.getBlock()))
				continue;
			for(Lockable lkb : DoorLockService.locksAt(level, n))
				if(lkb.binding != null && lkb.lock.isLocked())
				{
					e.setCanceled(true);
					if(e.getEntity() instanceof Player player)
						player.displayClientMessage(Component.translatable(Locks.ID + ".status.door.unlock_first"), true);
					return;
				}
		}
	}

	// Pre, not Post: the 1.20.1 handler ran on TickEvent.Phase.START.
	@SubscribeEvent
	public static void onPlayerTick(PlayerTickEvent.Pre e)
	{
		Player player = e.getEntity();
		// hasData, not getData: polling every player every tick must not attach a Selection to everyone.
		if(!player.hasData(LocksAttachments.SELECTION.get()))
			return;
		Selection select = player.getData(LocksAttachments.SELECTION.get());
		if (select.get() == null)
			return;
		for (ItemStack stack : player.getHandSlots())
			if(LocksTagHelper.isLock(stack))
				return;
		select.set(null);
	}

	// lockedAgainst, not locked: an Awareness lock does not apply to its owner, and since it now never
	// unlocks through ordinary use they would otherwise never be able to break their own block.
	public static boolean canBreakLockable(Player player, BlockPos pos)
	{
		if(!LocksServerConfig.PROTECT_LOCKABLES.get() || player.isCreative())
			return true;
		if(LocksUtil.lockedAgainst(player.level(), pos, player))
			return false;
		// The block a locked door stands on is part of the door's protection: removing it would destroy the door through
		// its own survival rule. Only that block counts, never an arbitrary wall beside the door.
		return !DoorLockService.isProtectedSupport(player.level(), pos, player);
	}

	@SubscribeEvent
	public static void onBlockBreaking(PlayerEvent.BreakSpeed e)
	{
		Optional<BlockPos> optPos = e.getPosition();
		if(optPos.isEmpty())
			return;
		if(!canBreakLockable(e.getEntity(), optPos.get()))
			e.setCanceled(true);
	}

	@SubscribeEvent
	public static void onBlockBreak(BlockEvent.BreakEvent e)
	{
		// Carry On posts a BreakEvent as its pickup gate. When our Carry On compat has already authorized
		// carrying this locked block, let it through instead of vetoing the pickup as an illegal break.
		if(CarryOnCompat.isAuthorizedPickup(e.getPos()))
			return;
		// Dismantling a Create vault member with a wrench (Create posts this event for it) rebuilds the vault: refused while
		// any lock, locked or not, is attached to it. Breaking it outright follows the normal protection rules below.
		Player breaker = e.getPlayer();
		if(breaker != null && breaker.getMainHandItem().is(WRENCHES) && e.getLevel() instanceof Level breakLevel
			&& CreateVaultLocks.refuseStructureChange(breakLevel, e.getPos(), breaker))
		{
			e.setCanceled(true);
			return;
		}
		if(canBreakLockable(e.getPlayer(), e.getPos()))
			return;
		e.setCanceled(true);
		// Optional theft punishment: shock the player for trying to break a protected locked block (off by default).
		// canBreakLockable already exempts creative players, so this only fires in survival.
		if(ShockingHelper.isTriggerEnabled(ShockingHelper.Trigger.BLOCK_BREAK_ATTEMPT))
		{
			Lockable lkb = findLockedAt(e.getPlayer().level(), e.getPos());
			if(lkb != null)
				ShockingHelper.tryShock(e.getPlayer(), lkb.stack, Vec3.atCenterOf(e.getPos()), ShockingHelper.Trigger.BLOCK_BREAK_ATTEMPT);
		}
	}

	private static Lockable findLockedAt(Level world, BlockPos pos)
	{
		LockableHandler handler = LocksLevelServices.getExisting(world);
		if(handler == null)
			return null;
		Int2ObjectMap<Lockable> chunkLockables = handler.getInChunk(pos);
		if(chunkLockables == null)
			return null;
		for(Lockable lkb : chunkLockables.values())
			if(lkb.lock.isLocked() && lkb.covers(pos))
				return lkb;
		return null;
	}
}
