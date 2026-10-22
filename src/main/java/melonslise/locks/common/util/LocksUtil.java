package melonslise.locks.common.util;

import java.util.Random;
import java.util.stream.Stream;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;

import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LocksCapabilities;
import net.minecraft.world.entity.Entity;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LockItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import melonslise.locks.mixin.ChestHandlerAccessor;
import melonslise.locks.mixin.ContainerHandlerAccessor;
import net.minecraftforge.common.util.LazyOptional;

public final class LocksUtil
{
	private LocksUtil() {}

	public static void shuffle(byte[] array, Random rng)
	{
		for (int a = array.length - 1; a > 0; --a)
		{
			int index = rng.nextInt(a + 1);
			byte temp = array[index];
			array[index] = array[a];
			array[a] = temp;
		}
	}

	public static boolean chance(RandomSource rng, double ch)
	{
		return ch == 1d || ch != 0d && rng.nextDouble() <= ch;
	}

	public static BlockPos transform(int x, int y, int z, StructurePlaceSettings settings)
	{
		switch(settings.getMirror())
		{
		case LEFT_RIGHT:
			z = -z + 1;
			break;
		case FRONT_BACK:
			x = -x + 1;
			break;
		default:
			break;
		}
		int x1 = settings.getRotationPivot().getX();
		int z1 = settings.getRotationPivot().getZ();
		switch(settings.getRotation())
		{
		case COUNTERCLOCKWISE_90:
			return new BlockPos(x1 - z1 + z, y, x1 + z1 - x + 1);
		case CLOCKWISE_90:
			return new BlockPos(x1 + z1 - z + 1, y, z1 - x1 + x);
		case CLOCKWISE_180:
			return new BlockPos(x1 + x1 - x + 1, y, z1 + z1 - z + 1);
		default:
			return new BlockPos(x, y, z);
		}
	}

	public static AttachFace faceFromDir(Direction dir)
	{
		return dir == Direction.UP ? AttachFace.CEILING : dir == Direction.DOWN ? AttachFace.FLOOR : AttachFace.WALL;
	}

	public static AABB rotateY(AABB bb)
	{
		return new AABB(bb.minZ, bb.minY, bb.minX, bb.maxZ, bb.maxY, bb.maxX);
	}

	public static AABB rotateX(AABB bb)
	{
		return new AABB(bb.minX, bb.minZ, bb.minY, bb.maxX, bb.maxZ, bb.maxY);
	}

	public static boolean intersectsInclusive(AABB bb1, AABB bb2)
	{
		return bb1.minX <= bb2.maxX && bb1.maxX >= bb2.minX && bb1.minY <= bb2.maxY && bb1.maxY >= bb2.minY && bb1.minZ <= bb2.maxZ && bb1.maxZ >= bb2.minZ;
	}

	public static Vec3 sideCenter(AABB bb, Direction side)
	{
		Vec3i dir = side.getNormal();
		return new Vec3((bb.minX + bb.maxX + (bb.maxX - bb.minX) * dir.getX()) * 0.5d, (bb.minY + bb.maxY + (bb.maxY - bb.minY) * dir.getY()) * 0.5d, (bb.minZ + bb.maxZ + (bb.maxZ - bb.minZ) * dir.getZ()) * 0.5d);
	}

	public static Stream<Lockable> intersecting(Level world, BlockPos pos)
	{
		return world.getCapability(LocksCapabilities.LOCKABLE_HANDLER).lazyMap(cap ->
		{
			Int2ObjectMap<Lockable> chunk = cap.getInChunk(pos);
			return chunk != null ? chunk.values().stream().filter(lkb -> lkb.bb.intersects(pos)) : Stream.<Lockable>empty();
		}).orElse(Stream.empty());
	}

	public static boolean locked(Level world, BlockPos pos)
	{
		return intersecting(world, pos).anyMatch(LocksPredicates.LOCKED);
	}

	// Whether this player placed this lock and it carries Awareness. One definition, shared by the
	// interaction handler, break protection and the Carry On compat, so the three cannot drift.
	public static boolean ownsAwareness(Lockable lockable, Player player)
	{
		if(EnchantmentPolicy.level(LocksEnchantments.AWARENESS, lockable.stack) <= 0)
			return false;
		java.util.UUID owner = LockItem.getOwner(lockable.stack);
		return owner != null && owner.equals(player.getUUID());
	}

	// Whether this position is locked AGAINST this particular player: some lock here is shut and is not
	// one of their own Awareness locks. An Awareness lock does not apply to its owner, so it neither
	// blocks their interaction nor protects the block from them.
	//
	// Only player-facing checks use this. Everything without a player behind it — the door guard, the
	// hopper and container capability vetoes, pistons, explosions, redstone — keeps using locked(), so
	// an owner's door still stops villagers.
	public static boolean lockedAgainst(Level world, BlockPos pos, Player player)
	{
		return intersecting(world, pos).anyMatch(lkb -> lkb.lock.isLocked() && !ownsAwareness(lkb, player));
	}

