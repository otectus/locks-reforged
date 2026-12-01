package melonslise.locks.common.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import melonslise.locks.Locks;
import melonslise.locks.common.storage.ChunkLockData;
import melonslise.locks.common.compat.create.CreateCompat;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.service.LockMutationPolicy;
import melonslise.locks.common.service.LockMutationPolicy.Query;
import melonslise.locks.common.service.LockMutationService;
import melonslise.locks.common.service.LockMutationService.MutationException;
import melonslise.locks.common.service.LockMutationService.Result;
import melonslise.locks.common.service.LockMutationService.Selection;
import melonslise.locks.common.service.LockRegion;
import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import melonslise.locks.common.config.LocksServerConfig;

/**
 * {@code /locks}: coordinate-based lock administration for operators, the server console, command blocks and datapack
 * functions. Permission level 2 for the whole tree, diagnostics included. Full reference: {@code docs/commands.md}.
 *
 * <p>This class only parses, authorizes, calls {@link LockMutationService} and formats. Positions are Brigadier block
 * positions ({@code ~} and {@code ^} relative to the command source) in the source's dimension, so
 * {@code execute in <dimension> run locks ...} selects that dimension and no player is required. A position selects its
 * whole logical target: both halves of a double chest, every block of a Create vault, a door's members.
 *
 * <p>Results for {@code execute store result}: {@code relock}, {@code unlock} and {@code ensure} return the number of
 * distinct lock records that are in the requested state afterwards, counting records that already were, so a repeated
 * reset returns the same number; {@code query} returns a count, where 0 is an ordinary answer. Errors — malformed
 * arguments, nothing to act on, unloaded chunks, out-of-world positions, exceeded budgets, conflicting locks — fail the
 * command and change nothing, which {@code execute store success} records as 0. Feedback is one summary line through the
 * command source, so vanilla's feedback gamerules apply and functions stay quiet.
 */
public final class LocksCommands
{
	public static final int PERMISSION_LEVEL = 2;
	// Operator-facing output stays short even when a position or region holds many records.
	private static final int MAX_LISTED = 8;

	private static final DynamicCommandExceptionType UNKNOWN_ITEM = new DynamicCommandExceptionType(id -> Component.translatable(Locks.ID + ".command.error.unknown_item", id));
	private static final DynamicCommandExceptionType NOT_A_LOCK = new DynamicCommandExceptionType(id -> Component.translatable(Locks.ID + ".command.error.not_a_lock_item", id));

	private static final SuggestionProvider<CommandSourceStack> LOCK_ITEMS = (ctx, builder) -> SharedSuggestionProvider.suggestResource(
		BuiltInRegistries.ITEM.entrySet().stream().filter(e -> e.getValue() instanceof LockItem).map(e -> e.getKey().location()), builder);

