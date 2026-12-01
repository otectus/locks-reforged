package melonslise.locks.common.util;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorBinding;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public class LockableInfo
{
	public final Cuboid6i bb;
	public final Lock lock;
	public final Transform tr;
	public final ItemStack stack;
	public final int id;
	// A captured door binding in template-relative coordinates, or null for a plain lock.
	@Nullable
	public final DoorBinding binding;

	// The lock and the stack are copied, never aliased: a template captured from the world would otherwise share
	// its Lock object (and its combo array) with the live lockable it was read from, so every placement of that
	// template and the original would all be the same mutable lock.
	public LockableInfo(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, int id)
	{
		this(bb, lock, tr, stack, id, null);
	}

	public LockableInfo(Cuboid6i bb, Lock lock, Transform tr, ItemStack stack, int id, @Nullable DoorBinding binding)
	{
		this.bb = bb;
		this.lock = lock.copy();
		this.tr = tr;
		this.stack = stack.copy();
		this.id = id;
		this.binding = binding;
	}

	public static LockableInfo fromNbt(CompoundTag nbt)
	{
		int trIdx = nbt.getByte(Lockable.KEY_TRANSFORM) & 0xFF;
		Transform[] transforms = Transform.values();
		Transform tr = trIdx < transforms.length ? transforms[trIdx] : transforms[0];
		DoorBinding binding = null;
		if(nbt.contains(Lockable.KEY_BINDING, Tag.TAG_COMPOUND))
		{
			try
			{
				binding = DoorBinding.fromNbt(nbt.getCompound(Lockable.KEY_BINDING));
			}
			catch(RuntimeException e)
			{
				// Without its binding a captured door lock would cover its whole bounding box: leave it out instead.
				Locks.LOGGER.warn("Skipping a structure-template door lock with an unreadable binding: {}", e.getMessage());
				return null;
			}
		}
		Lock lock;
		try
		{
			lock = Lock.fromNbt(nbt.getCompound(Lockable.KEY_LOCK));
		}
		catch(Lock.MalformedCredentialException e)
		{
			// A template lock with no usable credential would be placed with a made-up one: leave it out instead.
			Locks.LOGGER.warn("Skipping a structure-template lock with an unreadable credential: {}", e.getMessage());
			return null;
		}
		return new LockableInfo(Cuboid6i.fromNbt(nbt.getCompound(Lockable.KEY_BB)), lock, tr, ItemStack.of(nbt.getCompound(Lockable.KEY_STACK)), nbt.getInt(Lockable.KEY_ID), binding);
	}

	public static CompoundTag toNbt(LockableInfo lkb)
	{
		CompoundTag nbt = new CompoundTag();
		nbt.put(Lockable.KEY_BB, Cuboid6i.toNbt(lkb.bb));
		nbt.put(Lockable.KEY_LOCK, Lock.toNbt(lkb.lock));
		nbt.putByte(Lockable.KEY_TRANSFORM, (byte) lkb.tr.ordinal());
		nbt.put(Lockable.KEY_STACK, lkb.stack.serializeNBT());
		nbt.putInt(Lockable.KEY_ID, lkb.id);
		if(lkb.binding != null)
			nbt.put(Lockable.KEY_BINDING, DoorBinding.toNbt(lkb.binding));
		return nbt;
	}
}
