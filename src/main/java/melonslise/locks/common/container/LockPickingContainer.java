package melonslise.locks.common.container;

import java.util.function.Consumer;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.container.LockPickingPolicy.PinOutcome;
import melonslise.locks.common.init.LockTypeRegistry;
import melonslise.locks.common.init.LocksEnchantments;
import melonslise.locks.common.init.LocksMenuTypes;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.init.LocksTagHelper;
import melonslise.locks.common.item.LockPickItem;
import melonslise.locks.common.network.LocksSync;
import melonslise.locks.common.network.toclient.TryPinResultPayload;
import melonslise.locks.common.storage.LockableHandler;
import melonslise.locks.common.storage.LocksLevelServices;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.IContainerFactory;

public class LockPickingContainer extends AbstractContainerMenu
{
	public static class HiddenSlot extends Slot
	{
		public HiddenSlot(Container inventoryIn, int index, int xPosition, int yPosition)
		{
			super(inventoryIn, index, xPosition, yPosition);
		}

		@OnlyIn(Dist.CLIENT)
		@Override
		public boolean isActive()
		{
			return false;
		}
	}

	public static final Component TITLE = Component.translatable(Locks.ID + ".gui.lockpicking.title");

	// Phase 6: restore the LocksServerConfig value behind each of these. Hard-coded to the 1.20.1 config defaults
	// while LocksConfig is parked.
	private static final boolean ENABLE_SHOCKING = true;
	private static final boolean ENABLE_STURDY = true;
	private static final boolean ENABLE_COMPLEXITY = true;
	private static final boolean ENABLE_QUIET_HAND = true;
	private static final boolean ENABLE_LAST_CATCH = true;
	private static final boolean ENABLE_FINESSE = true;
	private static final boolean NETHERITE_PICK_UNBREAKABLE = false;
	private static final boolean ALLOW_ITEMLESS_LOCK_PICKING = false;
	private static final double QUIET_HAND_VOLUME = 0.25d;
	private static final double LAST_CATCH_SAVE_CHANCE = 0.20d;
	private static final double FINESSE_WEAR_REDUCTION_PER_LEVEL = 0.15d;
	private static final double STURDY_WEAR_PER_LEVEL = 0.5d;
	private static final double NEAR_MISS_WEAR_MULTIPLIER = 0.33d;

	public final Player player;
	public final InteractionHand hand;
	public final LockPickingMode mode;
	public final Lockable lockable;

	public final Vec3 pos;

	public final int shocking, sturdy, complexity;

	protected int currIndex = 0;

	public LockPickingContainer(int id, Player player, InteractionHand hand, LockPickingMode mode, Lockable lkb)
	{
		super(LocksMenuTypes.LOCK_PICKING.get(), id);
		this.player = player;
		this.hand = hand;
		this.mode = mode;
		this.lockable = lkb;

		Lockable.State state = lkb.getLockState(player.level());
		this.pos = state == null ? lkb.bb.center() : state.pos;

		this.shocking = ENABLE_SHOCKING ? LocksEnchantments.getLevel(player.level(), LocksEnchantments.SHOCKING, this.lockable.stack) : 0;
		this.sturdy = ENABLE_STURDY ? LocksEnchantments.getLevel(player.level(), LocksEnchantments.STURDY, this.lockable.stack) : 0;
		this.complexity = ENABLE_COMPLEXITY ? LocksEnchantments.getLevel(player.level(), LocksEnchantments.COMPLEXITY, this.lockable.stack) : 0;

		// Syncs the player inventory

		for (int rows = 0; rows < 3; ++rows)
			for (int cols = 0; cols < 9; ++cols)
				this.addSlot(new HiddenSlot(player.getInventory(), cols + rows * 9 + 9, 0, 0));

		for (int slots = 0; slots < 9; ++slots)
			this.addSlot(new HiddenSlot(player.getInventory(), slots, 0, 0));
	}

	// Opens a lock-picking session for one player. Phase 6's interaction handler is the only caller; keeping the
	// openMenu plumbing here means the extra data the server writes and the data FACTORY reads stay side by side.
	public static void open(ServerPlayer player, Lockable lkb, LockPickingMode mode, InteractionHand hand)
	{
		player.openMenu(new Provider(hand, mode, lkb), new Writer(hand, mode, lkb));
	}

