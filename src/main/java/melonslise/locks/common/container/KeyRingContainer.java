package melonslise.locks.common.container;

import java.util.function.Consumer;

import javax.annotation.Nullable;

import melonslise.locks.common.capability.KeyRingInventory;
import melonslise.locks.common.compat.CuriosHelper;
import melonslise.locks.common.init.LocksItems;
import melonslise.locks.common.init.LocksMenuTypes;
import melonslise.locks.common.init.LocksSoundEvents;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.network.IContainerFactory;

/**
 * The key ring screen, bound to one exact ring: a slot of the player's own inventory (hotbar, main inventory or offhand)
 * or one Curios slot, chosen by the server and sent to the client with the opening packet. The client never picks "the
 * first ring" on its own.
 *
 * <p>The menu is valid only while that location still holds the very same ring object it was opened on; the server
 * checks this before applying every click, so a ring that was dropped, swapped, moved, replaced or lost on death closes
 * the screen and no click can write into a stack the player no longer owns. While it is open the backing ring itself
 * cannot be picked up, swapped with a number key or the offhand key, thrown or collected by a double click.
 *
 * <p>Ring slots go through the ring's item handler, never by mutating a copy: {@link KeyRingInventory#getStackInSlot}
 * returns copies, so shift-clicks write their result back explicitly.
 */
public class KeyRingContainer extends AbstractContainerMenu
{
	/** Where the ring lives. {@code index} is an inventory slot (0-35, 40 = offhand) or a Curios slot index. */
	public record Location(boolean curio, String curioSlot, int index)
	{
		public static final int OFFHAND = 40;

		public static Location inventory(int index)
		{
			return new Location(false, "", index);
		}

		public static Location hand(Player player, InteractionHand hand)
		{
			return inventory(hand == InteractionHand.OFF_HAND ? OFFHAND : player.getInventory().selected);
		}

		public static Location curio(String slot, int index)
		{
			return new Location(true, slot, index);
		}

		/** The stack at this location right now, or EMPTY. Never loads or creates anything. */
		public ItemStack resolve(Player player)
		{
			if(this.curio)
				return CuriosHelper.stackInSlot(player, this.curioSlot, this.index);
			Inventory inv = player.getInventory();
			if(this.index == OFFHAND)
				return inv.offhand.get(0);
			return this.index >= 0 && this.index < inv.items.size() ? inv.items.get(this.index) : ItemStack.EMPTY;
		}

		public void write(FriendlyByteBuf buf)
		{
			buf.writeBoolean(this.curio);
			buf.writeUtf(this.curioSlot, 64);
			buf.writeVarInt(this.index);
		}

		public static Location read(FriendlyByteBuf buf)
		{
			return new Location(buf.readBoolean(), buf.readUtf(64), buf.readVarInt());
		}
	}

	public static class KeyRingSlot extends SlotItemHandler
	{
		public final Player player;

		public KeyRingSlot(Player player, IItemHandler inv, int index, int x, int y)
		{
			super(inv, index, x, y);
			this.player = player;
		}

		// One sound per deliberate change by the player. Plain set() also runs for synchronization and must stay quiet.
		@Override
		public void setByPlayer(ItemStack stack)
		{
			super.setByPlayer(stack);
			this.playRingSound();
		}

		@Override
		public void onTake(Player player, ItemStack stack)
		{
			this.playRingSound();
			super.onTake(player, stack);
		}

		private void playRingSound()
		{
			if(!this.player.level().isClientSide)
				this.player.level().playSound(null, this.player.getX(), this.player.getY(), this.player.getZ(), LocksSoundEvents.KEY_RING.get(), SoundSource.PLAYERS, 1f, 1f);
		}
	}

	/** The player inventory slot that holds the open ring: shown, but frozen while the ring is open. */
	public static class BackingRingSlot extends Slot
	{
		public BackingRingSlot(Inventory inv, int index, int x, int y)
		{
			super(inv, index, x, y);
		}

		@Override
		public boolean mayPickup(Player player)
		{
			return false;
		}

		@Override
		public boolean mayPlace(ItemStack stack)
		{
			return false;
		}
	}

	public final ItemStack stack;
	public final Location location;
	public final IItemHandler inv;
	public final int rows;
	// Menu index of the slot showing the backing ring, or -1 when it is not among the shown slots (offhand, Curios).
	private final int backingSlot;

	public KeyRingContainer(int id, Player player, ItemStack stack, Location location)
	{
		super(LocksMenuTypes.KEY_RING.get(), id);
		this.stack = stack;
		this.location = location;
		IItemHandler handler = stack.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
		// A desynchronized client may not find the ring where the server said; a scratch ring keeps the screen harmless
		// until the server's own validity check closes it.
		this.inv = handler != null ? handler : new KeyRingInventory(new ItemStack(LocksItems.KEY_RING.get()), 1, 9);
		this.rows = this.inv.getSlots() / 9;
		for(int row = 0; row < this.rows; ++row)
			for(int col = 0; col < 9; ++col)
				this.addSlot(new KeyRingSlot(player, this.inv, col + row * 9, 8 + col * 18, 18 + row * 18));

		int backing = -1;
		int offset = (this.rows - 4) * 18;
		for(int row = 0; row < 3; ++row)
			for(int col = 0; col < 9; ++col)
			{
				int invIndex = col + row * 9 + 9;
				backing = this.addPlayerSlot(player, invIndex, 8 + col * 18, 103 + row * 18 + offset, backing);
			}
		for(int col = 0; col < 9; ++col)
			backing = this.addPlayerSlot(player, col, 8 + col * 18, 161 + offset, backing);
		this.backingSlot = backing;

		if(!player.level().isClientSide && this.inv instanceof KeyRingInventory ring)
			ring.recoverQuarantine(player);
	}

