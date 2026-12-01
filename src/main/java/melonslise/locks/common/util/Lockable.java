package melonslise.locks.common.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Observable;
import java.util.Observer;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.item.LockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

public class Lockable extends Observable implements Observer
{
	public static class State
	{
		public static final AABB
			VERT_Z_BB = new AABB(-2d / 16d, -3d / 16d, 0.5d / 16d, 2d / 16d, 3d / 16d, 0.5d / 16d),
			VERT_X_BB = LocksUtil.rotateY(VERT_Z_BB),
			HOR_Z_BB = LocksUtil.rotateX(VERT_Z_BB),
			HOR_X_BB = LocksUtil.rotateY(HOR_Z_BB);

		public static AABB getBounds(Transform tr)
		{
			return tr.face == AttachFace.WALL ? tr.dir.getAxis() == Direction.Axis.Z ? VERT_Z_BB : VERT_X_BB : tr.dir.getAxis() == Direction.Axis.Z ? HOR_Z_BB : HOR_X_BB;
		}

		public final Vec3 pos;
		public final Transform tr;
		public final AABB bb;

		public State(Vec3 pos, Transform tr)
		{
			this(pos, tr, getBounds(tr).move(pos));
		}

		public State(Vec3 pos, Transform tr, AABB bb)
		{
			this.pos = pos;
			this.tr = tr;
			this.bb = bb;
		}

		@OnlyIn(Dist.CLIENT)
		public boolean inView(Frustum ch)
		{
			return ch.cubeInFrustum(this.bb.minX, this.bb.minY, this.bb.minZ, this.bb.maxX, this.bb.maxY, this.bb.maxZ);
		}

		@OnlyIn(Dist.CLIENT)
		public boolean inRange(Vec3 pos)
		{
			Minecraft mc = Minecraft.getInstance();
			double dist = this.pos.distanceToSqr(pos);
			double max = mc.options.renderDistance().get() * 8;
			return dist < max * max;
		}
	}

	// The broad bounds: the exact protected volume of a plain lock, or only the chunk-indexing bound of a bound door.
	// Changed only through LockableHandler#updateGeometry, which keeps the chunk indexes in step.
	public volatile Cuboid6i bb;
	// Optional door binding. When present, exactly its members are protected; see covers(). Null for every plain lock.
	@Nullable
	public volatile DoorBinding binding;
	// A binding that could not be decoded, kept verbatim so a save never silently drops it. The record falls back to
	// its plain cuboid while this is set.
	@Nullable
	private CompoundTag rawBinding;
	public final Lock lock;
	public final Transform tr;
	public final ItemStack stack;
	// The placed record's identity. Not the key credential: that is lock.id, and two records can share one.
	public final int id;
	// Optional provenance. Server-side only; clients always see LEGACY_UNKNOWN because it is never sent.
	public final LockOrigin origin;
	// Live picking-session generation, bumped by explicit administrative mutations. Never persisted.
	public final LockRevision revision = new LockRevision();
	// Persisted revision of this record's durable state (lock state, combination, geometry, removal policy). It only ever
	// grows, so of two saved copies of one record the newer one is always recognisable. Not the session generation above.
	public volatile long recordRevision;
	// Whether a player may take this lock off with the sneak + empty-hand gesture (and carry it away with Carry On). An
	// administrator can fix an arena lock in place with '/locks ensure ... removable false'; the global 'Allow Removing
	// Locks' still applies on top. Picking and unlocking are unaffected.
	public volatile boolean removable = true;

	public int oldSwingTicks, swingTicks, maxSwingTicks;

