package melonslise.locks.common.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import melonslise.locks.Locks;
import melonslise.locks.common.capability.PendingGeneratedLocks;
import melonslise.locks.common.config.LocksConfig;
import melonslise.locks.common.init.LocksCapabilities;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LootValueCalculator;
import melonslise.locks.common.worldgen.GenerationConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import melonslise.locks.common.worldgen.locks.Completeness;
import melonslise.locks.common.worldgen.locks.ContainerAdapters;
import melonslise.locks.common.worldgen.locks.ContainerCandidate;
import melonslise.locks.common.worldgen.locks.ContainerView;
import melonslise.locks.common.worldgen.locks.GeneratedContainerAdapter;
import melonslise.locks.common.worldgen.locks.GeneratedLockCoordinator;
import melonslise.locks.common.worldgen.locks.GeneratedLockDiagnostics;
import melonslise.locks.common.worldgen.locks.GeneratedLockPolicy;
import melonslise.locks.common.worldgen.locks.GenerationOrigin;
import melonslise.locks.common.worldgen.locks.LootEstimate;
import melonslise.locks.common.worldgen.locks.UnknownLootPolicy;
import melonslise.locks.common.service.LockMutationService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * {@code /locks generation ...}: read-only diagnostics for automatic container locks, under the {@code /locks} root and
 * its permission level 2. None of them loads a chunk, unpacks loot, reveals a combination or key credential, or changes
 * a setting.
 * <ul>
 * <li>{@code inspect <pos>}: what generation sees at one loaded block, and what the new-chunk pass would decide there;</li>
 * <li>{@code stats [dimension]}: the decision counters since the server started;</li>
 * <li>{@code explain-loot <table>}: how one loot table is valued, including entry types without a price.</li>
 * </ul>
 */
public final class LocksGenerationCommands
{
	private static final DynamicCommandExceptionType UNKNOWN_TABLE = new DynamicCommandExceptionType(id -> msg("explain.error.unknown_table", id));

	private static final SuggestionProvider<CommandSourceStack> LOOT_TABLES = (ctx, builder) -> SharedSuggestionProvider.suggestResource(
		ctx.getSource().getServer().getLootData().getKeys(LootDataType.TABLE), builder);

	private LocksGenerationCommands() {}

