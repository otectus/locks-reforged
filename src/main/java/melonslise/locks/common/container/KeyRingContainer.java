package melonslise.locks.common.container;

import java.util.function.Consumer;

import melonslise.locks.common.init.LocksMenuTypes;
import melonslise.locks.common.init.LocksSoundEvents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.IContainerFactory;

public class KeyRingContainer extends AbstractContainerMenu
{
	public static class KeyRingSlot extends SlotItemHandler
	{
		public final Player player;

		public KeyRingSlot(Player player, IItemHandler inv, int index, int x, int y)
		{
			super(inv, index, x, y);
			this.player = player;
		}

		// TODO PITCH
		@Override
		public void set(ItemStack stack)
		{
			super.set(stack);
			if(!this.player.level().isClientSide)
				this.player.level().playSound(null, this.player.getX(), this.player.getY(), this.player.getZ(), LocksSoundEvents.KEY_RING.get(), SoundSource.PLAYERS, 1f, 1f);
		}

		@Override
		public void onTake(Player player, ItemStack stack)
		{
			if(!this.player.level().isClientSide)
				this.player.level().playSound(null, this.player.getX(), this.player.getY(), this.player.getZ(), LocksSoundEvents.KEY_RING.get(), SoundSource.PLAYERS, 1f, 1f);
			super.onTake(player, stack);
		}
	}

	public final ItemStack stack;
	public final IItemHandler inv;
	public final int rows;

	public KeyRingContainer(int id, Player player, ItemStack stack)
	{
		super(LocksMenuTypes.KEY_RING.get(), id);
		this.stack = stack;
		// NeoForge resolves the ring's inventory externally now (LocksCapabilities), so the stack is asked for the
		// capability instead of carrying its own provider. Null means "this stack is not a key ring".
		this.inv = stack.getCapability(Capabilities.ItemHandler.ITEM);
		if(this.inv == null)
			throw new IllegalStateException("Key ring item missing inventory capability");
		this.rows = inv.getSlots() / 9;
		for(int row = 0; row < rows; ++row)
			for(int col = 0; col < 9; ++col)
				this.addSlot(new KeyRingSlot(player, inv, col + row * 9, 8 + col * 18, 18 + row * 18));

		int offset = (rows - 4) * 18;
		for(int row = 0; row < 3; ++row)
			for (int col = 0; col < 9; ++col)
				this.addSlot(new Slot(player.getInventory(), col + row * 9 + 9, 8 + col * 18, 103 + row * 18 + offset));

		for(int coll = 0; coll < 9; ++coll)
			this.addSlot(new Slot(player.getInventory(), coll, 8 + coll * 18, 161 + offset));
	}

	@Override
	public boolean stillValid(Player player)
	{
		return !this.stack.isEmpty();
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index)
	{
		ItemStack stack = ItemStack.EMPTY;
		Slot slot = this.slots.get(index);
		if(slot == null || !slot.hasItem())
			return stack;
		ItemStack stack1 = slot.getItem();
		stack = stack1.copy();
		if(index < this.inv.getSlots())
		{
			if(!this.moveItemStackTo(stack1, this.inv.getSlots(), this.slots.size(), true))
				return ItemStack.EMPTY;
		}
		else if(!this.moveItemStackTo(stack1, 0, this.inv.getSlots(), false))
			return ItemStack.EMPTY;
		if(stack1.isEmpty())
			slot.set(ItemStack.EMPTY);
		else
			slot.setChanged();
		return stack;
	}

	// Phase 10: restore CuriosHelper.findAnyKeyRing(player). Until the Curios compat moves back there is no ring
	// in a curio slot to find, and the curio branch of the factory is never reached anyway (nothing writes true).
	private static ItemStack findKeyRingInCurios(Player player)
	{
		return ItemStack.EMPTY;
	}

	public static final IContainerFactory<KeyRingContainer> FACTORY = (id, inv, buffer) ->
	{
		boolean isCurio = buffer.readBoolean();
		if (isCurio)
			return new KeyRingContainer(id, inv.player, findKeyRingInCurios(inv.player));
		return new KeyRingContainer(id, inv.player, inv.player.getItemInHand(buffer.readEnum(InteractionHand.class)));
	};

	public static class Provider implements MenuProvider
	{
		public final ItemStack stack;

		public Provider(ItemStack stack)
		{
			this.stack = stack;
		}

		@Override
		public AbstractContainerMenu createMenu(int id, Inventory inv, Player player)
		{
			return new KeyRingContainer(id, player, this.stack);
		}

		@Override
		public Component getDisplayName()
		{
			return this.stack.getHoverName();
		}
	}

	public static class Writer implements Consumer<RegistryFriendlyByteBuf>
	{
		public final InteractionHand hand;

		public Writer(InteractionHand hand)
		{
			this.hand = hand;
		}

		@Override
		public void accept(RegistryFriendlyByteBuf buffer)
		{
			buffer.writeBoolean(false);
			buffer.writeEnum(this.hand);
		}
	}

	public static class CurioWriter implements Consumer<RegistryFriendlyByteBuf>
	{
		@Override
		public void accept(RegistryFriendlyByteBuf buffer)
		{
			buffer.writeBoolean(true);
		}
	}
}
