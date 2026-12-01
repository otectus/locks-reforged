package melonslise.locks.common.compat.create;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.service.GuardedItemHandler;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.LockEpoch;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Locks on Create item vaults. A vault is one shared inventory spread over up to 81 blocks, so a lock protects the whole
 * vault its controller describes, never a single member:
 * <ul>
 * <li><b>placing</b> a lock on any member locks the complete, verified vault ({@link #resolve}); an incomplete or partly
 * unloaded vault is refused, never narrowed to the clicked block;</li>
 * <li><b>every lock check</b> (keys, picks, break and explosion protection, Carry On, commands) at any member sees every
 * lock attached anywhere on the vault ({@link #attachedAt}), including older locks on a single member;</li>
 * <li><b>automation</b> goes through a guard inside Create's own inventory wrapper that re-checks the lock on every
 * operation, so a funnel, chute, arm or packager holding an old handler stops at once when the vault is locked;</li>
 * <li><b>structure</b>: a vault carrying any lock cannot be extended by an adjacent vault, split by a wrench, or moved by a
 * contraption until the lock is removed.</li>
 * </ul>
 */
public final class CreateVaultLocks
{
	// A vault member can be at most this far from its controller: 3x3x9 along either horizontal axis.
	private static final int REACH_ALONG = VaultGeometry.maxLength(VaultGeometry.MAX_WIDTH) - 1, REACH_ACROSS = VaultGeometry.MAX_WIDTH - 1;

	private CreateVaultLocks() {}

	public static boolean isVault(BlockState state)
	{
		return CreateVaults.isVaultState(state);
	}

	public static int maxLockVolume()
	{
		int configured = LocksServerConfig.SPEC.isLoaded() ? LocksServerConfig.CREATE_MAX_VAULT_LOCK_VOLUME.get() : VaultGeometry.MAX_MEMBERS;
		return Math.max(1, Math.min(VaultGeometry.MAX_MEMBERS, configured));
	}

	// Vault data lives in block entities, which may only be read on the thread that owns the level.
	private static boolean onOwningThread(Level level)
	{
		return !(level instanceof ServerLevel server) || server.getServer().isSameThread();
	}

	// ---- Resolution -------------------------------------------------------------------------------------------------

	/** The complete vault at {@code pos}, verified member by member, or the reason there is none. Loads nothing. */
	public static VaultResolution resolve(Level level, BlockPos pos)
	{
		if(!onOwningThread(level) || !level.hasChunkAt(pos))
			return VaultResolution.UNAVAILABLE;
		if(!CreateVaults.isVaultState(level.getBlockState(pos)))
			return VaultResolution.NOT_A_VAULT;
		if(!CreateCompat.vaultsSupported())
			return VaultResolution.UNSUPPORTED;
		BlockEntity be = level.getBlockEntity(pos);
		if(!CreateVaults.isVaultEntity(be))
			return VaultResolution.UNAVAILABLE;
		BlockPos controllerPos = CreateVaults.controllerOf(be);
		if(controllerPos == null || !level.hasChunkAt(controllerPos))
			return VaultResolution.UNAVAILABLE;
		BlockEntity controller = level.getBlockEntity(controllerPos);
		if(!CreateVaults.isVaultEntity(controller) || !CreateVaults.isController(controller))
			return VaultResolution.INCOMPLETE;
		VaultGeometry.Axis axis = CreateVaults.axisOf(level.getBlockState(controllerPos));
		int width = CreateVaults.width(controller), length = CreateVaults.length(controller);
		if(axis == null || !VaultGeometry.validSize(width, length))
			return VaultResolution.INCOMPLETE;
		VaultGeometry.Membership membership = VaultGeometry.check(controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(), axis, width, length, (x, y, z) ->
		{
			BlockPos p = new BlockPos(x, y, z);
			if(!level.hasChunkAt(p))
				return VaultGeometry.MemberState.UNLOADED;
			BlockState state = level.getBlockState(p);
			if(!CreateVaults.isVaultState(state) || CreateVaults.axisOf(state) != axis)
				return VaultGeometry.MemberState.FOREIGN;
			BlockEntity member = level.getBlockEntity(p);
			return CreateVaults.isVaultEntity(member) && controllerPos.equals(CreateVaults.controllerOf(member)) ? VaultGeometry.MemberState.MEMBER : VaultGeometry.MemberState.FOREIGN;
		});
		return switch(membership)
		{
			case UNAVAILABLE -> VaultResolution.UNAVAILABLE;
			case INCOMPLETE -> VaultResolution.INCOMPLETE;
			case COMPLETE ->
			{
				VaultTopology topology = VaultTopology.of(level.dimension(), controllerPos, axis, width, length);
				yield topology.bounds().intersects(pos) ? VaultResolution.valid(topology) : VaultResolution.INCOMPLETE;
			}
		};
	}

	/** A manual selection must name exactly one whole vault: both corners in the same complete vault. */
	public static VaultResolution resolveSelection(Level level, BlockPos a, BlockPos b)
	{
		VaultResolution first = resolve(level, a);
		if(!first.valid())
			return first.isVault() ? first : new VaultResolution(VaultResolution.Status.INCOMPLETE, null);
		VaultResolution second = resolve(level, b);
		if(!second.valid() || second.topology().fingerprint() != first.topology().fingerprint())
			return new VaultResolution(VaultResolution.Status.INCOMPLETE, null);
		return first;
	}

	/** Whether a manual selection touches a vault through a corner or any block inside it (bounded scan). */
	public static boolean touchesVault(Level level, BlockPos a, BlockPos b, Cuboid6i selection)
	{
		if(!CreateCompat.installed())
			return false;
		if((level.hasChunkAt(a) && isVault(level.getBlockState(a))) || (level.hasChunkAt(b) && isVault(level.getBlockState(b))))
			return true;
		if(selection.volume() > LocksServerConfig.MAX_LOCKABLE_VOLUME.get())
			return false;
		for(BlockPos p : selection.getContainedPos())
			if(level.hasChunkAt(p) && isVault(level.getBlockState(p)))
				return true;
		return false;
	}

	/**
	 * The volume a vault member's shared inventory spans as its controller describes it, without verifying every member
	 * (protection must work while the vault is being rebuilt too). When the controller cannot be read right now, the
	 * largest volume any vault containing {@code pos} could have: a lock check there fails closed, never open.
	 */
	@Nullable
	public static Cuboid6i sharedVolume(Level level, BlockPos pos)
	{
		if(!CreateCompat.installed() || !onOwningThread(level) || !level.hasChunkAt(pos))
			return null;
		BlockState state = level.getBlockState(pos);
		if(!CreateVaults.isVaultState(state))
			return null;
		BlockEntity be = level.getBlockEntity(pos);
		BlockPos controllerPos = CreateVaults.isVaultEntity(be) ? CreateVaults.controllerOf(be) : null;
		if(controllerPos != null && level.hasChunkAt(controllerPos))
		{
			BlockEntity controller = level.getBlockEntity(controllerPos);
			VaultGeometry.Axis axis = CreateVaults.axisOf(level.getBlockState(controllerPos));
			if(CreateVaults.isVaultEntity(controller) && CreateVaults.isController(controller) && axis != null)
			{
				int width = CreateVaults.width(controller), length = CreateVaults.length(controller);
				if(VaultGeometry.validSize(width, length))
				{
					Cuboid6i bounds = VaultGeometry.bounds(controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(), axis, width, length);
					if(bounds.intersects(pos))
						return bounds;
				}
			}
		}
		VaultGeometry.Axis axis = CreateVaults.axisOf(state);
		int ax = axis == VaultGeometry.Axis.X ? REACH_ALONG : REACH_ACROSS, az = axis == VaultGeometry.Axis.Z ? REACH_ALONG : REACH_ACROSS;
		return new Cuboid6i(pos.getX() - ax, pos.getY() - REACH_ACROSS, pos.getZ() - az, pos.getX() + ax + 1, pos.getY() + REACH_ACROSS + 1, pos.getZ() + az + 1);
	}

	// ---- Attached locks ---------------------------------------------------------------------------------------------

	/**
	 * Every lock record attached to the vault {@code pos} belongs to, in record order; empty for anything that is not a
	 * vault member. Never loads a chunk; records reach every chunk they cover, so a lock over the whole vault is found
	 * through any loaded member.
	 */
	public static List<Lockable> attachedAt(Level level, BlockPos pos)
	{
		Cuboid6i shared = sharedVolume(level, pos);
		return shared == null ? List.of() : recordsOverlapping(level, shared);
	}

	public static List<Lockable> recordsOverlapping(Level level, Cuboid6i box)
	{
		LockableHandler handler = LocksLevelServices.getExisting(level);
		if(handler == null)
			return List.of();
		Map<Integer, Lockable> out = new LinkedHashMap<>();
		box.getContainedChunks((x, z) ->
		{
			Int2ObjectMap<Lockable> chunk = handler.getInChunk(new BlockPos(x << 4, 0, z << 4));
			if(chunk != null)
				for(Lockable lkb : chunk.values())
					if(lkb.overlaps(box, null))
						out.putIfAbsent(lkb.id, lkb);
			return false;
		});
		List<Lockable> sorted = new ArrayList<>(out.values());
		sorted.sort((l1, l2) -> Integer.compare(l1.id, l2.id));
		return sorted;
	}

	public static boolean anyLocked(List<Lockable> records)
	{
		for(Lockable lkb : records)
			if(lkb.lock.isLocked())
				return true;
		return false;
	}

	// ---- Placement --------------------------------------------------------------------------------------------------

	/** Why a new lock may not go on this vault, or null. Everything is checked before an item is consumed. */
	@Nullable
	public static Component placementProblem(Level level, VaultTopology vault)
	{
		if(!CreateCompat.vaultsEnabled())
			return Component.translatable(Locks.ID + ".status.vault.unsupported");
		if(vault.memberCount() > maxLockVolume())
			return Component.translatable(Locks.ID + ".status.vault.too_large", vault.size(), maxLockVolume());
		if(!LocksServerConfig.canLock(level, vault.controller()))
			return Component.translatable(Locks.ID + ".status.vault.not_lockable");
		if(!recordsOverlapping(level, vault.bounds()).isEmpty())
			return Component.translatable(Locks.ID + ".status.vault.conflict");
		return null;
	}

	// ---- Structural changes -----------------------------------------------------------------------------------------

	/**
	 * Whether a change to the vault at {@code pos} (a wrench rotation or split, dismantling) must be refused because a
	 * lock is attached to it. Tells the player why. Unlocking alone is not enough: the lock has to come off first.
	 */
	public static boolean refuseStructureChange(Level level, BlockPos pos, @Nullable Player player)
	{
		// Decided on both sides from the same synchronized data, so the client does not predict a change the server refuses.
		if(attachedAt(level, pos).isEmpty())
			return false;
		if(!level.isClientSide && player != null)
			player.displayClientMessage(Component.translatable(Locks.ID + ".status.vault.remove_lock_first"), true);
		return true;
	}

	// Create's vault merging (ConnectivityHandler.formMulti) runs on the server thread; while it does, vault members
	// that carry a lock are invisible to it, so it can neither absorb them into a larger vault nor extend their shared
	// inventory over a newly placed neighbour. The depth survives nested calls and is reset every server tick.
	private static final ThreadLocal<int[]> FORMATION_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

	public static void enterFormation()
	{
		++FORMATION_DEPTH.get()[0];
	}

	public static void exitFormation()
	{
		int[] depth = FORMATION_DEPTH.get();
		if(depth[0] > 0)
			--depth[0];
	}

	public static void clearThread()
	{
		FORMATION_DEPTH.get()[0] = 0;
	}

	/** Whether Create's merge search must not see this vault member: one is forming and this vault carries a lock. */
	public static boolean formationHides(@Nullable BlockEntity part)
	{
		if(FORMATION_DEPTH.get()[0] <= 0 || part == null || part.getLevel() == null || part.getLevel().isClientSide || !CreateVaults.isVaultEntity(part))
			return false;
		return !attachedAt(part.getLevel(), part.getBlockPos()).isEmpty();
	}

	// ---- Inventory guard --------------------------------------------------------------------------------------------

	/** The guard Create's vault inventory is built around; see the class description. */
	public static VaultInventoryGuard guard(BlockEntity controller, IItemHandlerModifiable inner)
	{
		return new VaultInventoryGuard(inner, controller);
	}

	/**
	 * Create's vault inventory with Locks' guard inside Create's own versioned wrapper. It belongs to exactly one vault
	 * topology: once the controller is gone, or Create replaced the capability holder it lives in because the vault was
	 * merged, split or rebuilt, every operation is refused, whatever a consumer still holds. Protection is cached until any lock anywhere
	 * changes ({@link LockEpoch}), so automation asking slot by slot stays cheap.
	 */
	public static final class VaultInventoryGuard extends GuardedItemHandler
	{
		private final BlockEntity controller;
		private final long fingerprint;
		// Create's capability holder (an ICapabilityProvider) the guard was stored in. Create nulls the field and builds a
		// new holder on every rebuild, so a holder that is no longer the controller's means this guard is obsolete.
		@Nullable
		private volatile Object owner;
		private volatile long cachedEpoch = -1L;
		private volatile boolean cachedProtected;

		VaultInventoryGuard(IItemHandlerModifiable inner, BlockEntity controller)
		{
			// Protection and currency are decided by the overrides below, which know the vault.
			super(inner, () -> false, () -> true);
			this.controller = controller;
			this.fingerprint = fingerprintOf(controller);
		}

		/** Ties the guard to the holder Create stores it in; replacing that holder retires the guard. */
		public void attach(@Nullable Object owner)
		{
			this.owner = owner;
		}

		private static long fingerprintOf(BlockEntity controller)
		{
			VaultGeometry.Axis axis = CreateVaults.axisOf(controller.getBlockState());
			return VaultGeometry.fingerprint(controller.getBlockPos().asLong(), axis == null ? VaultGeometry.Axis.X : axis, CreateVaults.width(controller), CreateVaults.length(controller));
		}

		@Override
		public boolean isCurrent()
		{
			Object owner = this.owner;
			return !this.controller.isRemoved() && this.controller.getLevel() != null && (owner == null || CreateVaults.capabilityHolder(this.controller) == owner) && fingerprintOf(this.controller) == this.fingerprint;
		}

		private boolean protectedNow()
		{
			Level level = this.controller.getLevel();
			if(level == null || level.isClientSide)
				return false;
			long epoch = LockEpoch.current();
			if(epoch == this.cachedEpoch)
				return this.cachedProtected;
			// The world may only be read on its own thread. Elsewhere only an answer no lock change has outdated stands
			// (checked above); otherwise the vault stays shut.
			if(!onOwningThread(level))
				return true;
			Cuboid6i shared = sharedVolume(level, this.controller.getBlockPos());
			boolean result = shared != null && anyLocked(recordsOverlapping(level, shared));
			this.cachedProtected = result;
			this.cachedEpoch = epoch;
			return result;
		}

		@Override
		public boolean allowsTransfer()
		{
			return this.isCurrent() && !this.protectedNow();
		}

		@Override
		public int getSlots()
		{
			return this.isCurrent() ? this.inner.getSlots() : 0;
		}

		@Override
		public net.minecraft.world.item.ItemStack getStackInSlot(int slot)
		{
			if(!this.isCurrent() || slot < 0 || slot >= this.inner.getSlots())
				return net.minecraft.world.item.ItemStack.EMPTY;
			net.minecraft.world.item.ItemStack stack = this.inner.getStackInSlot(slot);
			return this.protectedNow() ? stack.copy() : stack;
		}
	}

	// ---- Lock state changes -----------------------------------------------------------------------------------------

	/** Lock state listener: a vault whose lock changed tells Create's waiting consumers to look again. */
	public static void onLockChanged(Level level, Lockable lkb)
	{
		if(level.isClientSide || !CreateCompat.vaultsSupported() || lkb.bb.volume() > VaultGeometry.MAX_MEMBERS * 4)
			return;
		List<BlockPos> bumped = new ArrayList<>(1);
		for(BlockPos pos : lkb.bb.getContainedPos())
		{
			if(!level.hasChunkAt(pos))
				continue;
			BlockEntity be = level.getBlockEntity(pos);
			if(!CreateVaults.isVaultEntity(be))
				continue;
			BlockPos controllerPos = CreateVaults.controllerOf(be);
			if(controllerPos == null || bumped.contains(controllerPos) || !level.hasChunkAt(controllerPos))
				continue;
			BlockEntity controller = level.getBlockEntity(controllerPos);
			if(CreateVaults.isVaultEntity(controller))
			{
				CreateVaults.bumpInventoryVersion(controller);
				bumped.add(controllerPos.immutable());
			}
		}
	}
}
