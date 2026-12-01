package melonslise.locks.common.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.LockStateResult;
import melonslise.locks.common.compat.create.CreateVaultLocks;
import net.minecraft.world.item.ItemStack;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.network.LocksSync;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import net.minecraft.world.entity.Entity;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LockItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.RandomizableContainer;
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

	/**
	 * Every lock record that protects this block: its cuboid or door binding covers it, or, for a member of a Create
	 * vault, it is attached anywhere on that vault (one shared inventory, so a lock on any member applies to all of them).
	 * Never loads a chunk.
	 */
	public static Stream<Lockable> intersecting(Level world, BlockPos pos)
	{
		LockableHandler handler = LocksLevelServices.getExisting(world);
		if(handler == null)
			return Stream.empty();
		Int2ObjectMap<Lockable> chunk = handler.getInChunk(pos);
		Stream<Lockable> direct = chunk != null ? chunk.values().stream().filter(lkb -> lkb.covers(pos)) : Stream.<Lockable>empty();
		List<Lockable> vault = CreateVaultLocks.attachedAt(world, pos);
		return vault.isEmpty() ? direct : Stream.concat(direct, vault.stream()).distinct();
	}

	/**
	 * The records one click on {@code pos} is about, distinct and ordered by record id so every caller and both sides see
	 * the same order: the ones protecting the block, every lock a garage or big door's own operation would touch, and
	 * every lock attached to a Create vault the block belongs to.
	 */
	public static List<Lockable> interactionRecords(Level world, BlockPos pos, @Nullable Player player, ItemStack held)
	{
		TreeMap<Integer, Lockable> out = new TreeMap<>();
		for(Lockable lkb : DoorLockService.locksForInteraction(world, pos, player, held))
			out.putIfAbsent(lkb.id, lkb);
		for(Lockable lkb : CreateVaultLocks.attachedAt(world, pos))
			out.putIfAbsent(lkb.id, lkb);
		return new ArrayList<>(out.values());
	}

	/** Whether any of these positions is locked (the automation rule: no player, so no Awareness exemption). */
	public static boolean lockedAny(Level world, Iterable<BlockPos> positions)
	{
		for(BlockPos pos : positions)
			if(locked(world, pos))
				return true;
		return false;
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

	// Physically closes every door inside a plain cuboid and clears its POWERED flags. Returns 1 when something was
	// closed, 0 otherwise. Kept for the callers that only want the doors shut (structure respawns, ensure); everything
	// that changes a lock's state goes through setLocked, which reports whether the close actually succeeded.
	//
	// Never force-loads. Each door closes through its own adapter and its own native setter, so vanilla's two-half
	// sync, sounds and game events still happen, and a modded door is never written generically. Changing only OPEN
	// keeps the same Block, so ServerLevelMixin's cleanup is not triggered.
	//
	// POWERED is cleared as well. A locked door hears no redstone (LevelMixin and DoorGuard), so if it kept POWERED=true
	// the unlock below would see "power unchanged" and leave a powered door shut until the power was toggled. With
	// POWERED false the re-evaluation on unlock gives exactly vanilla's response to whatever power is present by then.
	public static int closeDoors(Level world, Cuboid6i bb, @Nullable Entity source)
	{
		if(world.isClientSide)
			return 0;
		LockStateResult result = DoorLockService.closeCuboid(world, bb, source);
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			DoorAdapter adapter = DoorAdapterRegistry.adapterFor(world.getBlockState(pos));
			if(adapter != null)
				adapter.clearPoweredAt(world, pos.immutable());
		}
		return result == LockStateResult.SUCCESS ? 1 : 0;
	}

	// After an unlock, lets doors, trapdoors and fence gates inside bb react to the redstone they could not hear while
	// locked, exactly as vanilla would to a neighbour change: a powered door opens, an unpowered one stays as it is.
	// Unlocking itself never forces anything open. AIR is passed as the source because doors ignore updates whose
	// source is their own kind. Covers modded doors that are not DoorBlocks too. Server-side only, never loads a chunk.
	public static void refreshRedstone(Level world, Cuboid6i bb)
	{
		if(world.isClientSide)
			return;
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			BlockState state = world.getBlockState(pos);
			Block block = state.getBlock();
			if(block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock || DoorAdapterRegistry.adapterFor(state) != null)
			{
				BlockPos at = pos.immutable();
				world.neighborChanged(at, Blocks.AIR, at);
			}
		}
	}

	// The one place a lockable's lock state changes. Enforces "locked implies physically closed": locking first closes
	// every door the lock protects through its adapter and verifies it, and only then flips the lock, so no client ever
	// observes locked + open and a failed close leaves the lock open. Every unlock/re-lock path routes here and must
	// respect the result: on failure nothing changed, nothing was synchronised, and no success may be reported.
	//
	// Deliberately does not play a sound (each caller owns its own) or resolve loot tables (that stays tied to a real
	// locked-to-unlocked transition at the call sites that own it). source may be null for the console, command blocks
	// and functions. Repeated requests are idempotent.
	public static LockStateResult setLocked(Level world, Lockable lockable, boolean locked, @Nullable Entity source)
	{
		return DoorLockService.trySetLocked(world, lockable, locked, source);
	}

	// The locked-container capability veto (LockedContainerCapability) only answers NEW lookups. A pipe or other mod
	// holding a BlockCapabilityCache for one of these blocks would otherwise keep the item handler it resolved while
	// the block was unlocked. Invalidating the block capabilities makes every cache re-query, so later lookups go
	// through the veto and, once unlocked, simply work again. The handler's observer already does this on every lock
	// add, remove and state change; calling it here as well keeps each lock-to-locked path explicit. Server-side only,
	// never loads a chunk. A mod that kept the resolved handler object itself, outside a capability cache, is out of
	// reach.
	public static void revokeCachedHandlers(Level world, Cuboid6i bb)
	{
		LocksSync.invalidateCapabilities(world, bb);
	}

	// The same for one record: a bound door's members, a plain lock's cuboid.
	public static void revokeCachedHandlers(Level world, Lockable lockable)
	{
		LocksSync.invalidateCapabilities(world, lockable);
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
			if(be instanceof RandomizableContainer container && container.getLootTable() != null)
				container.unpackLootTable(player);
		}
	}
}
