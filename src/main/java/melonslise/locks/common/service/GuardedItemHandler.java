package melonslise.locks.common.service;

import java.util.function.BooleanSupplier;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * An item handler that re-checks lock protection on every single operation. Other mods often fetch a container's
 * handler once and keep it; a check made only when the capability is looked up would let such a holder keep moving
 * items after the container was locked. This wrapper is handed out while the container is unlocked too, so a handler
 * obtained before a lock or an arena reset stops working the moment it is locked again, simulation included.
 *
 * <ul>
 * <li>Protected: insertion returns the whole stack, extraction returns nothing, {@link #setStackInSlot} changes nothing,
 * and contents are only visible as copies, so no route mutates a protected inventory.</li>
 * <li>Obsolete (the container was removed, or a Create vault was rebuilt since this handler was made): it reports no
 * slots and refuses everything, whatever an old caller still holds.</li>
 * </ul>
 */
public class GuardedItemHandler implements IItemHandlerModifiable
{
	protected final IItemHandler inner;
	private final BooleanSupplier isProtected;
	private final BooleanSupplier isCurrent;

	public GuardedItemHandler(IItemHandler inner, BooleanSupplier isProtected, BooleanSupplier isCurrent)
	{
		this.inner = inner;
		this.isProtected = isProtected;
		this.isCurrent = isCurrent;
	}

	public boolean isCurrent()
	{
		return this.isCurrent.getAsBoolean();
	}

	/** Whether a transfer may happen right now. */
	public boolean allowsTransfer()
	{
		return this.isCurrent() && !this.isProtected.getAsBoolean();
	}

	private boolean validSlot(int slot)
	{
		return slot >= 0 && slot < this.inner.getSlots();
	}

	@Override
	public int getSlots()
	{
		return this.isCurrent() ? this.inner.getSlots() : 0;
	}

	@Override
	public ItemStack getStackInSlot(int slot)
	{
		if(!this.isCurrent() || !this.validSlot(slot))
			return ItemStack.EMPTY;
		ItemStack stack = this.inner.getStackInSlot(slot);
		// A protected inventory may be looked at (comparators, displays), never changed through what it returns.
		return this.isProtected.getAsBoolean() ? stack.copy() : stack;
	}

	@Override
	public ItemStack insertItem(int slot, ItemStack stack, boolean simulate)
	{
		if(!this.allowsTransfer() || !this.validSlot(slot))
			return stack;
		return this.inner.insertItem(slot, stack, simulate);
	}

	@Override
	public ItemStack extractItem(int slot, int amount, boolean simulate)
	{
		if(!this.allowsTransfer() || !this.validSlot(slot))
			return ItemStack.EMPTY;
		return this.inner.extractItem(slot, amount, simulate);
	}

	@Override
	public int getSlotLimit(int slot)
	{
		return this.isCurrent() && this.validSlot(slot) ? this.inner.getSlotLimit(slot) : 0;
	}

	@Override
	public boolean isItemValid(int slot, ItemStack stack)
	{
		return this.allowsTransfer() && this.validSlot(slot) && this.inner.isItemValid(slot, stack);
	}

	@Override
	public void setStackInSlot(int slot, ItemStack stack)
	{
		if(!this.allowsTransfer() || !this.validSlot(slot) || !(this.inner instanceof IItemHandlerModifiable modifiable))
			return;
		modifiable.setStackInSlot(slot, stack);
	}
}