	public boolean isValidPick(ItemStack stack)
	{
		return LocksTagHelper.isLockPick(stack) && LockPickItem.canPick(stack, this.complexity);
	}

	// The single gate for "may this player still act on this session", shared by stillValid (polled every
	// tick) and TryPinPayload, so a pin can never be accepted under conditions that would have closed the menu.
	//
	// Only ITEM_BACKED ever touches pick code: an itemless hand is empty and has no durability to spend.
	public boolean canAttempt(Player player)
	{
		return LockPickingPolicy.isSessionValid(
			this.mode,
			this.lockable.lock.isLocked(),
			player.isSpectator(),
			player.distanceToSqr(this.pos),
			this.mode == LockPickingMode.ITEM_BACKED && this.isValidPick(player.getItemInHand(this.hand)),
			player.getItemInHand(this.hand).isEmpty(),
			ALLOW_ITEMLESS_LOCK_PICKING);
	}

	@Override
	public boolean stillValid(Player player)
	{
		return this.canAttempt(player);
	}

	public boolean isOpen()
	{
		return this.currIndex == this.lockable.lock.getLength();
	}

	protected void reset()
	{
		this.currIndex = 0;
	}

	// SERVER ONLY
	public void tryPin(int currPin)
	{
		if(this.isOpen())
			return;
		boolean correct = this.lockable.lock.checkPin(this.currIndex, currPin);
		// && short-circuits, so an itemless attempt never enters wearPick at all: no durability spent, no
		// break event, and no replacement-pick scan.
		boolean pickBroke = LockPickingPolicy.shouldWearPick(this.mode, correct) && this.wearPick(player, currPin);
		PinOutcome outcome = LockPickingPolicy.resolve(this.mode, correct, pickBroke);

		if(correct)
			++this.currIndex;
		if(LockPickingPolicy.resetsProgress(outcome))
			this.reset();

		if(correct)
			this.player.level().playSound(null, this.pos.x, this.pos.y, this.pos.z, LocksSoundEvents.PIN_MATCH.get(), SoundSource.BLOCKS, 1f, 1f);
		else
		{
			if(LockPickingPolicy.triggersPickBreakShock(outcome))
				tryShock(this.player, this.lockable.stack, this.player.position());
			// Opt-in punishment, off by default. Mutually exclusive with PICK_BREAK above; an itemless miss
			// reaches this one instead, since nothing broke.
			else if(LockPickingPolicy.triggersWrongPinShock(outcome))
				tryShock(this.player, this.lockable.stack, this.pos);
			if(outcome != PinOutcome.PICK_BROKE)
			{
				// No Quiet Hand special case for itemless: the hand is empty, so the enchantment level is 0
				// and this already yields full volume.
				ItemStack pickStack = this.player.getItemInHand(this.hand);
				float failVolume = ENABLE_QUIET_HAND
					&& LocksEnchantments.getLevel(this.player.level(), LocksEnchantments.QUIET_HAND, pickStack) > 0
					? (float) QUIET_HAND_VOLUME : 1f;
				this.player.level().playSound(null, this.pos.x, this.pos.y, this.pos.z, LocksSoundEvents.PIN_FAIL.get(), SoundSource.BLOCKS, failVolume, 1f);
			}
		}
		// The client picks its animation from the menu mode, so the payload stays two plain booleans.
		if(this.player instanceof ServerPlayer serverPlayer)
			LocksSync.sendTo(serverPlayer, new TryPinResultPayload(correct, LockPickingPolicy.resetsProgress(outcome)));
	}

	// Client-side pin bookkeeping, driven by TryPinResultPayload. The screen animation is the payload handler's
	// job (LocksClientPayloadHandler), so nothing client-only is named here.
	public void handlePin(boolean correct, boolean reset)
	{
		if(correct)
			++this.currIndex;
		if(reset)
			this.reset();
	}

