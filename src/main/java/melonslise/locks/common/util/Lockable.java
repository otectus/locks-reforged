package melonslise.locks.common.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Observable;
import java.util.Observer;

import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.storage.LocksLevelServices;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public class Lockable extends Observable implements Observer
{
	public static class State
	{
		public static final AABB
			VERT_Z_BB = new AABB(-2d / 16d, -3d / 16d, 0.5d / 16d, 2d / 16d, 3d / 16d, 0.5d / 16d),
			// Phase 6: restore LocksUtil.rotateY/rotateX -- inlined verbatim while LocksUtil is parked.
			VERT_X_BB = rotateY(VERT_Z_BB),
			HOR_Z_BB = rotateX(VERT_Z_BB),
			HOR_X_BB = rotateY(HOR_Z_BB);

		private static AABB rotateY(AABB bb)
		{
			return new AABB(bb.minZ, bb.minY, bb.minX, bb.maxZ, bb.maxY, bb.maxX);
		}

		private static AABB rotateX(AABB bb)
		{
			return new AABB(bb.minX, bb.minZ, bb.minY, bb.maxX, bb.maxZ, bb.maxY);
		}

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
			// 1.21.1: Frustum#cubeInFrustum is private; isVisible(AABB) is the public entry point onto it.
			return ch.isVisible(this.bb);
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

	public final Cuboid6i bb;
	public final Lock lock;
	public final Transform tr;
	public final ItemStack stack;
	public final int id;

	public int oldSwingTicks, swingTicks, maxSwingTicks;

	private long cachedStateHash;
	private State cachedState;

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, Level world)
	{
		this(bb, lock, tr, stack, LocksLevelServices.get(world).nextId());
	}

	public Lockable(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, int id)
	{
		this.bb = bb;
		this.lock = lock;
		this.tr = tr;
		this.stack = stack;
		this.id = id;
		lock.addObserver(this);
	}

	public static final String KEY_BB = "Bb", KEY_LOCK = "Lock", KEY_TRANSFORM = "Transform", KEY_STACK = "Stack", KEY_ID = "Id", KEY_VERSION = "Version";

	// Storage format version. Absent means a pre-1.8.0 (Forge 1.20.1) entry whose Stack is still in the old
	// {id, Count, tag} shape -- see LegacyChunkMigration.
	public static final int VERSION = 1;

	public static Lockable fromNbt(HolderLookup.Provider provider, CompoundTag nbt)
	{
		int trIdx = nbt.getByte(KEY_TRANSFORM) & 0xFF;
		Transform[] transforms = Transform.values();
		Transform tr = trIdx < transforms.length ? transforms[trIdx] : transforms[0];
		return new Lockable(Cuboid6i.fromNbt(nbt.getCompound(KEY_BB)), Lock.fromNbt(nbt.getCompound(KEY_LOCK)), tr, ItemStack.parseOptional(provider, nbt.getCompound(KEY_STACK)), nbt.getInt(KEY_ID));
	}

	public static CompoundTag toNbt(HolderLookup.Provider provider, Lockable lkb)
	{
		CompoundTag nbt = new CompoundTag();
		nbt.put(KEY_BB, Cuboid6i.toNbt(lkb.bb));
		nbt.put(KEY_LOCK, Lock.toNbt(lkb.lock));
		nbt.putByte(KEY_TRANSFORM, (byte) lkb.tr.ordinal());
		// saveOptional, not save: save(provider) throws on an empty stack and would abort the whole chunk save.
		nbt.put(KEY_STACK, lkb.stack.saveOptional(provider));
		nbt.putInt(KEY_ID, lkb.id);
		nbt.putInt(KEY_VERSION, VERSION);
		return nbt;
	}

	public static int idFromNbt(CompoundTag nbt)
	{
		return nbt.getInt(KEY_ID);
	}

	// RegistryFriendlyByteBuf is required because ItemStack#writeItem/readItem were removed in 1.21 in favour of
	// the registry-aware stream codecs. §36: the wire form carries no lock combination -- see Lock.STREAM_CODEC.
	private static final StreamCodec<RegistryFriendlyByteBuf, Cuboid6i> BB_STREAM_CODEC =
		StreamCodec.of((buf, bb) -> Cuboid6i.toBuf(buf, bb), Cuboid6i::fromBuf);

	private static final StreamCodec<RegistryFriendlyByteBuf, Transform> TRANSFORM_STREAM_CODEC =
		StreamCodec.of((buf, tr) -> buf.writeEnum(tr), buf -> buf.readEnum(Transform.class));

	public static final StreamCodec<RegistryFriendlyByteBuf, Lockable> STREAM_CODEC = StreamCodec.composite(
		BB_STREAM_CODEC, lkb -> lkb.bb,
		Lock.STREAM_CODEC, lkb -> lkb.lock,
		TRANSFORM_STREAM_CODEC, lkb -> lkb.tr,
		ItemStack.OPTIONAL_STREAM_CODEC, lkb -> lkb.stack,
		ByteBufCodecs.INT, lkb -> lkb.id,
		Lockable::new);

	public static Lockable fromBuf(RegistryFriendlyByteBuf buf)
	{
		return new Lockable(Cuboid6i.fromBuf(buf), Lock.fromBuf(buf), buf.readEnum(Transform.class), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readInt());
	}

	public static void toBuf(RegistryFriendlyByteBuf buf, Lockable lkb)
	{
		Cuboid6i.toBuf(buf, lkb.bb);
		Lock.toBuf(buf, lkb.lock);
		buf.writeEnum(lkb.tr);
		ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, lkb.stack);
		buf.writeInt(lkb.id);
	}

	@Override
	public void update(Observable lock, Object data)
	{
		this.setChanged();
		this.notifyObservers();
		LockItem.setOpen(this.stack, !this.lock.isLocked());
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
				if(intersectsInclusive(union, bb1))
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
			Vec3 point1 = sideCenter(box, side).add(Vec3.atLowerCornerOf(side.getNormal()).scale(0.05d));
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
	// Phase 6: restore LocksUtil.intersectsInclusive/sideCenter -- inlined verbatim while LocksUtil is parked.
	private static boolean intersectsInclusive(AABB bb1, AABB bb2)
	{
		return bb1.minX <= bb2.maxX && bb1.maxX >= bb2.minX && bb1.minY <= bb2.maxY && bb1.maxY >= bb2.minY && bb1.minZ <= bb2.maxZ && bb1.maxZ >= bb2.minZ;
	}

	private static Vec3 sideCenter(AABB bb, Direction side)
	{
		net.minecraft.core.Vec3i dir = side.getNormal();
		return new Vec3((bb.minX + bb.maxX + (bb.maxX - bb.minX) * dir.getX()) * 0.5d, (bb.minY + bb.maxY + (bb.maxY - bb.minY) * dir.getY()) * 0.5d, (bb.minZ + bb.maxZ + (bb.maxZ - bb.minZ) * dir.getZ()) * 0.5d);
	}

}
