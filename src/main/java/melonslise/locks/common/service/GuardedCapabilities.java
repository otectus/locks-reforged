package melonslise.locks.common.service;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import melonslise.locks.common.util.LockEpoch;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

/**
 * Hands out {@link GuardedItemHandler}s for vanilla container block entities (chests, barrels, hoppers, dispensers,
 * shulker boxes, furnaces, brewing stands): the container's own item-handler capability, wrapped once per underlying
 * optional and invalidated together with it. The guard protects every position the handler covers, so a handler for a
 * double chest is refused as soon as either half is locked. Locks applies the automation rule here: there is no player,
 * so an Awareness owner's lock still counts.
 */
public final class GuardedCapabilities
{
	private GuardedCapabilities() {}

	/** Implemented by the block entity mixins: where a block entity keeps its wrapped optionals. */
	public interface Holder
	{
		Map<LazyOptional<?>, LazyOptional<?>> locks$guardCache();
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	public static LazyOptional guard(BlockEntity be, LazyOptional original)
	{
		if(original == null || !original.isPresent() || !(be instanceof Holder holder))
			return original;
		Map<LazyOptional<?>, LazyOptional<?>> cache = holder.locks$guardCache();
		synchronized(cache)
		{
			LazyOptional<?> cached = cache.get(original);
			if(cached != null && cached.isPresent())
				return cached;
			Object resolved = original.resolve().orElse(null);
			// Already guarded (an override that fell back to the base container's lookup): never wrap twice.
			if(!(resolved instanceof IItemHandler inner) || inner instanceof GuardedItemHandler)
				return original;
			GuardedItemHandler guarded = new GuardedItemHandler(inner, new Protection(be, positions(be)), () -> !be.isRemoved() && original.isPresent());
			LazyOptional<IItemHandler> wrapped = LazyOptional.of(() -> guarded);
			cache.put(original, wrapped);
			original.addListener(o ->
			{
				wrapped.invalidate();
				synchronized(cache)
				{
					cache.remove(o);
				}
			});
			return wrapped;
		}
	}

	/** Fresh, empty guard cache for a block entity mixin. */
	public static Map<LazyOptional<?>, LazyOptional<?>> newCache()
	{
		return new IdentityHashMap<>();
	}

	// The container's own position, plus the other half of a joined chest: the chest's item handler covers both.
	private static List<BlockPos> positions(BlockEntity be)
	{
		List<BlockPos> out = new ArrayList<>(2);
		BlockPos pos = be.getBlockPos().immutable();
		out.add(pos);
		if(be instanceof ChestBlockEntity)
		{
			BlockState state = be.getBlockState();
			if(state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE)
				out.add(pos.relative(ChestBlock.getConnectedDirection(state)).immutable());
		}
		return out;
	}

	/**
	 * Whether the container is locked right now. Answered from the world on the server thread, every time. Another
	 * thread may not read the world, so there the server thread's last answer is used while no lock anywhere has changed
	 * since ({@link LockEpoch}), and the container is refused otherwise.
	 */
	private static final class Protection implements BooleanSupplier
	{
		private record Answer(long epoch, boolean locked) {}

		private final BlockEntity be;
		private final List<BlockPos> positions;
		private volatile Answer last;

		private Protection(BlockEntity be, List<BlockPos> positions)
		{
			this.be = be;
			this.positions = positions;
		}

		@Override
		public boolean getAsBoolean()
		{
			Level level = this.be.getLevel();
			if(level == null || level.isClientSide)
				return false;
			if(level instanceof ServerLevel server && !server.getServer().isSameThread())
			{
				Answer last = this.last;
				return last == null || last.epoch() != LockEpoch.current() || last.locked();
			}
			long epoch = LockEpoch.current();
			// Never load a chunk to answer: the other half of a joined chest lives in a loaded chunk while this one is used.
			List<BlockPos> loaded = new ArrayList<>(this.positions.size());
			for(BlockPos pos : this.positions)
				if(level.hasChunkAt(pos))
					loaded.add(pos);
			boolean locked = LocksUtil.lockedAny(level, loaded);
			Answer last = this.last;
			if(last == null || last.epoch() != epoch || last.locked() != locked)
				this.last = new Answer(epoch, locked);
			return locked;
		}
	}
}
