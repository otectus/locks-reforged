package melonslise.locks.devtest;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.storage.ChunkLockData;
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
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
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
 * <li>{@code ring <who> <pos>...}: hold a key ring holding a key for each lock at the positions;</li>
 * <li>{@code handler grab <pos> <side>}, {@code handler insert <item> <count>}, {@code handler extract <count>}: fetch a
 * block's item handler once and keep using that same object, the way automation mods cache it;</li>
 * <li>{@code ring_insert <who> <item> <count>}: insert directly into the held ring's item handler, bypassing any GUI;</li>
 * <li>{@code stale <pos> <cx> <cz>}: put an older, opposite-state copy of a record into one of its chunks.</li>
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
			.then(Commands.literal("records").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(LocksDevCommands::records)))
			.then(Commands.literal("ring").then(Commands.argument("who", StringArgumentType.word())
				.then(Commands.argument("a", BlockPosArgument.blockPos()).executes(ctx -> ring(ctx, 1))
					.then(Commands.argument("b", BlockPosArgument.blockPos()).executes(ctx -> ring(ctx, 2))))))
			.then(Commands.literal("ring_insert").then(Commands.argument("who", StringArgumentType.word()).then(Commands.argument("item", ResourceLocationArgument.id())
				.then(Commands.argument("count", IntegerArgumentType.integer(1, 64)).executes(LocksDevCommands::ringInsert)))))
			.then(Commands.literal("stale").then(Commands.argument("pos", BlockPosArgument.blockPos()).then(Commands.argument("cx", IntegerArgumentType.integer()).then(Commands.argument("cz", IntegerArgumentType.integer()).executes(LocksDevCommands::stale)))))
			.then(Commands.literal("handler")
				.then(Commands.literal("grab").then(Commands.argument("pos", BlockPosArgument.blockPos()).then(Commands.argument("side", StringArgumentType.word()).executes(LocksDevCommands::grab))))
				.then(Commands.literal("insert").then(Commands.argument("item", ResourceLocationArgument.id()).then(Commands.argument("count", IntegerArgumentType.integer(1, 64)).executes(LocksDevCommands::handlerInsert))))
				.then(Commands.literal("extract").then(Commands.argument("count", IntegerArgumentType.integer(1, 64)).executes(LocksDevCommands::handlerExtract)))));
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
		LocksItemData.writeCredential(key, locks.get(0).lock.credential);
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

	// Simulates the pre-1.8.2 failure: one chunk of a record spanning two keeps an older copy (opposite state, older
	// revision) that is written to disk with that chunk. After a restart that loads this chunk first, the record's
	// authority must still win.
	private static int stale(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		var locks = DoorLockService.locksAt(level, BlockPosArgument.getBlockPos(ctx, "pos"));
		var chunk = level.getChunkSource().getChunkNow(IntegerArgumentType.getInteger(ctx, "cx"), IntegerArgumentType.getInteger(ctx, "cz"));
		if(locks.isEmpty() || chunk == null)
			return 0;
		Lockable live = locks.get(0);
		Lockable copy = Lockable.fromNbt(level.registryAccess(), Lockable.toNbt(level.registryAccess(), live));
		copy.lock.setLocked(!live.lock.isLocked());
		copy.recordRevision = Math.max(0L, live.recordRevision - 1L);
		ChunkLockData.add(chunk, copy);
		ctx.getSource().sendSuccess(() -> Component.literal("chunk copy of record " + live.id + " is now locked=" + copy.lock.isLocked() + " rev=" + copy.recordRevision + " (live: locked=" + live.lock.isLocked() + " rev=" + live.recordRevision + ")"), false);
		return 1;
	}

	// A handler fetched once and kept, as a pipe or other automation mod would: later locks must still stop it.
	private static IItemHandler grabbed;

	private static int grab(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		Direction side = Direction.byName(StringArgumentType.getString(ctx, "side"));
		grabbed = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
		String desc = grabbed == null ? "none" : grabbed.getClass().getSimpleName() + " slots=" + grabbed.getSlots();
		ctx.getSource().sendSuccess(() -> Component.literal("grabbed " + desc), false);
		return grabbed == null ? 0 : 1;
	}

	private static int handlerInsert(CommandContext<CommandSourceStack> ctx)
	{
		if(grabbed == null)
			return 0;
		ItemStack rest = ItemHandlerHelper.insertItem(grabbed, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocationArgument.getId(ctx, "item")), IntegerArgumentType.getInteger(ctx, "count")), false);
		int moved = IntegerArgumentType.getInteger(ctx, "count") - rest.getCount();
		ctx.getSource().sendSuccess(() -> Component.literal("cached handler inserted " + moved), false);
		return moved;
	}

	private static int handlerExtract(CommandContext<CommandSourceStack> ctx)
	{
		if(grabbed == null)
			return 0;
		int want = IntegerArgumentType.getInteger(ctx, "count"), moved = 0;
		for(int slot = 0; slot < grabbed.getSlots() && moved < want; ++slot)
			moved += grabbed.extractItem(slot, want - moved, false).getCount();
		int total = moved;
		ctx.getSource().sendSuccess(() -> Component.literal("cached handler extracted " + total), false);
		return total;
	}

	private static int ring(CommandContext<CommandSourceStack> ctx, int count) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ItemStack ring = stack(Locks.id("key_ring"));
		IItemHandler inv = ring.getCapability(Capabilities.ItemHandler.ITEM);
		if(inv == null)
			throw new IllegalStateException("A key ring without its item handler");
		for(int i = 0; i < count; ++i)
		{
			BlockPos pos = BlockPosArgument.getBlockPos(ctx, i == 0 ? "a" : "b");
			var locks = DoorLockService.locksAt(ctx.getSource().getLevel(), pos);
			if(locks.isEmpty())
				continue;
			ItemStack key = stack(Locks.id("key"));
			LocksItemData.writeCredential(key, locks.get(0).lock.credential);
			inv.insertItem(i, key, false);
		}
		return hold(ctx, ring);
	}

	private static int ringInsert(CommandContext<CommandSourceStack> ctx)
	{
		ItemStack ring = HELD.getOrDefault(StringArgumentType.getString(ctx, "who"), ItemStack.EMPTY);
		IItemHandler inv = ring.getCapability(Capabilities.ItemHandler.ITEM);
		if(inv == null)
			return 0;
		ItemStack offered = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocationArgument.getId(ctx, "item")), IntegerArgumentType.getInteger(ctx, "count"));
		ItemStack rest = ItemHandlerHelper.insertItem(inv, offered, false);
		int accepted = offered.getCount() - rest.getCount();
		ctx.getSource().sendSuccess(() -> Component.literal("ring accepted " + accepted + " of " + offered), false);
		return accepted;
	}

	private static int records(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException
	{
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		var locks = DoorLockService.locksAt(level, pos);
		StringBuilder out = new StringBuilder("records at " + pos.toShortString() + ": " + locks.size());
		for(Lockable lkb : locks)
			out.append(" | id=").append(lkb.id).append(" locked=").append(lkb.lock.isLocked()).append(" removable=").append(lkb.removable)
				.append(" rev=").append(lkb.recordRevision).append(" cred=").append(lkb.lock.credential.display())
				.append(lkb.binding == null ? " plain " + lkb.bb : " bound " + lkb.binding);
		ctx.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
		return locks.size();
	}
}