	private int addPlayerSlot(Player player, int invIndex, int x, int y, int backing)
	{
		boolean isBacking = !this.location.curio() && this.location.index() == invIndex;
		Slot slot = this.addSlot(isBacking ? new BackingRingSlot(player.getInventory(), invIndex, x, y) : new Slot(player.getInventory(), invIndex, x, y));
		return isBacking ? slot.index : backing;
	}

	/** Whether the location still holds the exact ring this menu was opened on. */
	public boolean ownsRing(Player player)
	{
		if(!player.isAlive() || this.stack.isEmpty())
			return false;
		ItemStack current = this.location.resolve(player);
		return current == this.stack && KeyCredentials.classify(current) == KeyCredentials.Kind.KEY_RING;
	}

	@Override
	public boolean stillValid(Player player)
	{
		return this.ownsRing(player);
	}

	@Override
	public void clicked(int slotId, int button, ClickType type, Player player)
	{
		// The backing ring stays put: no click on it, and no number-key or offhand swap that would move it.
		if(slotId >= 0 && slotId == this.backingSlot)
			return;
		if(type == ClickType.SWAP && !this.location.curio() && (button == this.location.index() || (button == Location.OFFHAND && this.location.index() == Location.OFFHAND)))
			return;
		// The server is authoritative. (A client's copy of the ring is replaced by every inventory sync, so its identity
		// says nothing there; the server answers a refused click with a resync.)
		if(!player.level().isClientSide && !this.ownsRing(player))
			return;
		super.clicked(slotId, button, type, player);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index)
	{
		if(index < 0 || index >= this.slots.size() || index == this.backingSlot)
			return ItemStack.EMPTY;
		Slot slot = this.slots.get(index);
		if(!slot.hasItem() || !slot.mayPickup(player))
			return ItemStack.EMPTY;
		int ringSlots = this.inv.getSlots();
		if(index < ringSlots)
		{
			// Out of the ring: move a copy into the player's slots, then take exactly what moved from the ring.
			ItemStack inRing = this.inv.getStackInSlot(index);
			ItemStack moving = inRing.copy();
			this.moveItemStackTo(moving, ringSlots, this.slots.size(), true);
			int moved = inRing.getCount() - moving.getCount();
			if(moved <= 0)
				return ItemStack.EMPTY;
			this.inv.extractItem(index, moved, false);
			return ItemHandlerHelper.copyStackWithSize(inRing, moved);
		}
		// Into the ring, through its handler: stack onto matching keys first, then fill empty slots.
		ItemStack source = slot.getItem();
		if(!this.inv.isItemValid(0, source))
			return ItemStack.EMPTY;
		int before = source.getCount();
		ItemStack rest = source.copy();
		for(int pass = 0; pass < 2 && !rest.isEmpty(); ++pass)
			for(int s = 0; s < ringSlots && !rest.isEmpty(); ++s)
				if((pass == 0) != this.inv.getStackInSlot(s).isEmpty())
					rest = this.inv.insertItem(s, rest, false);
		int moved = before - rest.getCount();
		if(moved <= 0)
			return ItemStack.EMPTY;
		ItemStack result = ItemHandlerHelper.copyStackWithSize(source, moved);
		slot.set(rest);
		return result;
	}

	public static final IContainerFactory<KeyRingContainer> FACTORY = (id, playerInv, buffer) ->
	{
		Location location = Location.read(buffer);
		return new KeyRingContainer(id, playerInv.player, location.resolve(playerInv.player), location);
	};

	public static class Provider implements MenuProvider
	{
		public final ItemStack stack;
		public final Location location;

		public Provider(ItemStack stack, Location location)
		{
			this.stack = stack;
			this.location = location;
		}

		@Override
		public AbstractContainerMenu createMenu(int id, Inventory inv, Player player)
		{
			return new KeyRingContainer(id, player, this.stack, this.location);
		}

		@Override
		public Component getDisplayName()
		{
			return this.stack.getHoverName();
		}
	}

	public static class Writer implements Consumer<FriendlyByteBuf>
	{
		public final Location location;

		public Writer(Location location)
		{
			this.location = location;
		}

		@Override
		public void accept(FriendlyByteBuf buffer)
		{
			this.location.write(buffer);
		}
	}

	/** The open ring menu of this player, if any. */
	@Nullable
	public static KeyRingContainer openBy(Player player)
	{
		return player.containerMenu instanceof KeyRingContainer menu ? menu : null;
	}
}
