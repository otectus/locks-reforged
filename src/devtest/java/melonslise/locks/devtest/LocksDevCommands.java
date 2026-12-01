package melonslise.locks.devtest;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.util.Lockable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Development-only acceptance harness for door compatibility. Never part of the built jar: this source set is only on
 * the runClient/runServer classpath. {@code /locksdev} drives real player interactions on a dedicated server through
 * named fake players, so the complete server-side path (NeoForge's right-click event, Locks' interaction handler, the
 * block state dispatcher and the door mod's own code) runs exactly as for a person clicking:
 * <ul>
 * <li>{@code hold <who> <item>}, {@code hold <who> key_for <pos>}, {@code hold <who> lock <item> <awareness>},
 * {@code hold <who> empty}: what the fake player holds;</li>
 * <li>{@code sneak <who> <bool>}, {@code mode <who> survival|creative};</li>
 * <li>{@code use <pos> <face> <who>}: right-click the block from the given side, from within reach;</li>
 * <li>{@code break <pos> <who>}: a survival break attempt;</li>
 * <li>{@code records <pos>}: the lock records protecting a block (dev output, may name record ids).</li>
 * </ul>
 */
@EventBusSubscriber(modid = Locks.ID)
public final class LocksDevCommands
{
	private LocksDevCommands() {}

	private static final Map<String, ItemStack> HELD = new HashMap<>();
	private static final Map<String, Boolean> SNEAK = new HashMap<>();
	private static final Map<String, GameType> MODE = new HashMap<>();

	@SubscribeEvent
	public static void register(RegisterCommandsEvent e)
	{
		register(e.getDispatcher());
	}

	private static void register(CommandDispatcher<CommandSourceStack> dispatcher)
	{
		dispatcher.register(Commands.literal("locksdev").requires(s -> s.hasPermission(2))
			.then(Commands.literal("hold").then(Commands.argument("who", StringArgumentType.word())
				.then(Commands.literal("empty").executes(ctx -> hold(ctx, ItemStack.EMPTY)))
				.then(Commands.literal("key_for").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(LocksDevCommands::holdKey)))
				.then(Commands.literal("lock").then(Commands.argument("item", ResourceLocationArgument.id()).then(Commands.argument("awareness", BoolArgumentType.bool()).executes(LocksDevCommands::holdLock))))
				.then(Commands.literal("item").then(Commands.argument("item", ResourceLocationArgument.id()).executes(ctx -> hold(ctx, stack(ResourceLocationArgument.getId(ctx, "item"))))))))
			.then(Commands.literal("sneak").then(Commands.argument("who", StringArgumentType.word()).then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx ->
			{
				SNEAK.put(StringArgumentType.getString(ctx, "who"), BoolArgumentType.getBool(ctx, "value"));
				return 1;
			}))))
			.then(Commands.literal("mode").then(Commands.argument("who", StringArgumentType.word())
				.then(Commands.literal("survival").executes(ctx -> mode(ctx, GameType.SURVIVAL)))
				.then(Commands.literal("creative").executes(ctx -> mode(ctx, GameType.CREATIVE)))))
			.then(Commands.literal("use").then(Commands.argument("pos", BlockPosArgument.blockPos()).then(Commands.argument("face", StringArgumentType.word())
				.then(Commands.argument("who", StringArgumentType.word()).executes(LocksDevCommands::use)))))
			.then(Commands.literal("break").then(Commands.argument("pos", BlockPosArgument.blockPos()).then(Commands.argument("who", StringArgumentType.word()).executes(LocksDevCommands::breakBlock))))
			.then(Commands.literal("records").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(LocksDevCommands::records))));
	}

	private static ItemStack stack(ResourceLocation id)
	{
		return new ItemStack(BuiltInRegistries.ITEM.get(id));
	}

	private static int hold(CommandContext<CommandSourceStack> ctx, ItemStack stack)
	{
		HELD.put(StringArgumentType.getString(ctx, "who"), stack.copy());
		ctx.getSource().sendSuccess(() -> Component.literal("holding " + stack), false);
		return 1;
	}

	private static int holdKey(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		var locks = DoorLockService.locksAt(ctx.getSource().getLevel(), pos);
		if(locks.isEmpty())
		{
			ctx.getSource().sendFailure(Component.literal("no lock at " + pos.toShortString()));
			return 0;
		}
		ItemStack key = stack(Locks.id("key"));
		LocksItemData.setLockId(key, locks.get(0).lock.id);
		return hold(ctx, key);
	}

	private static int holdLock(CommandContext<CommandSourceStack> ctx)
	{
		ItemStack lock = stack(ResourceLocationArgument.getId(ctx, "item"));
		if(BoolArgumentType.getBool(ctx, "awareness"))
			lock.enchant(ctx.getSource().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(LocksEnchantments.AWARENESS), 1);
		return hold(ctx, lock);
	}

	private static int mode(CommandContext<CommandSourceStack> ctx, GameType mode)
	{
		MODE.put(StringArgumentType.getString(ctx, "who"), mode);
		return 1;
	}

	private static FakePlayer player(ServerLevel level, String who, BlockPos target, Direction face)
	{
		UUID id = UUID.nameUUIDFromBytes(("locksdev:" + who).getBytes(StandardCharsets.UTF_8));
		FakePlayer fake = FakePlayerFactory.get(level, new GameProfile(id, "locksdev_" + who));
		Vec3 at = Vec3.atBottomCenterOf(target).add(face.getStepX() * 1.6d, -0.5d, face.getStepZ() * 1.6d);
		fake.moveTo(at.x, Math.max(at.y, level.getMinBuildHeight()), at.z, face.getOpposite().toYRot(), 0f);
		fake.setItemInHand(InteractionHand.MAIN_HAND, HELD.getOrDefault(who, ItemStack.EMPTY).copy());
		fake.setShiftKeyDown(SNEAK.getOrDefault(who, false));
		fake.gameMode.changeGameModeForPlayer(MODE.getOrDefault(who, GameType.SURVIVAL));
		return fake;
	}

	private static int use(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		Direction face = Direction.byName(StringArgumentType.getString(ctx, "face"));
		if(face == null)
			face = Direction.NORTH;
		String who = StringArgumentType.getString(ctx, "who");
		FakePlayer fake = player(level, who, pos, face);
		ItemStack held = fake.getItemInHand(InteractionHand.MAIN_HAND);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5d), face, pos, false);
		InteractionResult result = fake.gameMode.useItemOn(fake, level, held, InteractionHand.MAIN_HAND, hit);
		// Keep what is left of the held stack (a placed lock is consumed) for the next action.
		HELD.put(who, fake.getItemInHand(InteractionHand.MAIN_HAND).copy());
		ctx.getSource().sendSuccess(() -> Component.literal("use " + pos.toShortString() + " by " + who + " -> " + result + ", held now " + HELD.get(who)), false);
		return result.consumesAction() ? 1 : 0;
	}

	private static int breakBlock(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		String who = StringArgumentType.getString(ctx, "who");
		FakePlayer fake = player(level, who, pos, Direction.NORTH);
		boolean broken = fake.gameMode.destroyBlock(pos);
		ctx.getSource().sendSuccess(() -> Component.literal("break " + pos.toShortString() + " by " + who + " -> " + broken), false);
		return broken ? 1 : 0;
	}

	private static int records(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		var locks = DoorLockService.locksAt(level, pos);
		StringBuilder out = new StringBuilder("records at " + pos.toShortString() + ": " + locks.size());
		for(Lockable lkb : locks)
			out.append(" | id=").append(lkb.id).append(" locked=").append(lkb.lock.isLocked())
				.append(lkb.binding == null ? " plain " + lkb.bb : " bound " + lkb.binding);
		ctx.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
		return locks.size();
	}
}
