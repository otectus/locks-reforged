package melonslise.locks.mixin;

import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.List;

import javax.annotation.Nullable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorTemplates;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.migration.LegacyStacks;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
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
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import melonslise.locks.common.util.LockOrigin;

/**
 * Carries lockables through structure save/load/place (doc 93).
 *
 * The 1.20.1 version kept a single decoded list and read/wrote it directly, which no longer works: an ItemStack
 * cannot be encoded or parsed without a HolderLookup.Provider, and only two of the four hooks have access to one.
 * So the list is captured decoded where a provider exists (fillFromWorld, which gets it off the level) and kept
 * raw where none does (load, which is handed only a HolderGetter of Block); placeInWorld decodes the raw form
 * lazily against the placement level's registries.
 */
@Mixin(StructureTemplate.class)
public class StructureTemplateMixin
{
	@Unique
	private final List<LockableInfo> locks$lockableInfos = new ArrayList<>();

	// Registries captured at capture time, so save() -- which has no provider of its own -- can still encode the
	// stacks it was handed.
	@Unique
	@Nullable
	private RegistryAccess locks$registries;

	// Undecoded "Lockables" list from the last load(), if any. Held raw because load() has no provider.
	@Unique
	@Nullable
	private ListTag locks$rawLockables;

	@Unique
	private static final String locks$KEY_LOCKABLES = "Lockables";

	@Inject(at = @At("HEAD"), method = "fillFromWorld")
	private void fillFromWorld(Level world, BlockPos start, Vec3i size, boolean takeEntities, @Nullable Block toIgnore, CallbackInfo ci)
	{
		if (size.getX() >= 1 && size.getY() >= 1 && size.getZ() >= 1)
		{
			this.locks$lockableInfos.clear();
			this.locks$rawLockables = null;
			this.locks$registries = world.registryAccess();
			LockableHandler handler = LocksLevelServices.getExisting(world);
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
					this.locks$lockableInfos.add(new LockableInfo(relative.bounds(), lkb.lock, lkb.tr, lkb.stack, lkb.id, relative));
					continue;
				}
				Cuboid6i newBB = bb.intersection(lkb.bb).offset(-start.getX(), -start.getY(), -start.getZ());
				this.locks$lockableInfos.add(new LockableInfo(newBB, lkb.lock, lkb.tr, lkb.stack, lkb.id));
			}
		}
	}

	// Second return: ordinal 0 is the early "return false" on an empty palette, ordinal 1 the success path right
	// after addEntitiesToWorld, ordinal 2 the size/content bail-out.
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
		List<LockableInfo> infos = this.locks$decode(level.registryAccess());
		if(infos.isEmpty())
			return;
		LockableHandler handler = LocksLevelServices.get(level);
		// Build the lockables now (so RNG consumption and transforms keep their exact timing), then defer
		// only the handler mutation + packet sync. Without C2ME this runs inline on the server thread and
		// behavior is unchanged; under C2ME it is deferred to the main thread to keep the handler map safe.
		List<Lockable> built = new ArrayList<>();
		for(LockableInfo lkb : infos)
		{
			BlockPos pos1 = LocksUtil.transform(lkb.bb.x1, lkb.bb.y1, lkb.bb.z1, settings);
			BlockPos pos2 = LocksUtil.transform(lkb.bb.x2, lkb.bb.y2, lkb.bb.z2, settings);
			Cuboid6i bb = new Cuboid6i(pos1.getX() + start.getX(), pos1.getY() + start.getY(), pos1.getZ() + start.getZ(), pos2.getX() + start.getX(), pos2.getY() + start.getY(), pos2.getZ() + start.getZ());
			// Every placement gets its own item stack as well as its own Lock. Lock state changes write the stack's Open
			// flag, so placements sharing the template's stack would still share mutable item data.
			ItemStack stack = LocksConfig.RANDOMIZE_LOADED_LOCKS.get() ? LocksConfig.getRandomLock(rng, level.registryAccess()) : lkb.stack.copy();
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
		LocksThreadUtil.runOnServerThread(level.getServer(), () ->
		{
			for(Lockable lkb : built)
				handler.add(lkb);
		});
	}

	@Inject(at = @At("HEAD"), method = "save")
	private void save(CompoundTag nbt, CallbackInfoReturnable<CompoundTag> cir)
	{
		// A template that was loaded rather than captured has no decoded list and no registries; write its list
		// back verbatim so a load/save round trip does not drop the locks.
		if(this.locks$lockableInfos.isEmpty() && this.locks$rawLockables != null)
		{
			nbt.put(locks$KEY_LOCKABLES, this.locks$rawLockables.copy());
			return;
		}
		if(this.locks$registries == null)
			return;
		ListTag list = new ListTag();
		for(LockableInfo lkb : this.locks$lockableInfos)
			list.add(LockableInfo.toNbt(this.locks$registries, lkb));
		nbt.put(locks$KEY_LOCKABLES, list);
	}

	@Inject(at = @At("HEAD"), method = "load")
	private void read(HolderGetter<Block> blockGetter, CompoundTag nbt, CallbackInfo ci)
	{
		this.locks$lockableInfos.clear();
		this.locks$registries = null;
		ListTag list = nbt.getList(locks$KEY_LOCKABLES, Tag.TAG_COMPOUND);
		this.locks$rawLockables = list.isEmpty() ? null : list;
	}

	// Decodes whatever the template is holding. Entries written by 1.20.1 carry no Version tag and still hold an
	// ItemStack in the old {id, Count, tag} shape, so those go through the vanilla item_stack data fixer first,
	// exactly as LegacyChunkMigration does for chunk storage.
	@Unique
	private List<LockableInfo> locks$decode(HolderLookup.Provider provider)
	{
		if(this.locks$rawLockables == null)
			return this.locks$lockableInfos;
		List<LockableInfo> out = new ArrayList<>();
		for(int a = 0, b = this.locks$rawLockables.size(); a < b; ++a)
		{
			CompoundTag entry = this.locks$rawLockables.getCompound(a);
			try
			{
				// One bad entry must never abort the whole placement; a door lock whose binding is unreadable is left out.
				LockableInfo info = LockableInfo.fromNbt(provider, locks$fixStack(entry));
				if(info != null)
					out.add(info);
			}
			catch(Exception e)
			{
				Locks.LOGGER.warn("Skipping unreadable lockable in structure template: {}", e.toString());
			}
		}
		return out;
	}

	@Unique
	private static CompoundTag locks$fixStack(CompoundTag lockable)
	{
		if(lockable.contains(Lockable.KEY_VERSION, Tag.TAG_INT))
			return lockable;
		CompoundTag out = lockable.copy();
		out.put(Lockable.KEY_STACK, LegacyStacks.fix(lockable.getCompound(Lockable.KEY_STACK)));
		return out;
	}
}
