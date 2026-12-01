package melonslise.locks.mixin;

import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.List;

import javax.annotation.Nullable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.Locks;
import melonslise.locks.common.capability.ILockableHandler;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorTemplates;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LockableInfo;
import melonslise.locks.common.util.LocksThreadUtil;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.common.util.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import melonslise.locks.common.util.LockOrigin;

@Mixin(StructureTemplate.class)
public class StructureTemplateMixin
{
	private final List<LockableInfo> lockableInfos = new ArrayList<>();

	@Inject(at = @At("HEAD"), method = "fillFromWorld")
	private void fillFromWorld(Level world, BlockPos start, Vec3i size, boolean takeEntities, @Nullable Block toIgnore, CallbackInfo ci)
	{
		if (size.getX() >= 1 && size.getY() >= 1 && size.getZ() >= 1)
		{
			this.lockableInfos.clear();
			ILockableHandler handler = world.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
			if(handler == null)
				return;
			Cuboid6i bb = new Cuboid6i(start, start.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
			// fillFromWorld can run on a C2ME worker thread. Use the handler's synchronized snapshot rather than
			// copying getLoaded() directly: building a copy of the fastutil map while the main thread rehashes it
			// reads a torn backing array -> ArrayIndexOutOfBoundsException ("Index -1"). snapshotLoaded() takes
			// the handler's monitor so the read is consistent with concurrent main-thread mutations.
			for(Lockable lkb : handler.snapshotLoaded())
			{
				if(!lkb.bb.intersects(bb))
					continue;
				DoorBinding binding = lkb.binding;
				if(binding != null)
				{
					// A bound door travels only whole: a template holding part of one exports no lock for it, so a
					// placement can never produce a second, partial copy of a live door lock.
					if(!DoorTemplates.contains(bb, binding))
						continue;
					DoorBinding relative = DoorTemplates.offset(binding, -start.getX(), -start.getY(), -start.getZ());
					this.lockableInfos.add(new LockableInfo(relative.bounds(), lkb.lock.copy(), lkb.tr, lkb.stack.copy(), lkb.id, relative));
					continue;
				}
				Cuboid6i newBB = bb.intersection(lkb.bb).offset(-start.getX(), -start.getY(), -start.getZ());
				this.lockableInfos.add(new LockableInfo(newBB, lkb.lock.copy(), lkb.tr, lkb.stack.copy(), lkb.id));
			}
		}
	}

	// Second return
	@Inject(at = @At(value = "RETURN", ordinal = 1), method = "placeInWorld")
	private void placeInWorld(ServerLevelAccessor world, BlockPos start, BlockPos size, StructurePlaceSettings settings, RandomSource rng, int i, CallbackInfoReturnable<Boolean> cir)
	{
		Level level;
		try
		{
			level = world.getLevel();
		}
		catch(Exception e)
		{
			Locks.LOGGER.warn(world + "#getLevel threw an error! Skipping lockable placement for this template ");
			return;
		}
		ILockableHandler handler = level.getCapability(LocksCapabilities.LOCKABLE_HANDLER).orElse(null);
		if(handler == null)
			return;
		// Build the lockables now (so RNG consumption and transforms keep their exact timing), then defer
		// only the handler mutation + packet sync. Without C2ME this runs inline on the server thread and
		// behavior is unchanged; under C2ME it is deferred to the main thread to keep the handler map safe.
		List<Lockable> built = new ArrayList<>();
		for(LockableInfo lkb : this.lockableInfos)
		{
			BlockPos pos1 = LocksUtil.transform(lkb.bb.x1, lkb.bb.y1, lkb.bb.z1, settings);
			BlockPos pos2 = LocksUtil.transform(lkb.bb.x2, lkb.bb.y2, lkb.bb.z2, settings);
			Cuboid6i bb = new Cuboid6i(pos1.getX() + start.getX(), pos1.getY() + start.getY(), pos1.getZ() + start.getZ(), pos2.getX() + start.getX(), pos2.getY() + start.getY(), pos2.getZ() + start.getZ());
			// Every placement gets its own item stack as well as its own Lock. Lock state changes write the stack's Open
			// flag, so placements sharing the template's stack would still share mutable item data.
			ItemStack stack = LocksConfig.RANDOMIZE_LOADED_LOCKS.get() ? LocksConfig.getRandomLock(rng) : lkb.stack.copy();
			// Never hand out the template's own Lock: reusing it would give every placement of this structure —
			// and the world lock the template was captured from — one shared object and one shared combination.
			// With randomization off the credential is preserved (existing keys keep working), but the pin order
			// is drawn fresh for each placement. Randomized placements are new, independent locks with new credentials.
			Lock lock = LocksConfig.RANDOMIZE_LOADED_LOCKS.get()
				? Lock.from(stack)
				: Lock.generate(lkb.lock.credential, lkb.lock.getLength(), lkb.lock.isLocked(), ThreadLocalRandom.current());
			Transform tr = Transform.fromDirectionAndFace(settings.getRotation().rotate(settings.getMirror().getRotation(lkb.tr.dir).rotate(lkb.tr.dir)), lkb.tr.face, Direction.NORTH);
			// The binding's anchor, controls and members move with the blocks: mirrored, rotated about the pivot, offset.
			DoorBinding binding = lkb.binding == null ? null : DoorTemplates.place(lkb.binding, settings, start);
			// A placed template instance is a new record whatever the captured lock's own origin was: it came from the
			// template, so a later structure respawn may reset it as part of that structure.
			built.add(new Lockable(bb, binding, lock, tr, stack, level, LockOrigin.STRUCTURE_TEMPLATE));
		}
		if(built.isEmpty())
			return;
		ILockableHandler handlerFinal = handler;
		LocksThreadUtil.runOnServerThread(level.getServer(), () ->
		{
			for(Lockable lkb : built)
				handlerFinal.add(lkb);
		});
	}

	private static final String KEY_LOCKABLES = "Lockables";

	@Inject(at = @At("HEAD"), method = "save")
	private void save(CompoundTag nbt, CallbackInfoReturnable<CompoundTag> cir)
	{
		ListTag list = new ListTag();
		for(LockableInfo lkb : this.lockableInfos)
			list.add(LockableInfo.toNbt(lkb));
		nbt.put(KEY_LOCKABLES, list);
	}

	@Inject(at = @At("HEAD"), method = "load")
	private void read(HolderGetter<Block> blockGetter, CompoundTag nbt, CallbackInfo ci)
	{
		this.lockableInfos.clear();
		ListTag list = nbt.getList(KEY_LOCKABLES, Tag.TAG_COMPOUND);
		for(int a = 0, b = list.size(); a < b; ++a)
		{
			LockableInfo info = LockableInfo.fromNbt(list.getCompound(a));
			if(info != null)
				this.lockableInfos.add(info);
		}
	}
}
