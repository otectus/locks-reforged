package melonslise.locks.common.command;

import java.util.List;
import java.util.Map;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorAuthorization;
import melonslise.locks.common.compat.door.DoorBinding;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.service.LockMutationService;
import melonslise.locks.common.util.Lockable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * {@code /locks inspect door <pos>}: an operator diagnostic for door locks. Shows which adapter claims the block, the
 * installed door-mod version and whether Locks supports it, how the door resolves (anchor, members, limits, loaded or
 * not), every lock record touching it with its binding state, and, in plain words, whether redstone or another
 * automatic request would be allowed to open it right now. Reads loaded chunks only and changes nothing. Never prints
 * a combination, a key id, an owner or anything else secret.
 */
public final class LocksDoorCommands
{
	private LocksDoorCommands() {}

	private static final SimpleCommandExceptionType UNLOADED = new SimpleCommandExceptionType(Component.translatable(Locks.ID + ".command.door.unloaded"));

	public static LiteralArgumentBuilder<CommandSourceStack> node()
	{
		return Commands.literal("inspect")
			.then(Commands.literal("door")
				.then(Commands.argument("pos", BlockPosArgument.blockPos())
					.executes(LocksDoorCommands::inspect)));
	}

	private static int inspect(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException
	{
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		if(!level.hasChunkAt(pos))
			throw UNLOADED.create();
		BlockState state = level.getBlockState(pos);
		ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
		DoorAdapter adapter = DoorAdapterRegistry.adapterFor(state);
		MutableComponent out = msg("header", pos.toShortString(), String.valueOf(blockId));
		if(adapter == null)
		{
			out.append("\n").append(msg("no_adapter"));
			appendLocks(out, level, new LongOpenHashSet(new long[] { pos.asLong() }));
			source.sendSuccess(() -> out, false);
			return 0;
		}
		DoorCompat.Support support = adapter.support();
		String version = "minecraft".equals(adapter.modId()) ? "-" : String.valueOf(DoorCompat.modVersion(adapter.modId()));
		out.append("\n").append(msg("adapter", adapter.id(), adapter.modId(), version, msg(support.supported() ? "supported" : "unsupported"), support.reason()));
		out.append("\n").append(msg("discovery", msg(adapter.discoveryEnabled() ? "enabled" : "disabled")));
		DoorLimits limits = DoorCompat.limits();
		out.append("\n").append(msg("limits", limits.maxMembers(), limits.maxOperationBlocks(), limits.maxSpan()));
		DoorTarget target = DoorLockService.resolveTarget(level, pos);
		LongOpenHashSet positions = new LongOpenHashSet(new long[] { pos.asLong() });
		if(target.resolved())
		{
			positions.addAll(new LongOpenHashSet(target.members()));
			DoorBinding binding = target.binding();
			out.append("\n").append(msg("resolved", target.memberCount(), binding == null ? 0 : binding.controlCount(), target.anchor() == null ? "-" : target.anchor().toShortString(),
				LockMutationService.describeBounds(target.bounds()), binding == null ? msg("cuboid") : Component.literal(binding.provider)));
		}
		else
			out.append("\n").append(msg("unresolved", target.outcome().id, Component.translatable(target.outcome().messageKey())));
		appendLocks(out, level, positions);
		source.sendSuccess(() -> out, false);
		return DoorLockService.locksCovering(level, positions).size();
	}

	private static void appendLocks(MutableComponent out, ServerLevel level, LongOpenHashSet positions)
	{
		Map<Integer, Lockable> locks = DoorLockService.locksCovering(level, positions);
		if(locks.isEmpty())
		{
			out.append("\n").append(msg("no_locks"));
			return;
		}
		for(Lockable lkb : locks.values())
		{
			DoorBinding binding = lkb.binding;
			MutableComponent line = msg("record", lkb.id, msg(lkb.lock.isLocked() ? "locked" : "unlocked"),
				binding == null ? msg("plain", LockMutationService.describeBounds(lkb.bb)) : msg("bound", binding.provider, binding.revision, binding.anchorPos().toShortString(), binding.memberCount(),
					DoorAdapterRegistry.forProvider(binding.provider) == null ? msg("provider_unknown") : msg("provider_known")));
			out.append("\n  ").append(line);
		}
		List<DoorAuthorization.LockFact> facts = locks.values().stream().map(DoorLockService::fact).toList();
		DoorAuthorization.Decision automated = DoorAuthorization.decide(DoorAuthorization.Request.OPEN, facts, DoorAuthorization.Actor.AUTOMATION);
		out.append("\n").append(automated.allowed() ? msg("automation_allowed") : msg("automation_denied", automated.deniedBy()));
	}

	private static MutableComponent msg(String key, Object... args)
	{
		return Component.translatable(Locks.ID + ".command.door." + key, args);
	}
}
