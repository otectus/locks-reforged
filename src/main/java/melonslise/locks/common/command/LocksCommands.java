package melonslise.locks.common.command;

import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import melonslise.locks.Locks;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.service.LockMutationPolicy;
import melonslise.locks.common.service.LockMutationPolicy.Query;
import melonslise.locks.common.service.LockMutationService;
import melonslise.locks.common.service.LockMutationService.MutationException;
import melonslise.locks.common.service.LockMutationService.Result;
import melonslise.locks.common.service.LockMutationService.Selection;
import melonslise.locks.common.service.LockRegion;
import melonslise.locks.common.service.LockTargetResolver;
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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import java.util.Locale;
import melonslise.locks.common.config.LocksServerConfig;

/**
 * {@code /locks}: coordinate-based lock administration for operators, the server console, command blocks and datapack
 * functions. Permission level 2 for the whole tree, diagnostics included.
 *
 * <p>This class only parses, authorizes, calls {@link LockMutationService} and formats. Positions are Brigadier block
 * positions ({@code ~} and {@code ^} relative to the command source) in the source's dimension, so
 * {@code execute in <dimension> run locks ...} selects that dimension and no player is required.
 *
 * <p>Every command returns an integer for {@code execute store result}: the number of records changed, created,
 * counted or described, where 0 is an ordinary answer. Errors — malformed arguments, unloaded chunks, out-of-world
 * positions, exceeded budgets, invalid records — fail the command instead, which {@code execute store success}
 * records as 0. Feedback is one summary line through the command source, so vanilla's feedback gamerules apply and
 * functions stay quiet.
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
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.then(Commands.literal("exists").executes(ctx -> query(ctx, Query.EXISTS)))
					.then(Commands.literal("locked").executes(ctx -> query(ctx, Query.LOCKED)))
					.then(Commands.literal("unlocked").executes(ctx -> query(ctx, Query.UNLOCKED)))
					.then(Commands.literal("count").executes(ctx -> query(ctx, Query.COUNT)))))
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
				.then(Commands.literal("preview")
					.then(Commands.argument("from", BlockPosArgument.blockPos())
						.then(Commands.argument("to", BlockPosArgument.blockPos())
							.executes(LocksCommands::areaPreview)))))
			.then(Commands.literal("ensure")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.then(Commands.argument("lock_item", ResourceLocationArgument.id())
						.suggests(LOCK_ITEMS)
						.executes(LocksCommands::ensure))))
			.then(LocksGenerationCommands.node())
			.then(LocksDoorCommands.node()));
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
			Result result = LockMutationService.relock(level, selection.records(), reroll, source.getEntity());
			if(selection.records().isEmpty())
				source.sendSuccess(() -> msg("relock.none", fmt(pos), dim(level)), false);
			else if(reroll)
				source.sendSuccess(() -> msg("relock.rerolled", result.processed(), fmt(pos), dim(level)), true);
			else
				source.sendSuccess(() -> msg("relock.success", result.count(), result.processed(), fmt(pos), dim(level)), true);
			return result.count();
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
			Result result = LockMutationService.unlock(level, selection.records(), source.getEntity());
			if(selection.records().isEmpty())
				source.sendSuccess(() -> msg("relock.none", fmt(pos), dim(level)), false);
			else
				source.sendSuccess(() -> msg("unlock.success", result.count(), result.processed(), fmt(pos), dim(level)), true);
			return result.count();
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
			List<Boolean> states = new ArrayList<>(selection.records().size());
			for(Lockable lkb : selection.records())
				states.add(lkb.lock.isLocked());
			int answer = LockMutationPolicy.query(query, states);
			source.sendSuccess(() -> msg("query.result", query.name().toLowerCase(Locale.ROOT), fmt(pos), dim(level), answer), false);
			return answer;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		try
		{
			List<Lockable> records = LockMutationService.selectAt(level, pos, false).records();
			int described = Math.min(records.size(), MAX_LISTED);
			MutableComponent out = msg("info.header", records.size(), fmt(pos), dim(level));
			for(int i = 0; i < described; ++i)
				out.append("\n").append(describe(level, records.get(i)));
			if(records.size() > described)
				out.append("\n").append(msg("info.more", records.size() - described));
			source.sendSuccess(() -> out, false);
			return described;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	// Diagnostics without secrets: never the pin order, the key credential, the salt, the serialized stack or an
	// owner's UUID. The record number is the placed record's identity, which is not the key's ID.
	private static MutableComponent describe(ServerLevel level, Lockable lkb)
	{
		ResourceLocation item = BuiltInRegistries.ITEM.getKey(lkb.stack.getItem());
		boolean loaded = lkb.bb.getContainedChunks((x, z) -> level.getChunkSource().getChunkNow(x, z) == null);
		String kind = loaded ? LockTargetResolver.classify(level, lkb.bb).id : "unloaded";
		MutableComponent line = msg("info.record", lkb.id, String.valueOf(item), lkb.lock.getLength(),
			msg(lkb.lock.isLocked() ? "info.locked" : "info.unlocked"), kind, lkb.origin.id(), LockMutationService.describeBounds(lkb.bb));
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
			Selection selection = LockMutationService.selectContained(level, region, true);
			Result result = LockMutationService.relock(level, selection.records(), reroll, source.getEntity());
			int shown = reroll ? result.processed() : result.count();
			source.sendSuccess(() -> msg(reroll ? "area.relock.rerolled" : "area.relock.success", shown, result.processed(), region.toString(), dim(level), selection.boundary().size()), true);
			return result.count();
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
			Selection selection = LockMutationService.selectContained(level, region, true);
			Result result = LockMutationService.unlock(level, selection.records(), source.getEntity());
			source.sendSuccess(() -> msg("area.unlock.success", result.count(), result.processed(), region.toString(), dim(level), selection.boundary().size()), true);
			return result.count();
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
			Selection selection = LockMutationService.selectContained(level, region, false);
			int locked = 0;
			for(Lockable lkb : selection.records())
				if(lkb.lock.isLocked())
					++locked;
			int contained = selection.records().size(), unlocked = contained - locked;
			MutableComponent out = msg("area.preview", contained, region.toString(), dim(level), locked, unlocked, selection.boundary().size());
			int listed = Math.min(selection.boundary().size(), MAX_LISTED);
			for(int i = 0; i < listed; ++i)
			{
				Lockable lkb = selection.boundary().get(i);
				out.append("\n").append(msg("area.preview.boundary", lkb.id, LockMutationService.describeBounds(lkb.bb)));
			}
			if(selection.boundary().size() > listed)
				out.append("\n").append(msg("info.more", selection.boundary().size() - listed));
			int max = LocksServerConfig.MAX_AFFECTED_RECORDS.get();
			if(contained > max)
				out.append("\n").append(msg("area.preview.over_budget", contained, max));
			source.sendSuccess(() -> out, false);
			return contained;
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
	}

	// ---- Ensure -------------------------------------------------------------------------------------------------

	private static int ensure(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		// Validated even when a lock already exists, so a typo in a reset function fails loudly every time.
		ResourceLocation id = ResourceLocationArgument.getId(ctx, "lock_item");
		if(!BuiltInRegistries.ITEM.containsKey(id))
			throw UNKNOWN_ITEM.create(id.toString());
		Item item = BuiltInRegistries.ITEM.get(id);
		if(!(item instanceof LockItem))
			throw NOT_A_LOCK.create(id.toString());
		try
		{
			LockMutationService.EnsureResult result = LockMutationService.ensure(level, pos, item, source.getEntity());
			if(result.created() != null)
				source.sendSuccess(() -> msg("ensure.created", id.toString(), result.kind().id, fmt(pos), dim(level)), true);
			else
				source.sendSuccess(() -> msg("ensure.existing", result.relocked().processed(), fmt(pos), dim(level), result.count()), true);
			return result.count();
		}
		catch(MutationException e)
		{
			throw fail(e);
		}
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
		return new SimpleCommandExceptionType(e.message).create();
	}
}
