package melonslise.locks.common.worldgen.locks;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.worldgen.LockGenerationPolicy.TargetKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * The generated-container adapters, in the order they are asked: vanilla chests and barrels, Lootr, adapters other
 * mods registered, blocks listed in {@code #locks:barrel_targets}, and finally the modded containers built on the
 * vanilla chest properties or the vanilla barrel. The first adapter that claims a block handles it; whether it is
 * enabled is decided afterwards, so diagnostics can name the switch that kept it out.
 */
public final class ContainerAdapters
{
	private static final String LOOTR = "lootr";

	private ContainerAdapters() {}

	/**
	 * Reads a vanilla-style loot container: a {@link RandomizableContainerBlockEntity}. Its unresolved loot table is read
	 * from the field; only when there is none is the block entity saved, which then cannot unpack anything, to read its
	 * items. Pending NBT is only trusted when the block would create a loot container itself.
	 */
	private abstract static class LootContainerAdapter implements GeneratedContainerAdapter
	{
		private final String id;

		LootContainerAdapter(String id)
		{
			this.id = id;
		}

		@Override
		public String id()
		{
			return this.id;
		}

		@Override
		public ContainerContents read(BlockState state, BlockPos pos, @Nullable BlockEntity live, @Nullable CompoundTag pending)
		{
			if(live != null)
			{
				if(!(live instanceof RandomizableContainerBlockEntity container) || live.isRemoved())
					return null;
				if(container.getLootTable() != null)
					return new ContainerContents(LootIds.qualify(container.getLootTable().location().toString()), List.of());
				return ContainerContents.fromNbt(save(live));
			}
			if(pending == null || !(state.getBlock() instanceof EntityBlock block) || !(block.newBlockEntity(pos, state) instanceof RandomizableContainerBlockEntity))
				return null;
			// "DUMMY" marks a block entity that world generation has not filled in; it carries no data at all.
			return "DUMMY".equals(pending.getString("id")) ? ContainerContents.EMPTY : ContainerContents.fromNbt(pending);
		}
	}

	public static final GeneratedContainerAdapter VANILLA_CHEST = new LootContainerAdapter("locks:vanilla_chest")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return false;
		}

		@Override
		public boolean claims(BlockState state)
		{
			return state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST);
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return TargetKind.CHEST;
		}

		@Override
		public boolean trapped(BlockState state)
		{
			return state.is(Blocks.TRAPPED_CHEST);
		}
	};

	public static final GeneratedContainerAdapter VANILLA_BARREL = new LootContainerAdapter("locks:vanilla_barrel")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return false;
		}

		@Override
		public boolean claims(BlockState state)
		{
			return state.is(Blocks.BARREL);
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return TargetKind.BARREL;
		}
	};

	/**
	 * Lootr's chests, trapped chests and barrels: opt-in ('Include Lootr Containers'). Lootr keeps its table in its own
	 * field and writes it to NBT as {@code LootTable}, so the table is read from the saved data; its shared inventory is
	 * never treated as treasure. Lootr chests are always single targets.
	 */
	public static final GeneratedContainerAdapter LOOTR_CONTAINER = new LootContainerAdapter("locks:lootr")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return true;
		}

		@Override
		public boolean claims(BlockState state)
		{
			return LOOTR.equals(namespace(state)) && (isChestShaped(state) || state.getBlock() instanceof BarrelBlock);
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return isChestShaped(state) ? TargetKind.CHEST : TargetKind.BARREL;
		}

		@Override
		public boolean trapped(BlockState state)
		{
			return state.getBlock() instanceof TrappedChestBlock || state.is(Tags.Blocks.CHESTS_TRAPPED);
		}

		@Override
		public boolean trustsStoredItems()
		{
			return false;
		}

		@Override
		public ContainerContents read(BlockState state, BlockPos pos, @Nullable BlockEntity live, @Nullable CompoundTag pending)
		{
			if(live != null)
				return live instanceof RandomizableContainerBlockEntity && !live.isRemoved() ? ContainerContents.fromNbt(save(live)) : null;
			return super.read(state, pos, null, pending);
		}
	};

	/**
	 * Blocks a datapack listed in {@code #locks:barrel_targets}: single-block loot containers. Membership is an explicit
	 * opt-in, so vanilla blocks listed there are not "modded"; the block entity must still be a loot container.
	 */
	public static final GeneratedContainerAdapter TAGGED_BARREL = new LootContainerAdapter("locks:barrel_targets")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return !"minecraft".equals(namespace(state));
		}

		@Override
		public boolean claims(BlockState state)
		{
			return state.is(LocksBlockTags.BARREL_TARGETS) && !isChestShaped(state);
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return TargetKind.BARREL;
		}
	};

	/** Modded chests with the vanilla chest properties and a loot-container block entity, e.g. wood-variant chests. */
	public static final GeneratedContainerAdapter MODDED_CHEST = new LootContainerAdapter("locks:modded_chest")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return true;
		}

		@Override
		public boolean claims(BlockState state)
		{
			String ns = namespace(state);
			return !"minecraft".equals(ns) && !LOOTR.equals(ns) && isChestShaped(state);
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return TargetKind.CHEST;
		}

		@Override
		public boolean trapped(BlockState state)
		{
			return state.getBlock() instanceof TrappedChestBlock || state.is(Tags.Blocks.CHESTS_TRAPPED);
		}
	};

	/** Modded barrels extending the vanilla barrel. */
	public static final GeneratedContainerAdapter MODDED_BARREL = new LootContainerAdapter("locks:modded_barrel")
	{
		@Override
		public boolean modded(BlockState state)
		{
			return true;
		}

		@Override
		public boolean claims(BlockState state)
		{
			String ns = namespace(state);
			return !"minecraft".equals(ns) && !LOOTR.equals(ns) && state.getBlock() instanceof BarrelBlock;
		}

		@Override
		public TargetKind kind(BlockState state)
		{
			return TargetKind.BARREL;
		}
	};

	private static final List<GeneratedContainerAdapter> REGISTERED = new CopyOnWriteArrayList<>();

	/** Adds another mod's adapter. Ids must be unique; a repeated id is refused and logged. */
	public static boolean register(GeneratedContainerAdapter adapter)
	{
		Objects.requireNonNull(adapter, "adapter");
		String id = Objects.requireNonNull(adapter.id(), "adapter id");
		for(GeneratedContainerAdapter existing : all())
			if(existing.id().equals(id))
			{
				Locks.LOGGER.warn("A generated-container adapter with id '{}' is already registered; the new one was ignored", id);
				return false;
			}
		REGISTERED.add(adapter);
		Locks.LOGGER.info("Registered generated-container adapter '{}'", id);
		return true;
	}

	/** Every adapter in asking order. */
	public static List<GeneratedContainerAdapter> all()
	{
		List<GeneratedContainerAdapter> all = new ArrayList<>(6 + REGISTERED.size());
		all.add(VANILLA_CHEST);
		all.add(VANILLA_BARREL);
		all.add(LOOTR_CONTAINER);
		all.addAll(REGISTERED);
		all.add(TAGGED_BARREL);
		all.add(MODDED_CHEST);
		all.add(MODDED_BARREL);
		return all;
	}

	/** The adapter that handles this block, enabled or not, or null when no adapter claims it. */
	@Nullable
	public static GeneratedContainerAdapter find(BlockState state)
	{
		if(VANILLA_CHEST.claims(state))
			return VANILLA_CHEST;
		if(VANILLA_BARREL.claims(state))
			return VANILLA_BARREL;
		if(LOOTR_CONTAINER.claims(state))
			return LOOTR_CONTAINER;
		for(GeneratedContainerAdapter adapter : REGISTERED)
			if(adapter.claims(state))
				return adapter;
		if(TAGGED_BARREL.claims(state))
			return TAGGED_BARREL;
		if(MODDED_CHEST.claims(state))
			return MODDED_CHEST;
		if(MODDED_BARREL.claims(state))
			return MODDED_BARREL;
		return null;
	}

	/** The switch that keeps an adapter out, or null when it is enabled. */
	@Nullable
	public static String disabledBy(GeneratedContainerAdapter adapter, BlockState state, ContainerSettings settings)
	{
		if(adapter == LOOTR_CONTAINER)
			return settings.lootr() ? null : "'Include Lootr Containers' is off";
		if(adapter.modded(state) && !settings.moddedAdapters())
			return "'Enable Modded Container Adapters' is off";
		return null;
	}

	static boolean isChestShaped(BlockState state)
	{
		return state.hasProperty(ChestBlock.TYPE) && state.hasProperty(ChestBlock.FACING);
	}

	static String namespace(BlockState state)
	{
		ResourceLocation key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
		return key == null ? "" : key.getNamespace();
	}

	/**
	 * A block entity's saved data, which cannot unpack anything. Saving needs registry access in 1.21; a block entity in
	 * a chunk that is still generating has no level yet, so the running server's is used. Null without either.
	 */
	@Nullable
	static CompoundTag save(BlockEntity be)
	{
		HolderLookup.Provider registries = be.getLevel() != null ? be.getLevel().registryAccess()
			: ServerLifecycleHooks.getCurrentServer() != null ? ServerLifecycleHooks.getCurrentServer().registryAccess() : null;
		return registries == null ? null : be.saveWithoutMetadata(registries);
	}
}