	private long cachedStateHash;
	private State cachedState;

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, Level world)
	{
		this(bb, lock, tr, stack, world, LockOrigin.LEGACY_UNKNOWN);
	}

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, Level world, LockOrigin origin)
	{
		this(bb, lock, tr, stack, world.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElseThrow(() -> new IllegalStateException("Lockable handler capability missing")).nextId(), origin);
	}

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, int id)
	{
		this(bb, lock, tr, stack, id, LockOrigin.LEGACY_UNKNOWN);
	}

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, int id, LockOrigin origin)
	{
		this(bb, null, lock, tr, stack, id, origin);
	}

	/** A new record on a door; a null binding is a plain cuboid lock. Allocates the record id from the level. */
	public Lockable(Cuboid6i bb, @Nullable DoorBinding binding, Lock lock, Transform tr, ItemStack stack, Level world, LockOrigin origin)
	{
		this(bb, binding, lock, tr, stack, world.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElseThrow(() -> new IllegalStateException("Lockable handler capability missing")).nextId(), origin);
	}

	public Lockable(Cuboid6i bb, @Nullable DoorBinding binding, Lock lock, Transform tr, ItemStack stack, int id, LockOrigin origin)
	{
		this.bb = binding != null ? binding.bounds() : bb;
		this.binding = binding;
		this.lock = lock;
		this.tr = tr;
		this.stack = stack;
		this.id = id;
		this.origin = origin == null ? LockOrigin.LEGACY_UNKNOWN : origin;
		lock.addObserver(this);
	}

	public static final String KEY_BB = "Bb", KEY_LOCK = "Lock", KEY_TRANSFORM = "Transform", KEY_STACK = "Stack", KEY_ID = "Id", KEY_BINDING = "DoorBinding",
		KEY_REVISION = "Rev", KEY_REMOVABLE = "Removable";

	public static Lockable fromNbt(CompoundTag nbt)
	{
		int trIdx = nbt.getByte(KEY_TRANSFORM) & 0xFF;
		Transform[] transforms = Transform.values();
		Transform tr = trIdx < transforms.length ? transforms[trIdx] : transforms[0];
		Cuboid6i bb = Cuboid6i.fromNbt(nbt.getCompound(KEY_BB));
		DoorBinding binding = null;
		CompoundTag raw = null;
		if(nbt.contains(KEY_BINDING, Tag.TAG_COMPOUND))
		{
			try
			{
				binding = DoorBinding.fromNbt(nbt.getCompound(KEY_BINDING));
			}
			catch(RuntimeException e)
			{
				raw = nbt.getCompound(KEY_BINDING).copy();
				Locks.LOGGER.warn("Lock record {} has an unreadable door binding ({}); keeping its data and its plain bounds", nbt.getInt(KEY_ID), e.getMessage());
			}
		}
		// A binding keeps the stored bounds it was indexed under; they are its broad phase, written from it.
		Lock lock = Lock.fromNbt(nbt.getCompound(KEY_LOCK));
		ItemStack stack = ItemStack.of(nbt.getCompound(KEY_STACK));
		int id = nbt.getInt(KEY_ID);
		// The record's own credential is the authority; an item saved before it was initialized is brought in line.
		LockStacks.reconcile(id, lock, stack);
		Lockable lkb = new Lockable(bb, null, lock, tr, stack, id, LockOrigin.fromNbt(nbt));
		lkb.binding = binding;
		lkb.rawBinding = raw;
		lkb.recordRevision = Math.max(0L, nbt.getLong(KEY_REVISION));
		lkb.removable = !nbt.contains(KEY_REMOVABLE) || nbt.getBoolean(KEY_REMOVABLE);
		return lkb;
	}

	public static CompoundTag toNbt(Lockable lkb)
	{
		CompoundTag nbt = new CompoundTag();
		nbt.put(KEY_BB, Cuboid6i.toNbt(lkb.bb));
		nbt.put(KEY_LOCK, Lock.toNbt(lkb.lock));
		nbt.putByte(KEY_TRANSFORM, (byte) lkb.tr.ordinal());
		nbt.put(KEY_STACK, lkb.stack.serializeNBT());
		nbt.putInt(KEY_ID, lkb.id);
		LockOrigin.toNbt(nbt, lkb.origin);
		if(lkb.recordRevision > 0L)
			nbt.putLong(KEY_REVISION, lkb.recordRevision);
		if(!lkb.removable)
			nbt.putBoolean(KEY_REMOVABLE, false);
		DoorBinding binding = lkb.binding;
		if(binding != null)
			nbt.put(KEY_BINDING, DoorBinding.toNbt(binding));
		else if(lkb.rawBinding != null)
			nbt.put(KEY_BINDING, lkb.rawBinding.copy());
		return nbt;
	}

	public static int idFromNbt(CompoundTag nbt)
	{
		return nbt.getInt(KEY_ID);
	}

	public static Lockable fromBuf(FriendlyByteBuf buf)
	{
		Cuboid6i bb = Cuboid6i.fromBuf(buf);
		Lock lock = Lock.fromBuf(buf);
		Transform tr = buf.readEnum(Transform.class);
		ItemStack stack = buf.readItem();
		int id = buf.readInt();
		DoorBinding binding = buf.readBoolean() ? DoorBinding.fromBuf(buf) : null;
		boolean removable = buf.readBoolean();
		Lockable lkb = new Lockable(bb, null, lock, tr, stack, id, LockOrigin.LEGACY_UNKNOWN);
		lkb.binding = binding;
		lkb.removable = removable;
		return lkb;
	}

	public static void toBuf(FriendlyByteBuf buf, Lockable lkb)
	{
		Cuboid6i.toBuf(buf, lkb.bb);
		Lock.toBuf(buf, lkb.lock);
		buf.writeEnum(lkb.tr);
		buf.writeItem(lkb.stack);
		buf.writeInt(lkb.id);
		DoorBinding binding = lkb.binding;
		buf.writeBoolean(binding != null);
		if(binding != null)
			DoorBinding.toBuf(buf, binding);
		buf.writeBoolean(lkb.removable);
	}

	/**
	 * Whether this record protects exactly this block: inside its cuboid for a plain lock, one of its members for a
	 * bound door. Every lock query (interaction, protection, redstone, containers, pistons, explosions) goes through it.
	 */
	public boolean covers(BlockPos pos)
	{
		if(!this.bb.intersects(pos))
			return false;
		DoorBinding b = this.binding;
		return b == null || b.isMember(pos);
	}

	/** Whether this record and a footprint (a cuboid, or a binding's members) share at least one protected block. */
	public boolean overlaps(Cuboid6i box, @Nullable DoorBinding other)
	{
		if(!this.bb.intersects(box))
			return false;
		DoorBinding mine = this.binding;
		if(mine == null && other == null)
			return true;
		if(mine == null)
			return other.anyMemberIn(this.bb);
		if(other == null)
			return mine.anyMemberIn(box);
		return mine.sharesMember(other);
	}

	public boolean overlaps(Lockable other)
	{
		return this.overlaps(other.bb, other.binding);
	}

	/**
	 * Replaces the binding and the broad bounds together. Only LockableHandler#updateGeometry may call this, since it
	 * moves the record between chunk indexes in the same step. The record's identity, credential, combination, item and
	 * owner never change here.
	 */
	public void setGeometry(Cuboid6i bb, @Nullable DoorBinding binding)
	{
		this.binding = binding;
		this.bb = binding != null ? binding.bounds() : bb;
		this.rawBinding = null;
		this.cachedState = null;
		++this.recordRevision;
	}

	/** Whether this record's footprint reaches into more than one chunk column. */
	public boolean spansChunks()
	{
		Cuboid6i box = this.bb;
		return (box.x1 >> 4) != ((box.x2 - 1) >> 4) || (box.z1 >> 4) != ((box.z2 - 1) >> 4);
	}

	@Override
	public void update(Observable lock, Object data)
	{
		// The stack's Open flag is part of the record's state, so it must already describe the change when observers
		// run: anything an observer reads or serializes while handling the change (the handler, another mod's
		// listener) then sees one consistent snapshot instead of a locked lock on an open stack, or the reverse.
		LockItem.setOpen(this.stack, !this.lock.locked);
		++this.recordRevision;
		this.setChanged();
		this.notifyObservers();
	}

	public void tick()
	{
		this.oldSwingTicks = this.swingTicks;
		if(this.swingTicks > 0)
			--this.swingTicks;
	}

	public void swing(int ticks)
	{
		this.swingTicks = this.oldSwingTicks = this.maxSwingTicks = ticks;
	}

	public State getLockState(Level world)
	{
		DoorBinding door = this.binding;
		if(door != null)
			return this.getDoorLockState(world, door);
		long hash = 0;
		for(BlockPos pos : this.bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				return null;
			hash = hash * 31 + System.identityHashCode(world.getBlockState(pos));
		}
		if(this.cachedState != null && hash == this.cachedStateHash)
			return this.cachedState;
		ArrayList<AABB> boxes = new ArrayList<>(4);
		for(BlockPos pos : this.bb.getContainedPos())
		{
			VoxelShape shape = world.getBlockState(pos).getShape(world, pos);
			if(shape.isEmpty())
				continue;
			AABB bb = shape.bounds();
			bb = bb.move(pos);
			AABB union = bb;
			Iterator<AABB> it = boxes.iterator();
			while(it.hasNext())
			{
				AABB bb1 = it.next();
				if(LocksUtil.intersectsInclusive(union, bb1))
				{
					union = union.minmax(bb1);
					it.remove();
				}
			}
			boxes.add(union);
		}
		if(boxes.isEmpty())
			return null;
		Direction side = this.tr.getCuboidFace();
		Vec3 center = this.bb.sideCenter(side);
		Vec3 point = center;
		double min = -1d;
		for(AABB box : boxes)
		{
			Vec3 point1 = LocksUtil.sideCenter(box, side).add(Vec3.atLowerCornerOf(side.getNormal()).scale(0.05d));
			double dist = center.distanceToSqr(point1);
			if(min != -1d && dist >= min)
				continue;
			point = point1;
			min = dist;
		}
		State state = new State(point, Transform.fromDirection(side, this.tr.dir));
		this.cachedStateHash = hash;
		this.cachedState = state;
		return state;
	}

	/**
	 * Where a bound door shows its lock. Its durable identity may sit high up (the top of a retracting garage column),
	 * so the visible attachment is the lowest present member directly below the anchor: a reachable panel while the door
	 * is closed, the top itself while it is open. Reach checks still run on the server against this point.
	 */
	@Nullable
	private State getDoorLockState(Level world, DoorBinding door)
	{
		BlockPos at = door.anchorPos();
		if(!world.hasChunkAt(at))
			return null;
		for(int n = 0; n < door.memberCount() && door.isMember(at.below()) && world.hasChunkAt(at.below()) && !world.getBlockState(at.below()).isAir(); ++n)
			at = at.below();
		BlockState blockState = world.getBlockState(at);
		long hash = ((long) System.identityHashCode(blockState) * 31L + at.asLong()) * 31L + door.revision;
		if(this.cachedState != null && hash == this.cachedStateHash)
			return this.cachedState;
		VoxelShape shape = blockState.getShape(world, at);
		if(shape.isEmpty())
		{
			at = door.anchorPos();
			shape = world.getBlockState(at).getShape(world, at);
			if(shape.isEmpty())
				return null;
		}
		AABB box = shape.bounds().move(at);
		Direction side = this.tr.getCuboidFace();
		Vec3 point = LocksUtil.sideCenter(box, side).add(Vec3.atLowerCornerOf(side.getNormal()).scale(0.05d));
		State state = new State(point, Transform.fromDirection(side, this.tr.dir));
		this.cachedStateHash = hash;
		this.cachedState = state;
		return state;
	}
}
