package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Transform;
import melonslise.locks.common.worldgen.GeneratedLocks;
import melonslise.locks.common.worldgen.GenerationConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockGenerationPolicy.TargetKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Decides whether a block is a generated container that may receive a lock, and reads its facts once: the step every
 * pass shares before chance, valuation and selection. Conservative by design: only blocks an adapter claims, with a
 * loot-container block entity (live or pending), an unresolved loot table or trusted stored items, and every switch,
 * exclusion and lockability rule passing. Reads only; never changes the world.
 *
 * <p>Automatic eligibility is kept separate from manual lockability. The generation allow/deny lists never change what
 * players can lock by hand, but a generated lock also requires 'Lockable Blocks' / 'Lockable Tags' to allow the block,
 * so generation never creates a lock players could not have placed.
 */
public final class GeneratedContainerClassifier
{
	private GeneratedContainerClassifier() {}

	/**
	 * A candidate, or the reason there is none. {@code adapter} is the adapter that claimed the block, or null when the
	 * block is not a container generation looks at.
	 */
	public record Classification(@Nullable ContainerCandidate candidate, @Nullable Rejection rejection, String detail,
		@Nullable GeneratedContainerAdapter adapter)
	{
		public boolean discovered()
		{
			return this.adapter != null;
		}
	}

