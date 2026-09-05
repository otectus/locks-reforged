package melonslise.locks.common.item;

import java.util.List;
import java.util.UUID;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import melonslise.locks.Locks;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.storage.Selection;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lock;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.Transform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public class LockItem extends LockingItem
{
	public LockItem(Properties props)
	{
		super(props);
	}

	// The 1.20.1 NBT keys, kept for naming continuity. The values live in locks:open, locks:lock_length and
	// locks:owner now, and LocksItemData owns every read and write of them.
	public static final String KEY_OPEN = LocksItemData.KEY_OPEN;
	public static final String KEY_LENGTH = LocksItemData.KEY_LENGTH;
	public static final String KEY_OWNER = LocksItemData.KEY_OWNER;

	// Phase 6: restore LocksServerConfig.EASY_LOCK.get() / ENABLE_AWARENESS.get() and canLock(world, pos).
	// Hard-coded to the 1.20.1 config defaults while LocksConfig is parked; canLock is driven entirely by
	// config-supplied block tags and name patterns, so with no config loaded every block is lockable.
	private static final boolean EASY_LOCK = true;
	private static final boolean ENABLE_AWARENESS = true;

	private static boolean canLock(Level world, BlockPos pos)
	{
		return true;
	}

	// Phase 6: restore LocksUtil.closeDoors(world, bb, player), which enforces "locked implies closed" on a
	// door that happened to be open when the lock went on.
	private static void closeDoors(Level world, Cuboid6i bb, Player player)
	{
	}

	public static boolean isOpen(ItemStack stack)
	{
		return LocksItemData.isOpen(stack);
	}

	public static void setOpen(ItemStack stack, boolean open)
	{
		LocksItemData.setOpen(stack, open);
	}

	public static void setOwner(ItemStack stack, UUID uuid)
	{
		LocksItemData.setOwner(stack, uuid);
	}

	public static UUID getOwner(ItemStack stack)
	{
		return LocksItemData.getOwner(stack).orElse(null);
	}

	// WARNING: EXPECTS LOCKITEM STACK
	public static byte getOrSetLength(ItemStack stack)
	{
		return (byte) LocksItemData.getOrSetLength(stack, LockTypeRegistry.getLockStats(stack.getItem()).length());
	}

	// WARNING: EXPECTS LOCKITEM STACK
	public static int getResistance(ItemStack stack)
	{
		return LockTypeRegistry.getLockStats(stack.getItem()).resistance();
	}

	@Override
	public InteractionResult useOn(UseOnContext ctx)
	{
		Level world = ctx.getLevel();
		BlockPos pos = ctx.getClickedPos();
		if (!canLock(world, pos))
			return InteractionResult.PASS;
		LockableHandler handler = LocksLevelServices.get(world);
		Int2ObjectMap<Lockable> chunkLkbs = handler.getInChunk(pos);
		if(chunkLkbs != null && chunkLkbs.values().stream().anyMatch(lkb -> lkb.bb.intersects(pos)))
			return InteractionResult.PASS;
		return EASY_LOCK ? this.easyLock(ctx) : this.freeLock(ctx);
	}

	public InteractionResult freeLock(UseOnContext ctx)
	{
		Player player = ctx.getPlayer();
		BlockPos pos = ctx.getClickedPos();
		Selection select = player.getData(LocksAttachments.SELECTION.get());
		BlockPos pos1 = select.get();
		if (pos1 == null)
			select.set(pos);
		else
		{
			Level world = ctx.getLevel();
			select.set(null);
			if (world.isClientSide)
			{
				world.playSound(player, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
				return InteractionResult.SUCCESS;
			}
			ItemStack stack = ctx.getItemInHand();
			ItemStack lockStack = stack.copy();
			lockStack.setCount(1);
			if (ENABLE_AWARENESS && LocksEnchantments.getLevel(world, LocksEnchantments.AWARENESS, lockStack) > 0)
				setOwner(lockStack, player.getUUID());
			LockableHandler handler = LocksLevelServices.get(world);
			Lockable lockable = new Lockable(new Cuboid6i(pos1, pos), Lock.from(stack), Transform.fromDirection(ctx.getClickedFace(), player.getDirection().getOpposite()), lockStack, world);
			if (!handler.add(lockable))
				return InteractionResult.PASS;
			// A lock placed on an already-open door must not leave it open: enforce the same
			// "locked implies closed" invariant the unlock/re-lock paths go through.
			if (lockable.lock.isLocked())
				closeDoors(world, lockable.bb, player);
			world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
			if (!player.isCreative())
				stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	public InteractionResult easyLock(UseOnContext ctx)
	{
		Player player = ctx.getPlayer();
		Level world = ctx.getLevel();
		BlockPos pos = ctx.getClickedPos();
		if(world.isClientSide)
		{
			world.playSound(player, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
			return InteractionResult.SUCCESS;
		}
		BlockState state = world.getBlockState(pos);
		BlockPos pos1 = pos;
		if(state.hasProperty(BlockStateProperties.CHEST_TYPE) && state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE)
			pos1 = pos.relative(ChestBlock.getConnectedDirection(state));
		else if(state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
		{
			pos1 = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
			if(state.hasProperty(BlockStateProperties.DOOR_HINGE) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
			{
				Direction dir = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
				BlockPos pos2 = pos1.relative(state.getValue(BlockStateProperties.DOOR_HINGE) == DoorHingeSide.LEFT ? dir.getClockWise() : dir.getCounterClockWise());
				if(world.getBlockState(pos2).is(state.getBlock()))
					pos1 = pos2;
			}
		}
		ItemStack stack = ctx.getItemInHand();
		ItemStack lockStack = stack.copy();
		lockStack.setCount(1);
		if (ENABLE_AWARENESS && LocksEnchantments.getLevel(world, LocksEnchantments.AWARENESS, lockStack) > 0)
			setOwner(lockStack, player.getUUID());
		LockableHandler handler = LocksLevelServices.get(world);
		Lockable lockable = new Lockable(new Cuboid6i(pos, pos1), Lock.from(stack), Transform.fromDirection(ctx.getClickedFace(), player.getDirection().getOpposite()), lockStack, world);
		if (!handler.add(lockable))
			return InteractionResult.PASS;
		// A lock placed on an already-open door must not leave it open: enforce the same
		// "locked implies closed" invariant the unlock/re-lock paths go through.
		if (lockable.lock.isLocked())
			closeDoors(world, lockable.bb, player);
		world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
		if (!player.isCreative())
			stack.shrink(1);
		return InteractionResult.SUCCESS;
	}

	@Override
	public InteractionResultHolder<ItemStack> use(Level world, Player player, InteractionHand hand)
	{
		ItemStack stack = player.getItemInHand(hand);
		if(!isOpen(stack))
			return super.use(world, player, hand);
		setOpen(stack, false);
		world.playSound(player, player.getX(), player.getY(), player.getZ(), LocksSoundEvents.PIN_MATCH.get(), SoundSource.PLAYERS, 1f, 1f);
		return super.use(world, player, hand);
	}

	@Override
	public boolean isEnchantable(ItemStack p_77616_1_)
	{
		return true;
	}

	@Override
	public int getEnchantmentValue()
	{
		return LockTypeRegistry.getLockStats(this).enchantmentValue();
	}

	@OnlyIn(Dist.CLIENT)
	@Override
	public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag)
	{
		super.appendHoverText(stack, ctx, lines, flag);
		int displayLength = LocksItemData.getLength(stack).orElseGet(() -> LockTypeRegistry.getLockStats(this).length());
		lines.add(Component.translatable(Locks.ID + ".tooltip.length", ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(displayLength)).withStyle(ChatFormatting.DARK_GREEN));
		if (LocksItemData.getOwner(stack).isPresent())
			lines.add(Component.translatable(Locks.ID + ".tooltip.owned").withStyle(ChatFormatting.LIGHT_PURPLE));
	}
}