	// Spends pick durability for one wrong pin and reports whether that finished the pick. Replaces the
	// 1.7.2 random break roll, which deleted the whole item on a losing throw: the cost is now fixed by
	// the LOCK being picked, and the pick dies only when its own pool runs out.
	protected boolean wearPick(Player player, int pin)
	{
		ItemStack pickStack = player.getItemInHand(this.hand);
		if (!LocksTagHelper.isLockPick(pickStack))
			return false;
		if (NETHERITE_PICK_UNBREAKABLE
			&& LockPickItem.isNetheriteLockPick(pickStack))
			return false;
		// A pick registered without a durability pool (definition durability 0, or a third-party tagged
		// item that is not damageable) simply never wears down.
		if (!LockPickItem.usesDurability(pickStack))
			return false;
		// Last Catch is the only die roll left anywhere in this path, and it can only ever SAVE durability.
		// It never breaks anything, so a pick still dies exactly when its pool hits zero and not before.
		int lastCatch = ENABLE_LAST_CATCH
			? LocksEnchantments.getLevel(player.level(), LocksEnchantments.LAST_CATCH, pickStack) : 0;
		if (lastCatch > 0 && player.level().getRandom().nextFloat() < (float) LAST_CATCH_SAVE_CHANCE)
			return false;
		int finesse = ENABLE_FINESSE
			? LocksEnchantments.getLevel(player.level(), LocksEnchantments.FINESSE, pickStack) : 0;
		int wear = LockPickWearPolicy.wearFor(
			LockTypeRegistry.getLockStats(this.lockable.stack.getItem()).pickWear(),
			this.isNearMiss(pin),
			NEAR_MISS_WEAR_MULTIPLIER,
			this.sturdy,
			STURDY_WEAR_PER_LEVEL,
			finesse,
			FINESSE_WEAR_REDUCTION_PER_LEVEL);
		boolean pickBroke = LockPickItem.damagePick(pickStack, player, this.hand, wear);
		// damagePick observes hurtAndBreak's actual result, including Unbreaking and creative mode, and only
		// removes the one active pick from a stack. Never predict a break from damage + wear.
		if (!pickBroke)
			return false;
		// A stacked pick already has its next pristine item ready in the same hand.
		if (!pickStack.isEmpty())
			return true;
		for (int a = 0; a < player.getInventory().getContainerSize(); ++a)
		{
			ItemStack stack = player.getInventory().getItem(a);
			if (this.isValidPick(stack))
			{
				player.setItemInHand(hand, stack);
				player.getInventory().removeItemNoUpdate(a);
				break;
			}
		}
		return true;
	}

	// Off by exactly one pin: the guess was nearly right, so the pick is only lightly strained. This was
	// the 0.33 break-chance multiplier in 1.7.2 and is now a wear multiplier.
	protected boolean isNearMiss(int pin)
	{
		return Math.abs(this.lockable.lock.getPin(this.currIndex) - pin) == 1;
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		return ItemStack.EMPTY;
	}

	@Override
	public void removed(Player player)
	{
		super.removed(player);
		// Server-only: completion is judged against the server currIndex, so a client cannot forge it.
		if(player.level().isClientSide)
			return;
		if(!this.isOpen() || !this.lockable.lock.isLocked())
			return;
		// Explicit target, never a toggle — a finished pick must never re-lock because state moved underneath it.
		// Deliberately not re-checking canAttempt here: the pins are already solved, and an item landing in the
		// hand on the closing tick should not swallow the result.
		setLocked(player.level(), this.lockable, false, player);
		// null, not player: this runs on the server, where passing the player would EXCLUDE them from the sound.
		this.player.level().playSound(null, this.pos.x, this.pos.y, this.pos.z, LocksSoundEvents.LOCK_OPEN.get(), SoundSource.BLOCKS, 1f, 1f);
		resolveLootTables(this.player.level(), this.lockable, this.player);
	}

	// Phase 6: restore ShockingHelper.tryShock(player, lockStack, soundPos, Trigger.PICK_BREAK/WRONG_PIN). It needs
	// LocksServerConfig and LocksDamageSources, both still parked, so a broken pick deals no shock damage yet.
	private static void tryShock(Player player, ItemStack lockStack, Vec3 soundPos) {}

	// Phase 6: restore LocksUtil.setLocked/closeDoors -- inlined verbatim while LocksUtil is parked. Enforces
	// "locked implies physically closed" so a door can never stay open under a lock that reports locked.
	private static void setLocked(Level world, Lockable lockable, boolean locked, @Nullable Entity source)
	{
		if(locked)
			closeDoors(world, lockable.bb, source);
		lockable.lock.setLocked(locked);
	}