	public static LiteralArgumentBuilder<CommandSourceStack> node()
	{
		return Commands.literal("generation")
			.then(Commands.literal("inspect")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.executes(LocksGenerationCommands::inspect)))
			.then(Commands.literal("stats")
				.executes(ctx -> stats(ctx, null))
				.then(Commands.argument("dimension", DimensionArgument.dimension())
					.executes(ctx -> stats(ctx, DimensionArgument.getDimension(ctx, "dimension")))))
			.then(Commands.literal("explain-loot")
				.then(Commands.argument("loot_table", ResourceLocationArgument.id())
					.suggests(LOOT_TABLES)
					.executes(LocksGenerationCommands::explainLoot)));
	}

	// ---- inspect ------------------------------------------------------------------------------------------------

	private static int inspect(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		if(!level.isInWorldBounds(pos))
			throw new SimpleCommandExceptionType(Component.translatable(Locks.ID + ".command.error.out_of_world", pos.getX(), pos.getY(), pos.getZ())).create();
		ContainerView.Loaded view = ContainerView.loaded(level);
		LevelChunk chunk = view.chunk(pos.getX() >> 4, pos.getZ() >> 4);
		if(chunk == null)
			throw new SimpleCommandExceptionType(Component.translatable(Locks.ID + ".command.error.unloaded_chunk", pos.getX() >> 4, pos.getZ() >> 4,
				dim(level))).create();
		BlockState state = view.state(pos);
		MutableComponent out = msg("inspect.header", fmt(pos), dim(level), String.valueOf(ForgeRegistries.BLOCKS.getKey(state.getBlock())));
		BlockEntity live = view.liveBlockEntity(pos);
		CompoundTag pending = live == null ? view.pendingBlockEntity(pos) : null;
		if(live != null)
			out.append("\n").append(msg("inspect.block_entity.live", String.valueOf(ForgeRegistries.BLOCK_ENTITY_TYPES.getKey(live.getType()))));
		else if(pending != null)
			out.append("\n").append(msg("inspect.block_entity.pending", pending.getString("id")));
		else
			out.append("\n").append(msg("inspect.block_entity.none"));

		List<Lockable> covering = new ArrayList<>();
		chunk.getCapability(LocksCapabilities.LOCKABLE_STORAGE).ifPresent(st ->
		{
			for(Lockable lkb : st.snapshot())
				if(lkb.covers(pos))
					covering.add(lkb);
		});
		if(!covering.isEmpty())
		{
			List<String> origins = new ArrayList<>();
			for(Lockable lkb : covering)
				origins.add("#" + lkb.id + " " + lkb.origin.id());
			out.append("\n").append(msg("inspect.locks", covering.size(), String.join(", ", origins)));
		}
		PendingGeneratedLocks chunkState = chunk.getCapability(LocksCapabilities.PENDING_GENERATED_LOCKS).orElse(null);
		out.append("\n").append(msg("inspect.chunk", chunk.getPos().x, chunk.getPos().z,
			msg(chunkState != null && chunkState.isFinalizationPending() ? "inspect.chunk.pending" : "inspect.chunk.done"),
			GeneratedLockCoordinator.waitingIn(chunk).size()));

		GeneratedContainerAdapter adapter = ContainerAdapters.find(state);
		if(adapter == null)
		{
			// not_discovered: no block entity, so no pass ever looks here; unsupported_target: a block entity no adapter claims.
			out.append("\n").append(msg("inspect.not_container", (live == null && pending == null ? LockGenerationPolicy.Rejection.NOT_DISCOVERED
				: LockGenerationPolicy.Rejection.UNSUPPORTED_TARGET).id));
			source.sendSuccess(() -> out, false);
			return 0;
		}
		GenerationConfig config = LocksConfig.generation();
		// A dry run of the new-chunk pass, as if this chunk had just been generated. Pure: nothing is committed.
		GeneratedLockCoordinator.Evaluation evaluation = GeneratedLockCoordinator.evaluate(view, level, pos, GenerationOrigin.NEW_CHUNK_FINALIZATION, config, 0L,
			true, bounds -> GeneratedLockCoordinator.hasLockOrWaiting(view, bounds), null);
		ContainerCandidate candidate = evaluation.candidate();
		if(candidate != null)
		{
			out.append("\n").append(msg("inspect.container", adapter.id(), candidate.target().id, LockMutationService.describeBounds(candidate.footprint()),
				candidate.kind().name().toLowerCase(Locale.ROOT)));
			if(candidate.lootTable() != null)
				out.append("\n").append(msg("inspect.loot_table", candidate.lootTable()));
			else
				out.append("\n").append(msg("inspect.no_loot_table", candidate.contents().items().size()));
		}
		else
			out.append("\n").append(msg("inspect.adapter", adapter.id()));
		LootEstimate estimate = evaluation.estimate();
		if(estimate == null && candidate != null && candidate.lootTable() != null)
			estimate = LootValueCalculator.estimate(candidate.lootTable());
		if(estimate != null)
			appendEstimate(out, estimate);
		if(evaluation.locks())
			out.append("\n").append(msg("inspect.would_lock", String.valueOf(ForgeRegistries.ITEMS.getKey(evaluation.lock())), evaluation.detail()));
		else
			out.append("\n").append(msg("inspect.would_skip", evaluation.rejection() == null ? "skipped" : evaluation.rejection().id, evaluation.detail()));
		out.append("\n").append(msg("inspect.footer"));
		source.sendSuccess(() -> out, false);
		return 1;
	}

	// ---- stats --------------------------------------------------------------------------------------------------

	private static int stats(CommandContext<CommandSourceStack> ctx, ServerLevel only)
	{
		CommandSourceStack source = ctx.getSource();
		String filter = only == null ? null : dim(only);
		Map<String, Map<String, Long>> byDimension = new TreeMap<>();
		Map<String, Map<String, Long>> committedByOrigin = new TreeMap<>();
		for(Map.Entry<GeneratedLockDiagnostics.Key, Long> entry : GeneratedLockDiagnostics.snapshot().entrySet())
		{
			GeneratedLockDiagnostics.Key key = entry.getKey();
			if(filter != null && !filter.equals(key.dimension()))
				continue;
			byDimension.computeIfAbsent(key.dimension(), d -> new TreeMap<>()).merge(key.outcome(), entry.getValue(), Long::sum);
			if(GeneratedLockDiagnostics.COMMITTED.equals(key.outcome()) || (GeneratedLockDiagnostics.REPLAYED_PREFIX + GeneratedLockDiagnostics.COMMITTED).equals(key.outcome()))
				committedByOrigin.computeIfAbsent(key.dimension(), d -> new TreeMap<>()).merge(key.origin().id, entry.getValue(), Long::sum);
		}
		String suffix = filter == null ? "" : " (" + filter + ")";
		if(byDimension.isEmpty())
		{
			source.sendSuccess(() -> msg("stats.none", suffix, GeneratedLockCoordinator.queued()), false);
			return 0;
		}
		MutableComponent out = msg("stats.header", suffix, GeneratedLockCoordinator.queued());
		long committedTotal = 0L;
		for(Map.Entry<String, Map<String, Long>> dimension : byDimension.entrySet())
		{
			Map<String, Long> outcomes = new TreeMap<>(dimension.getValue());
			long discovered = take(outcomes, GeneratedLockDiagnostics.DISCOVERED), eligible = take(outcomes, GeneratedLockDiagnostics.ELIGIBLE);
			long committed = take(outcomes, GeneratedLockDiagnostics.COMMITTED) + take(outcomes, GeneratedLockDiagnostics.REPLAYED_PREFIX + GeneratedLockDiagnostics.COMMITTED);
			long staged = take(outcomes, GeneratedLockDiagnostics.STAGED), existing = take(outcomes, LockGenerationPolicy.Rejection.EXISTING_LOCK.id);
			committedTotal += committed;
			out.append("\n").append(msg("stats.dimension", dimension.getKey(), discovered, eligible, committed, staged, existing));
			Map<String, Long> origins = committedByOrigin.get(dimension.getKey());
			if(origins != null && !origins.isEmpty())
				out.append("\n").append(msg("stats.origins", join(origins)));
			if(!outcomes.isEmpty())
				out.append("\n").append(msg("stats.reasons", join(outcomes)));
		}
		source.sendSuccess(() -> out, false);
		return (int) Math.min(Integer.MAX_VALUE, committedTotal);
	}

	private static long take(Map<String, Long> map, String key)
	{
		Long value = map.remove(key);
		return value == null ? 0L : value;
	}

	private static String join(Map<String, Long> counts)
	{
		List<String> parts = new ArrayList<>();
		counts.forEach((k, v) -> parts.add(k + " " + v));
		return String.join(", ", parts);
	}

	// ---- explain-loot -------------------------------------------------------------------------------------------

	private static int explainLoot(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ResourceLocation id = ResourceLocationArgument.getId(ctx, "loot_table");
		LootEstimate estimate = LootValueCalculator.estimate(id);
		if(estimate.basis() == LootEstimate.Basis.MISSING_TABLE)
			throw UNKNOWN_TABLE.create(id.toString());
		MutableComponent out = msg("explain.header", id.toString(), format(estimate.expectedValue()), estimate.completeness().id(),
			msg("explain.basis." + estimate.basis().id));
		appendDetails(out, estimate);
		GenerationConfig config = LocksConfig.generation();
		GeneratedLockPolicy.Decision<Item> decision = GeneratedLockPolicy.select(config.lootScaled(), GeneratedLockPolicy.ValueSource.LOOT_TABLE, estimate,
			config.tiers(), config.randomPool(), config.containers().unknownPolicy(), config.unknownTier(), RandomSource.create(0L));
		boolean specific = estimate.completeness() == Completeness.COMPLETE || config.containers().unknownPolicy() != UnknownLootPolicy.WEIGHTED_RANDOM_LOCK
			|| !config.lootScaled();
		if(!decision.locks())
			out.append("\n").append(msg("explain.outcome.none", decision.rejection() == null ? "" : decision.rejection().id, decision.basis()));
		else if(specific && config.lootScaled())
			out.append("\n").append(msg("explain.outcome.lock", String.valueOf(ForgeRegistries.ITEMS.getKey(decision.lock())), decision.basis()));
		else
			out.append("\n").append(msg("explain.outcome.pool", decision.basis()));
		out.append("\n").append(msg("explain.footer"));
		source.sendSuccess(() -> out, false);
		return (int) Math.min(Integer.MAX_VALUE, Math.floor(estimate.expectedValue()));
	}

	private static void appendEstimate(MutableComponent out, LootEstimate estimate)
	{
		out.append("\n").append(msg("inspect.estimate", format(estimate.expectedValue()), estimate.completeness().id(),
			Math.round(estimate.unknownShare() * 100d), msg("explain.basis." + estimate.basis().id)));
		if(!estimate.unsupportedEntryTypes().isEmpty())
			out.append("\n").append(msg("explain.unsupported", String.join(", ", estimate.unsupportedEntryTypes())));
	}

	private static void appendDetails(MutableComponent out, LootEstimate estimate)
	{
		if(estimate.completeness() != Completeness.COMPLETE)
			out.append("\n").append(msg("explain.unknown_share", Math.round(estimate.unknownShare() * 100d)));
		if(!estimate.unsupportedEntryTypes().isEmpty())
			out.append("\n").append(msg("explain.unsupported", String.join(", ", estimate.unsupportedEntryTypes())));
		if(!estimate.missingReferences().isEmpty())
			out.append("\n").append(msg("explain.missing", String.join(", ", estimate.missingReferences())));
		if(estimate.cyclic())
			out.append("\n").append(msg("explain.cyclic"));
		if(!estimate.assumedTypes().isEmpty())
			out.append("\n").append(msg("explain.assumed", String.join(", ", estimate.assumedTypes())));
	}

	// ---- Formatting ---------------------------------------------------------------------------------------------

	private static MutableComponent msg(String key, Object... args)
	{
		return Component.translatable(Locks.ID + ".command.generation." + key, args);
	}

	private static String format(double value)
	{
		return String.format(Locale.ROOT, "%.1f", value);
	}

	private static String fmt(BlockPos pos)
	{
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}

	private static String dim(ServerLevel level)
	{
		return level.dimension().location().toString();
	}
}
