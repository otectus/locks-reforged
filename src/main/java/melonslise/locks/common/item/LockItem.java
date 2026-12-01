package melonslise.locks.common.item;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorAdapter;
import melonslise.locks.common.compat.door.DoorAdapterRegistry;
import melonslise.locks.common.compat.door.DoorLockService;
import melonslise.locks.common.compat.door.DoorTarget;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.init.LocksAttachments;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.storage.Selection;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.util.Cuboid6i;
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
import melonslise.locks.common.util.LockOrigin;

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
		if (!LocksServerConfig.canLock(world, pos))
			return InteractionResult.PASS;
		// Binding-aware: clicking any member of a locked garage finds its lock, so the interaction handler deals with it.
		if(!DoorLockService.locksAt(world, pos).isEmpty())
			return InteractionResult.PASS;
		return LocksServerConfig.EASY_LOCK.get() ? this.easyLock(ctx) : this.freeLock(ctx);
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
			Cuboid6i selection = new Cuboid6i(pos1, pos);
			// A door with changing or irregular geometry (a garage, a big door) is only ever locked whole: a manual
			// selection on it must name that one door and nothing else. Plain doors keep their manual cuboids.
			DoorTarget door = bindingDoorIn(world, pos, pos1, selection);
			if (world.isClientSide)
			{
				if (door == null)
					world.playSound(player, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
				return InteractionResult.SUCCESS;
			}
			if (door != null)
			{
				if (door.resolved() && (!contains(door.members(), pos1) || !contains(door.members(), pos)))
				{
					player.displayClientMessage(Component.translatable(Locks.ID + ".status.door.mixed_selection"), true);
					return InteractionResult.FAIL;
				}
				return this.placeOnDoor(ctx, door);
			}
			ItemStack stack = ctx.getItemInHand();
			ItemStack lockStack = this.lockStack(stack, player);
			Transform tr = Transform.fromDirection(ctx.getClickedFace(), player.getDirection().getOpposite());
			DoorLockService.Placement placement = DoorLockService.placeCuboid(world, selection, lockStack, tr, player, LockOrigin.PLAYER);
			if (placement.result() != DoorLockService.PlaceResult.PLACED)
			{
				if (placement.message() != null)
					player.displayClientMessage(placement.message(), true);
				return InteractionResult.PASS;
			}
			world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
			if (!player.isCreative())
				stack.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	/**
	 * The binding-type door a manual selection touches, through either corner or any block inside it, or null when it
	 * touches none. Plain leaf doors return null: their cuboid locks are exact and keep working as before.
	 */
	@Nullable
	private static DoorTarget bindingDoorIn(Level world, BlockPos pos, BlockPos pos1, Cuboid6i selection)
	{
		for (BlockPos corner : new BlockPos[] { pos, pos1 })
		{
			DoorTarget target = DoorLockService.resolveTarget(world, corner);
			if (target.adapter() != null && target.adapter().usesBinding())
				return target;
		}
		if (selection.volume() > LocksServerConfig.MAX_LOCKABLE_VOLUME.get())
			return null;
		for (BlockPos p : selection.getContainedPos())
		{
			if (!world.hasChunkAt(p))
				continue;
			DoorAdapter adapter = DoorAdapterRegistry.adapterFor(world.getBlockState(p));
			if (adapter != null && adapter.usesBinding())
				return DoorLockService.resolveTarget(world, p.immutable());
		}
		return null;
	}

	private static boolean contains(long[] members, BlockPos pos)
	{
		long packed = pos.asLong();
		for (long m : members)
			if (m == packed)
				return true;
		return false;
	}

	public InteractionResult easyLock(UseOnContext ctx)
	{
		Player player = ctx.getPlayer();
		Level world = ctx.getLevel();
		BlockPos pos = ctx.getClickedPos();
		// A recognised door locks whole, through its adapter: every half, third, panel and paired leaf, closed and
		// verified before the lock exists. A door Locks recognises but cannot resolve safely is refused with a reason;
		// it never falls back to a one-panel lock.
		DoorTarget door = DoorLockService.resolveTarget(world, pos);
		if(world.isClientSide)
		{
			// Only the server can tell whether a door closes; no optimistic success sound for one.
			if(!door.applicable())
				world.playSound(player, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
			return InteractionResult.SUCCESS;
		}
		if(door.applicable())
			return this.placeOnDoor(ctx, door);
		BlockState state = world.getBlockState(pos);
		BlockPos pos1 = pos;
		if(state.hasProperty(BlockStateProperties.CHEST_TYPE) && state.getValue(BlockStateProperties.CHEST_TYPE) != ChestType.SINGLE)
			pos1 = pos.relative(ChestBlock.getConnectedDirection(state));
		else if(state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
		{
			// A two-half block no door adapter claims: cover both halves, and pair it with a second leaf only when that
			// leaf really is its partner (same block and facing, opposite hinge, same half).
			pos1 = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
			if(state.hasProperty(BlockStateProperties.DOOR_HINGE) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
			{
				Direction dir = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
				DoorHingeSide hinge = state.getValue(BlockStateProperties.DOOR_HINGE);
				BlockPos pos2 = pos1.relative(hinge == DoorHingeSide.LEFT ? dir.getClockWise() : dir.getCounterClockWise());
				BlockState other = world.getBlockState(pos2);
				if(other.is(state.getBlock()) && other.hasProperty(BlockStateProperties.DOOR_HINGE) && other.getValue(BlockStateProperties.DOOR_HINGE) != hinge
					&& other.getValue(BlockStateProperties.HORIZONTAL_FACING) == dir
					&& other.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == world.getBlockState(pos1).getOptionalValue(BlockStateProperties.DOUBLE_BLOCK_HALF).orElse(null))
					pos1 = pos2;
			}
		}
		ItemStack stack = ctx.getItemInHand();
		ItemStack lockStack = this.lockStack(stack, player);
		Transform tr = Transform.fromDirection(ctx.getClickedFace(), player.getDirection().getOpposite());
		DoorLockService.Placement placement = DoorLockService.placeCuboid(world, new Cuboid6i(pos, pos1), lockStack, tr, player, LockOrigin.PLAYER);
		if (placement.result() != DoorLockService.PlaceResult.PLACED)
		{
			if (placement.message() != null)
				player.displayClientMessage(placement.message(), true);
			return InteractionResult.PASS;
		}
		world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
		if (!player.isCreative())
			stack.shrink(1);
		return InteractionResult.SUCCESS;
	}

	/**
	 * The one-lock transaction for a recognised door. The item is consumed, and the close sound plays for everyone, only
	 * once the door is verified closed and the record exists; otherwise the player is told why and keeps the lock.
	 */
	private InteractionResult placeOnDoor(UseOnContext ctx, DoorTarget door)
	{
		Player player = ctx.getPlayer();
		Level world = ctx.getLevel();
		BlockPos pos = ctx.getClickedPos();
		ItemStack stack = ctx.getItemInHand();
		ItemStack lockStack = this.lockStack(stack, player);
		Transform tr = Transform.fromDirection(ctx.getClickedFace(), player.getDirection().getOpposite());
		DoorLockService.Placement placement = DoorLockService.placeOnDoor(world, door, lockStack, tr, player, LockOrigin.PLAYER);
		if (placement.result() != DoorLockService.PlaceResult.PLACED)
		{
			if (placement.message() != null)
				player.displayClientMessage(placement.message(), true);
			return InteractionResult.FAIL;
		}
		world.playSound(null, pos, LocksSoundEvents.LOCK_CLOSE.get(), SoundSource.BLOCKS, 1f, 1f);
		if (placement.message() != null)
			player.displayClientMessage(placement.message(), true);
		if (!player.isCreative())
			stack.shrink(1);
		return InteractionResult.SUCCESS;
	}

	/** The single lock item a placement stores, with the held stack's key id and, for Awareness, its placer. */
	private ItemStack lockStack(ItemStack stack, Player player)
	{
		// Settle the id on the held stack first, so the stored copy and any key paired from this stack agree.
		LockingItem.getOrSetId(stack);
		ItemStack lockStack = stack.copy();
		lockStack.setCount(1);
		if (EnchantmentPolicy.level(LocksEnchantments.AWARENESS, lockStack) > 0)
			setOwner(lockStack, player.getUUID());
		return lockStack;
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