	private static void closeDoors(Level world, Cuboid6i bb, @Nullable Entity source)
	{
		if(world.isClientSide)
			return;
		for(BlockPos pos : bb.getContainedPos())
		{
			if(!world.hasChunkAt(pos))
				continue;
			BlockState state = world.getBlockState(pos);
			if(!(state.getBlock() instanceof DoorBlock door) || !state.getValue(DoorBlock.OPEN))
				continue;
			door.setOpen(source, world, state, pos.immutable(), false);
		}
	}

	// Phase 6: restore LocksUtil.resolveLootTables -- inlined verbatim while LocksUtil is parked. 1.21.1 moved the
	// loot table off the block entity field onto the RandomizableContainer interface.
	private static void resolveLootTables(Level level, Lockable lockable, Player player)
	{
		if(level.isClientSide)
			return;
		for(BlockPos pos : lockable.bb.getContainedPos())
		{
			BlockEntity be = level.getBlockEntity(pos);
			if(be == null)
				continue;
			// Skip Lootr block entities — Lootr manages its own per-player loot generation
			if(be.getClass().getName().toLowerCase(java.util.Locale.ROOT).contains("lootr"))
				continue;
			if(be instanceof RandomizableContainer container && container.getLootTable() != null)
				container.unpackLootTable(player);
		}
	}

	public static final IContainerFactory<LockPickingContainer> FACTORY = (id, inv, buf) ->
	{
		InteractionHand hand = buf.readEnum(InteractionHand.class);
		// Bounded byte rather than readEnum: readEnum indexes the values array unchecked and would throw on a
		// malformed id. An unknown mode falls back to the restrictive one (§41).
		LockPickingMode mode = LockPickingMode.byId(buf.readByte());
		Lockable received = Lockable.STREAM_CODEC.decode(buf);
		// Prefer the client's already-loaded instance (keeps the picked lock and the rendered lock the same
		// object), but fall back to the reconstructed one if the client hasn't loaded it yet — so the minigame
		// never dead-ends on a sync race.
		LockableHandler handler = LocksLevelServices.get(inv.player.level());
		Lockable lkb = received;
		Lockable existing = handler.getLoaded().get(received.id);
		if(existing != handler.getLoaded().defaultReturnValue())
			lkb = existing;
		return new LockPickingContainer(id, inv.player, hand, mode, lkb);
	};

	public static class Writer implements Consumer<RegistryFriendlyByteBuf>
	{
		public final InteractionHand hand;
		public final LockPickingMode mode;
		public final Lockable lockable;

		public Writer(InteractionHand hand, LockPickingMode mode, Lockable lkb)
		{
			this.hand = hand;
			this.mode = mode;
			this.lockable = lkb;
		}

		@Override
		public void accept(RegistryFriendlyByteBuf buf)
		{
			buf.writeEnum(this.hand);
			// Mode goes before the lockable so the variable-length tail stays last.
			buf.writeByte(this.mode.ordinal());
			// Write the FULL lockable, not just its id. The client opens this screen from a vanilla menu packet
			// that can race ahead of our lock-sync payloads, so resolving by id against the client's loaded map
			// could miss and dead-end the minigame ("Lockable not found"). Sending the lockable lets the client
			// reconstruct it directly; the pin order stays server-authoritative (Lockable.STREAM_CODEC is lossy
			// on it).
			Lockable.STREAM_CODEC.encode(buf, this.lockable);
		}
	}

	public static class Provider implements MenuProvider
	{
		public final InteractionHand hand;
		public final LockPickingMode mode;
		public final Lockable lockable;

		public Provider(InteractionHand hand, LockPickingMode mode, Lockable lkb)
		{
			this.hand = hand;
			this.mode = mode;
			this.lockable = lkb;
		}

		@Override
		public AbstractContainerMenu createMenu(int id, Inventory inv, Player player)
		{
			return new LockPickingContainer(id, player, this.hand, this.mode, this.lockable);
		}

		@Override
		public Component getDisplayName()
		{
			return TITLE;
		}
	}
}