	private LocksCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher)
	{
		dispatcher.register(Commands.literal("locks")
			.requires(source -> source.hasPermission(PERMISSION_LEVEL))
			.then(Commands.literal("relock")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.executes(ctx -> relockAt(ctx, false))
					.then(Commands.literal("keep").executes(ctx -> relockAt(ctx, false)))
					.then(Commands.literal("reroll").executes(ctx -> relockAt(ctx, true)))))
			.then(Commands.literal("unlock")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.executes(LocksCommands::unlockAt)))
			.then(Commands.literal("query")
				.then(predicates(Commands.argument("pos", BlockPosArgument.blockPos()), LocksCommands::query)))
			.then(Commands.literal("info")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.executes(LocksCommands::info)))
			.then(Commands.literal("area")
				.then(Commands.literal("relock")
					.then(Commands.argument("from", BlockPosArgument.blockPos())
						.then(Commands.argument("to", BlockPosArgument.blockPos())
							.executes(ctx -> areaRelock(ctx, false))
							.then(Commands.literal("keep").executes(ctx -> areaRelock(ctx, false)))
							.then(Commands.literal("reroll").executes(ctx -> areaRelock(ctx, true))))))
				.then(Commands.literal("unlock")
					.then(Commands.argument("from", BlockPosArgument.blockPos())
						.then(Commands.argument("to", BlockPosArgument.blockPos())
							.executes(LocksCommands::areaUnlock))))
				.then(Commands.literal("query")
					.then(Commands.argument("from", BlockPosArgument.blockPos())
						.then(predicates(Commands.argument("to", BlockPosArgument.blockPos()), LocksCommands::areaQuery))))
				.then(Commands.literal("preview")
					.then(Commands.argument("from", BlockPosArgument.blockPos())
						.then(Commands.argument("to", BlockPosArgument.blockPos())
							.executes(LocksCommands::areaPreview)))))
			.then(Commands.literal("ensure")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.then(Commands.argument("lock_item", ResourceLocationArgument.id())
						.suggests(LOCK_ITEMS)
						.executes(ctx -> ensure(ctx, null))
						.then(Commands.literal("removable")
							.then(Commands.argument("removable", BoolArgumentType.bool())
								.executes(ctx -> ensure(ctx, BoolArgumentType.getBool(ctx, "removable"))))))))
			.then(LocksGenerationCommands.node())
			.then(LocksDoorCommands.node()
				.then(Commands.literal("create").executes(LocksCommands::inspectCreate))));
	}

	@FunctionalInterface
	private interface QueryCommand
	{
		int run(CommandContext<CommandSourceStack> ctx, Query query) throws CommandSyntaxException;
	}

	// The optional predicate of a query: locked (the default), unlocked, present; exists and count are kept from 1.8.0.
	private static <T extends ArgumentBuilder<CommandSourceStack, T>> T predicates(T node, QueryCommand command)
	{
		node.executes(ctx -> command.run(ctx, Query.LOCKED));
		for(Query query : Query.values())
			node.then(Commands.literal(query.name().toLowerCase(Locale.ROOT)).executes(ctx -> command.run(ctx, query)));
		return node;
	}

	// ---- Point commands -----------------------------------------------------------------------------------------

	private static int relockAt(CommandContext<CommandSourceStack> ctx, boolean reroll) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		try
		{
			Selection selection = LockMutationService.selectAt(level, pos, true);
			if(selection.records().isEmpty())
				throw failure(msg("error.no_lock", fmt(pos), dim(level)));
			Result result = LockMutationService.relock(level, selection.records(), reroll, source.getEntity());
			source.sendSuccess(() -> msg(reroll ? "relock.rerolled" : "relock.success", result.matched(), result.changed(), fmt(pos), dim(level)), true);
			return result.matched();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int unlockAt(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		try
		{
			Selection selection = LockMutationService.selectAt(level, pos, true);
			if(selection.records().isEmpty())
				throw failure(msg("error.no_lock", fmt(pos), dim(level)));
			Result result = LockMutationService.unlock(level, selection.records(), source.getEntity());
			source.sendSuccess(() -> msg("unlock.success", result.matched(), result.changed(), fmt(pos), dim(level)), true);
			return result.matched();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int query(CommandContext<CommandSourceStack> ctx, Query query) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		try
		{
			Selection selection = LockMutationService.selectAt(level, pos, false);
			int answer = LockMutationPolicy.query(query, states(selection.records()));
			source.sendSuccess(() -> msg("query.result", query.name().toLowerCase(Locale.ROOT), fmt(pos), dim(level), answer), false);
			return answer;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static List<Boolean> states(List<Lockable> records)
	{
		List<Boolean> states = new ArrayList<>(records.size());
		for(Lockable lkb : records)
			states.add(lkb.lock.isLocked());
		return states;
	}

	private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		if(!level.isInWorldBounds(pos))
			throw failure(Component.translatable(Locks.ID + ".command.error.out_of_world", pos.getX(), pos.getY(), pos.getZ()));
		if(!level.hasChunkAt(pos))
			throw failure(Component.translatable(Locks.ID + ".command.error.unloaded_chunk", pos.getX() >> 4, pos.getZ() >> 4, dim(level)));
		// A diagnostic explains availability problems instead of failing on them.
		LockMutationService.Target target = LockMutationService.resolveTarget(level, pos);
		MutableComponent out = msg("info.target", target.kind(), LockMutationService.describeBounds(target.bounds()), fmt(pos), dim(level));
		if(target.vault() != null)
			out.append("\n").append(msg("info.vault", target.vault().size(), target.vault().memberCount(), fmt(target.vault().controller()), target.vault().axis().name().toLowerCase(Locale.ROOT)));
		if(target.problem() != null)
			out.append("\n").append(msg("info.problem", target.problem()));
		List<Lockable> records;
		try
		{
			// When part of the target is not loaded, still show what protects this very block.
			records = target.available() ? LockMutationService.selectAt(level, pos, false).records() : LockMutationService.recordsCovering(level, pos);
		}
		catch(MutationException e)
		{
			records = List.of();
			out.append("\n").append(e.message.copy().withStyle(ChatFormatting.RED));
		}
		int described = Math.min(records.size(), MAX_LISTED);
		out.append("\n").append(msg("info.header", records.size(), states(records).stream().filter(Boolean::booleanValue).count()));
		for(int i = 0; i < described; ++i)
			out.append("\n").append(describe(level, records.get(i), target));
		if(records.size() > described)
			out.append("\n").append(msg("info.more", records.size() - described));
		int quarantined = quarantinedAt(level, pos);
		if(quarantined > 0)
			out.append("\n").append(msg("info.quarantined", quarantined).withStyle(ChatFormatting.GOLD));
		source.sendSuccess(() -> out, false);
		return records.size();
	}

	// Diagnostics without secrets: never the pin order, the key credential, the salt, the serialized stack or an
	// owner's UUID. The record number is the placed record's identity, which is not the key's credential.
	private static MutableComponent describe(ServerLevel level, Lockable lkb, LockMutationService.Target target)
	{
		ResourceLocation item = BuiltInRegistries.ITEM.getKey(lkb.stack.getItem());
		boolean loaded = lkb.bb.getContainedChunks((x, z) -> level.getChunkSource().getChunkNow(x, z) == null);
		String kind = !loaded ? "unloaded" : target.vault() != null && lkb.bb.equals(target.vault().bounds()) ? "create_vault" : LockTargetResolver.classify(level, lkb.bb).id;
		String coverage = coversWhole(lkb, target) ? "whole" : "partial";
		String format = lkb.lock.credential instanceof Credential.Modern ? "uuid" : "legacy";
		MutableComponent line = msg("info.record", lkb.id, String.valueOf(item), lkb.lock.getLength(),
			msg(lkb.lock.isLocked() ? "info.locked" : "info.unlocked"), kind, lkb.origin.id(), LockMutationService.describeBounds(lkb.bb));
		line.append(" ").append(msg("info.details", coverage, format, msg(lkb.removable ? "info.removable" : "info.fixed")));
		if(LockItem.getOwner(lkb.stack) != null)
			line.append(" ").append(msg("info.owner_recorded"));
		ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(lkb.stack);
		if(!enchantments.isEmpty())
		{
			MutableComponent list = Component.empty();
			boolean first = true;
			for(Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet())
			{
				if(!first)
					list.append(", ");
				first = false;
				boolean enabled = EnchantmentPolicy.isEnabled(entry.getKey());
				list.append(Enchantment.getFullname(entry.getKey(), entry.getIntValue()).copy().withStyle(enabled ? ChatFormatting.RESET : ChatFormatting.STRIKETHROUGH))
					.append(" ").append(msg(enabled ? "info.enabled" : "info.disabled"));
			}
			line.append("\n  ").append(msg("info.enchantments", list));
		}
		return line;
	}

	private static boolean coversWhole(Lockable lkb, LockMutationService.Target target)
	{
		Cuboid6i bounds = target.bounds();
		if(target.binding() != null)
			return lkb.binding != null && lkb.binding.sameGeometry(target.binding());
		return lkb.bb.x1 <= bounds.x1 && lkb.bb.y1 <= bounds.y1 && lkb.bb.z1 <= bounds.z1 && lkb.bb.x2 >= bounds.x2 && lkb.bb.y2 >= bounds.y2 && lkb.bb.z2 >= bounds.z2;
	}

	// Unreadable records kept verbatim in this chunk whose bounds (when readable) cover the position.
	private static int quarantinedAt(ServerLevel level, BlockPos pos)
	{
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		ChunkLockData storage = chunk == null ? null : ChunkLockData.getExisting(chunk);
		if(storage == null)
			return 0;
		int n = 0;
		for(CompoundTag raw : storage.quarantined())
		{
			try
			{
				if(!raw.contains(Lockable.KEY_BB) || Cuboid6i.fromNbt(raw.getCompound(Lockable.KEY_BB)).intersects(pos))
					++n;
			}
			catch(RuntimeException e)
			{
				++n;
			}
		}
		return n;
	}

	// ---- Area commands ------------------------------------------------------------------------------------------

	private static LockRegion region(CommandContext<CommandSourceStack> ctx)
	{
		BlockPos from = BlockPosArgument.getBlockPos(ctx, "from"), to = BlockPosArgument.getBlockPos(ctx, "to");
		return LockRegion.between(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
	}

	private static int areaRelock(CommandContext<CommandSourceStack> ctx, boolean reroll) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		LockRegion region = region(ctx);
		try
		{
			Selection selection = LockMutationService.selectIntersecting(level, region, true);
			if(selection.records().isEmpty())
				throw failure(msg("error.no_lock_in_region", region.toString(), dim(level)));
			Result result = LockMutationService.relock(level, selection.records(), reroll, source.getEntity());
			source.sendSuccess(() -> msg(reroll ? "area.relock.rerolled" : "area.relock.success", result.matched(), result.changed(), region.toString(), dim(level), selection.boundary().size()), true);
			return result.matched();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int areaUnlock(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		LockRegion region = region(ctx);
		try
		{
			Selection selection = LockMutationService.selectIntersecting(level, region, true);
			if(selection.records().isEmpty())
				throw failure(msg("error.no_lock_in_region", region.toString(), dim(level)));
			Result result = LockMutationService.unlock(level, selection.records(), source.getEntity());
			source.sendSuccess(() -> msg("area.unlock.success", result.matched(), result.changed(), region.toString(), dim(level), selection.boundary().size()), true);
			return result.matched();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int areaQuery(CommandContext<CommandSourceStack> ctx, Query query) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		LockRegion region = region(ctx);
		try
		{
			Selection selection = LockMutationService.selectIntersecting(level, region, false);
			int answer = LockMutationPolicy.query(query, states(selection.records()));
			source.sendSuccess(() -> msg("area.query.result", query.name().toLowerCase(Locale.ROOT), region.toString(), dim(level), answer), false);
			return answer;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int areaPreview(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		LockRegion region = region(ctx);
		try
		{
			Selection selection = LockMutationService.selectIntersecting(level, region, false);
			int total = selection.records().size();
			int locked = (int) states(selection.records()).stream().filter(Boolean::booleanValue).count();
			MutableComponent out = msg("area.preview", total, region.toString(), dim(level), locked, total - locked, selection.boundary().size());
			int listed = Math.min(selection.boundary().size(), MAX_LISTED);
			for(int i = 0; i < listed; ++i)
			{
				Lockable lkb = selection.boundary().get(i);
				// getContainedChunks is true when the test failed for every chunk, here: no chunk of the record is missing.
				boolean loaded = lkb.bb.getContainedChunks((x, z) -> level.getChunkSource().getChunkNow(x, z) == null);
				out.append("\n").append(msg(loaded ? "area.preview.boundary" : "area.preview.boundary_unloaded", lkb.id, LockMutationService.describeBounds(lkb.bb)));
			}
			if(selection.boundary().size() > listed)
				out.append("\n").append(msg("info.more", selection.boundary().size() - listed));
			int max = LocksServerConfig.MAX_AFFECTED_RECORDS.get();
			if(total > max)
				out.append("\n").append(msg("area.preview.over_budget", total, max));
			source.sendSuccess(() -> out, false);
			return total;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	// ---- Ensure -------------------------------------------------------------------------------------------------

	private static int ensure(CommandContext<CommandSourceStack> ctx, Boolean removable) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		// Validated even when a lock already exists, so a typo in a reset function fails loudly every time. Only a real
		// lock type qualifies: an unrelated item is refused even if it carries lock-shaped NBT.
		ResourceLocation id = ResourceLocationArgument.getId(ctx, "lock_item");
		if(!BuiltInRegistries.ITEM.containsKey(id))
			throw UNKNOWN_ITEM.create(id.toString());
		Item item = BuiltInRegistries.ITEM.get(id);
		if(!(item instanceof LockItem) || !LockTypeRegistry.allLockDefinitions().containsKey(id))
			throw NOT_A_LOCK.create(id.toString());
		try
		{
			LockMutationService.EnsureResult result = LockMutationService.ensure(level, pos, item, removable, source.getEntity());
			if(result.created() != null)
				source.sendSuccess(() -> msg("ensure.created", id.toString(), result.kind(), fmt(pos), dim(level), msg(result.created().removable ? "info.removable" : "info.fixed")), true);
			else
				source.sendSuccess(() -> msg("ensure.existing", result.count(), result.relocked().changed(), fmt(pos), dim(level), result.removableChanged()), true);
			return result.count();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	// ---- Inspect create -----------------------------------------------------------------------------------------

	private static int inspectCreate(CommandContext<CommandSourceStack> ctx)
	{
		CommandSourceStack source = ctx.getSource();
		String version = CreateCompat.version();
		MutableComponent out = msg("inspect.create.header", version == null ? "-" : version,
			msg(CreateCompat.vaultsSupported() ? "inspect.create.supported" : "inspect.create.unsupported"),
			msg(CreateCompat.crafterSupported() ? "inspect.create.supported" : "inspect.create.unsupported"));
		int applied = 0;
		for(DoorCompat.Hook hook : CreateCompat.hooks().values())
		{
			out.append("\n").append(Component.literal(" " + hook.mixin().substring(hook.mixin().lastIndexOf('.') + 1) + ": " + hook.state().name().toLowerCase(Locale.ROOT)
				+ (hook.state() == DoorCompat.HookState.APPLIED ? "" : " (" + hook.reason() + ")")));
			if(hook.state() == DoorCompat.HookState.APPLIED)
				++applied;
		}
		source.sendSuccess(() -> out, false);
		return applied;
	}

	// ---- Formatting ---------------------------------------------------------------------------------------------

	private static MutableComponent msg(String key, Object... args)
	{
		return Component.translatable(Locks.ID + ".command." + key, args);
	}

	private static String fmt(BlockPos pos)
	{
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}

	private static String dim(ServerLevel level)
	{
		return level.dimension().location().toString();
	}

	private static CommandSyntaxException fail(MutationException e)
	{
		return failure(e.message);
	}

	private static CommandSyntaxException failure(Component message)
	{
		return new SimpleCommandExceptionType(message).create();
	}
}