	// Physically closes every open door inside bb and returns how many door leaves it closed. Server-side only.
	//
	// Kept separate from setLocked, and called on EVERY lock-to-locked request rather than only on a
	// state transition, because Lock#setLocked is idempotent: a lock that already reports locked fires
	// no observer, so a door left open underneath it would never close. That idempotence is load-bearing
	// elsewhere (the re-lock branches call setLocked in loops and each redundant call would otherwise
	// dirty chunks and send a packet), so the invariant is enforced here instead.
	//
	// Never force-loads: Level#getBlockState resolves through getChunk(..., true), so each position is
	// gated on the non-blocking hasChunkAt first — same discipline as Lockable#getLockState.
	//
	// Goes through DoorBlock#setOpen rather than writing OPEN directly so vanilla's two-half sync, sound
	// and game event still happen. DoorBlockMixin only refuses open == true, so this is allowed. Closing
	// one half updates the other via updateShape, after which the loop sees it closed and no-ops, so the
	// sound plays once. Changing only the OPEN property keeps the same Block, so ServerLevelMixin's
	// sendBlockUpdated hook early-returns and the lock is not popped.
	//
	// POWERED is cleared as well. A locked door hears no redstone (LevelMixin), so if it kept POWERED=true the unlock
	// below would see "power unchanged" and leave a powered door shut until the power was toggled. With POWERED false
	// the re-evaluation on unlock gives exactly vanilla's response to whatever power is present by then.
	public static int closeDoors(Level world, Cuboid6i bb, @Nullable Entity source)
	{
		if(world.isClientSide)
			return 0;
		int closed = 0;
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			BlockPos at = pos.immutable();
			BlockState state = world.getBlockState(at);
			if(!(state.getBlock() instanceof DoorBlock door))
				continue;
			if(state.getValue(DoorBlock.OPEN))
			{
				door.setOpen(source, world, state, at, false);
				++closed;
				state = world.getBlockState(at);
			}
			if(state.is(door) && state.getValue(DoorBlock.POWERED))
				world.setBlock(at, state.setValue(DoorBlock.POWERED, false), Block.UPDATE_CLIENTS | Block.UPDATE_IMMEDIATE);
		}
		return closed;
	}

	// After an unlock, lets doors, trapdoors and fence gates inside bb react to the redstone they could not hear while
	// locked, exactly as vanilla would to a neighbour change: a powered door opens, an unpowered one stays as it is.
	// Unlocking itself never forces anything open. AIR is passed as the source because DoorBlock ignores updates whose
	// source is a door. Server-side only, and never loads a chunk.
	public static void refreshRedstone(Level world, Cuboid6i bb)
	{
		if(world.isClientSide)
			return;
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			Block block = world.getBlockState(pos).getBlock();
			if(block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock)
			{
				BlockPos at = pos.immutable();
				world.neighborChanged(at, Blocks.AIR, at);
			}
		}
	}

	// The one place a lockable's lock state changes. Enforces "locked implies physically closed" so a
	// door can never stay open under a lock that reports locked. Every unlock/re-lock path routes here.
	//
	// Closes before flipping the lock so no client ever observes locked + open, not even for a tick.
	// Deliberately does not play a sound (each caller owns its own) or resolve loot tables (that stays
	// tied to a real locked-to-unlocked transition at the call sites that own it). source may be null for the console,
	// command blocks and functions. Returns how many door leaves it physically closed.
	public static int setLocked(Level world, Lockable lockable, boolean locked, @Nullable Entity source)
	{
		int closed = locked ? closeDoors(world, lockable.bb, source) : 0;
		boolean wasLocked = lockable.lock.isLocked();
		lockable.lock.setLocked(locked);
		if(wasLocked && !locked)
			refreshRedstone(world, lockable.bb);
		else if(!wasLocked && locked)
			revokeCachedHandlers(world, lockable.bb);
		return closed;
	}

	// The locked-container capability veto only answers NEW lookups. A pipe or other mod that fetched a container's
	// item handler while it was unlocked and kept the LazyOptional would otherwise keep moving items through it. On
	// locking, the container's own item-handler optional is invalidated (well-behaved holders drop it) and replaced
	// by a fresh one, so every later lookup goes through the veto and, once unlocked, simply works again. Only the
	// item-handler optional is touched; other capabilities on the block entity are left alone. Server-side only,
	// never loads a chunk. A mod that cached the resolved handler object itself, not the optional, is out of reach.
	public static void revokeCachedHandlers(Level world, Cuboid6i bb)
	{
		if(world.isClientSide)
			return;
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			BlockEntity be = world.getBlockEntity(pos);
			if(be == null || be.isRemoved())
				continue;
			if(be instanceof ChestHandlerAccessor chest && chest.locks$getChestHandler() != null)
			{
				chest.locks$getChestHandler().invalidate();
				chest.locks$setChestHandler(null);
			}
			if(be instanceof ContainerHandlerAccessor container)
			{
				container.locks$getItemHandler().invalidate();
				container.locks$setItemHandler(LazyOptional.of(container::locks$createUnSidedHandler));
			}
		}
	}

	public static void resolveLootTables(Level level, Lockable lockable, Player player)
	{
		if(level.isClientSide)
			return;
		for(BlockPos pos : lockable.bb.getContainedPos())
		{
			BlockEntity be = level.getBlockEntity(pos);
			if(be == null)
				continue;
			// Skip Lootr block entities — Lootr manages its own per-player loot generation
			if(be.getClass().getName().toLowerCase(java.util.Locale.ROOT).contains("lootr"))
				continue;
			if(be instanceof RandomizableContainerBlockEntity container && container.lootTable != null)
				container.unpackLootTable(player);
		}
	}
}