	/**
	 * @param trustStoredItems whether items stored without a loot table may count as generated treasure: only for a
	 *                         chunk that is still generating or has just become complete
	 */
	public static Classification classify(ContainerView view, ServerLevel level, BlockPos pos, GenerationOrigin origin, GenerationConfig config,
		boolean trustStoredItems)
	{
		BlockState state = view.state(pos);
		GeneratedContainerAdapter adapter = ContainerAdapters.find(state);
		if(adapter == null)
			return new Classification(null, Rejection.UNSUPPORTED_TARGET, "not a container that lock generation handles", null);
		ContainerSettings containers = config.containers();
		if(!containers.enabled())
			return reject(adapter, Rejection.DISABLED_CATEGORY, "'Enable Generated Container Locks' is off");
		String disabled = ContainerAdapters.disabledBy(adapter, state, containers);
		if(disabled != null)
			return reject(adapter, Rejection.DISABLED_CATEGORY, disabled);
		TargetKind kind = adapter.kind(state);
		if(!config.settings().enabled(kind))
			return reject(adapter, Rejection.DISABLED_CATEGORY, kind == TargetKind.BARREL ? "'Generate Barrel Locks' is off" : "'Generate Chest Locks' is off");
		if(adapter.trapped(state) && !containers.trappedChests())
			return reject(adapter, Rejection.DISABLED_CATEGORY, "'Generate Trapped Chest Locks' is off");
		if(GeneratedLocks.dimensionExcluded(config, level))
			return reject(adapter, Rejection.EXCLUDED_DIMENSION, "the dimension is on 'Generation Dimension Denylist'");
		if(state.is(LocksBlockTags.GENERATION_BLACKLIST))
			return reject(adapter, Rejection.BLACKLISTED_BLOCK, "the block is in #locks:generation_blacklist");
		String blockId = String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
		if(config.containerBlockDeny().matches(state, blockId))
			return reject(adapter, Rejection.EXCLUDED_BLOCK, "the block is on 'Generated Container Block Denylist'");
		if(!config.containerBlockAllow().isEmpty() && !config.containerBlockAllow().matches(state, blockId))
			return reject(adapter, Rejection.EXCLUDED_BLOCK, "the block is not on 'Generated Container Block Allowlist'");
		if(!LocksServerConfig.canLock(state))
			return reject(adapter, Rejection.NOT_LOCKABLE, "'Lockable Blocks' and 'Lockable Tags' do not allow locking this block");

		// Geometry. World generation only ever offers the owning half; live passes resolve either half to the same target.
		LockTargetResolver.Resolution res = adapter.resolve(view.geometry(), pos,
			origin == GenerationOrigin.WORLDGEN_FEATURE ? LockTargetResolver.Mode.GENERATION : LockTargetResolver.Mode.STRICT);
		BlockPos anchor;
		Cuboid6i footprint;
		Transform transform;
		LockTargetResolver.Kind target;
		boolean partnerVerified = true;
		if(res.ok())
		{
			anchor = res.target().canonical();
			footprint = res.target().bounds();
			transform = res.target().transform();
			target = res.target().kind();
		}
		else if(res.rejection() == Rejection.UNAVAILABLE_CHUNK && ContainerAdapters.isChestShaped(state) && ChestGeometry.owns(state.getValue(ChestBlock.TYPE)))
		{
			// The far half is in a chunk that is not loaded yet. The owning half carries the loot, so the decision can be
			// made now; committing it waits until that chunk is loaded and the pair can be checked.
			Direction facing = state.getValue(ChestBlock.FACING);
			ChestType type = state.getValue(ChestBlock.TYPE);
			anchor = pos.immutable();
			footprint = ChestGeometry.footprint(pos, facing, type);
			transform = Transform.fromDirection(facing, Direction.NORTH);
			target = LockTargetResolver.Kind.DOUBLE_CHEST;
			partnerVerified = false;
		}
		else if(res.rejection() == Rejection.UNAVAILABLE_CHUNK)
			return reject(adapter, Rejection.NEIGHBOR_NOT_READY, "the owning half of this double chest is in a chunk that is not loaded; that chunk decides");
		else
			return reject(adapter, res.rejection(), res.rejection() == Rejection.UNSUPPORTED_GEOMETRY ? "the double chest's other half is missing or does not match"
				: res.rejection() == Rejection.NON_CANONICAL_HALF ? "the other half owns this double chest" : "unsupported container geometry");
		if(!view.isReadable(anchor))
			return reject(adapter, Rejection.NEIGHBOR_NOT_READY, "the owning half of this double chest is in a chunk that cannot be read yet");
		// The same limit manual locks obey. The world-generation hand-off does not go through the handler's own check.
		int maxVolume = LocksServerConfig.SPEC.isLoaded() ? LocksServerConfig.MAX_LOCKABLE_VOLUME.get() : Integer.MAX_VALUE;
		if(footprint.volume() > maxVolume)
			return reject(adapter, Rejection.NOT_LOCKABLE, "the container covers " + footprint.volume() + " blocks, more than 'Max Lockable Volume' (" + maxVolume + ")");

		// Loot facts, from the owning half's live block entity or, failing that, its pending block-entity data.
		BlockState anchorState = anchor.equals(pos) ? state : view.state(anchor);
		BlockEntity live = view.liveBlockEntity(anchor);
		CompoundTag pending = live == null ? view.pendingBlockEntity(anchor) : null;
		ContainerContents contents = adapter.read(anchorState, anchor, live, pending);
		if(contents == null)
		{
			if(live == null && pending == null)
				return reject(adapter, Rejection.BE_NOT_READY, "the container has no block entity or block-entity data yet");
			return reject(adapter, Rejection.UNSUPPORTED_TARGET, "the block entity is not a loot container");
		}
		String table = contents.lootTable();
		boolean hasTable = table != null;
		boolean stored = !hasTable && contents.hasItems();
		boolean treasure = stored && containers.prefilled() && trustStoredItems && adapter.trustsStoredItems();
		boolean tableExcluded = hasTable && LockGenerationPolicy.tableExcluded(config.lootTableDeny().matchesId(table), config.lootTableAllow().isEmpty(),
			config.lootTableAllow().matchesId(table));
		Rejection rejection = LockGenerationPolicy.containerEligibility(config.settings(), kind, false, false, hasTable, tableExcluded, treasure);
		if(rejection == Rejection.NO_LOOT_TABLE)
			return reject(adapter, rejection, !stored ? "no unresolved loot table (already opened, or it never had one) and nothing stored"
				: !containers.prefilled() ? "it holds items but has no loot table, and 'Include Prefilled Containers' is off"
				: !adapter.trustsStoredItems() ? "it holds items but has no loot table; this container type's items are never treated as generated treasure"
				: "it holds items but has no loot table; stored items are only trusted in freshly generated chunks");
		if(rejection == Rejection.EXCLUDED_TABLE)
			return reject(adapter, rejection, "loot table " + table + " is excluded by 'Container Loot Table Denylist' or 'Allowlist'");
		if(rejection != null)
			return reject(adapter, rejection, rejection.id);
		return new Classification(new ContainerCandidate(anchor, footprint, blockId, table, treasure, transform, target, kind, origin, adapter.id(), contents,
			partnerVerified), null, "eligible", adapter);
	}

	private static Classification reject(GeneratedContainerAdapter adapter, Rejection rejection, String detail)
	{
		return new Classification(null, rejection, detail, adapter);
	}
}
