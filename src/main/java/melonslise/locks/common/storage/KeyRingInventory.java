package melonslise.locks.common.storage;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LocksDataComponents;
import melonslise.locks.common.item.KeyRingContents;
import melonslise.locks.common.item.LocksItemData;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

// Thanks to Gigaherz
/**
 * A key ring's contents: a facade over the {@code locks:key_ring_contents} component (index = slot). Nothing is cached:
 * every read pulls the component off the ring stack and every write puts a fresh, immutable value back, which is what
 * NeoForge requires of component values, so a replaced component can never be read through a stale index. The handler
 * is created per capability query.
 *
 * <p>A real inventory contract, the same for every caller (the ring screen, other mods holding the capability, Curios):
 * <ul>
 * <li>only ordinary paired keys with a well-formed credential go in ({@link KeyCredentials#isRingStorable}); rings,
 * blanks, picks, the Master Key, unpaired keys and unrelated items are refused here, not just by the GUI;</li>
 * <li>simulation never writes anything; bad slot indexes and non-positive amounts change nothing;</li>
 * <li>reads go through a validated view of the stored list: an entry that is not a usable key, or that sits past the
 * ring's size, is never used as a credential;</li>
 * <li>{@link #getStackInSlot} returns a copy: changing it changes nothing. Every change goes through
 * {@link #setStackInSlot}, {@link #insertItem} or {@link #extractItem}, which write the component.</li>
 * </ul>
 *
 * <p>Entries an older build stored that do not pass validation are never deleted: the first write moves them to the
 * {@code locks:key_ring_quarantine} component, and {@link #recoverQuarantine} hands every recoverable item back to the
 * ring's owner once, when they open it. Stack sizes above an item's own maximum cannot come from normal play; the excess
 * is dropped from the ring and logged.
 */
public class KeyRingInventory implements IItemHandlerModifiable
{
	// Bounds what a corrupted or hostile ring can make the server keep around.
	public static final int MAX_QUARANTINE = 64;
	// The 1.20.1 / Forge 1.8.2 NBT key of the set-aside list. In custom_data it now only holds entries whose item no
	// longer exists, kept verbatim until a server that knows the item again hands them back.
	public static final String KEY_QUARANTINE = "Quarantine";

	public final int size;
	public final ItemStack stack;

	public KeyRingInventory(ItemStack stack, int rows, int col)
	{
		this.size = rows * col;
		this.stack = stack;
	}

	/** Copies of the validated, non-empty contents of a key ring, through its own capability. Read-only. */
	public static List<ItemStack> validatedContents(ItemStack ring)
	{
		IItemHandler handler = ring.getCapability(Capabilities.ItemHandler.ITEM);
		return handler instanceof KeyRingInventory inv ? inv.snapshot() : List.of();
	}

	/** The validated view of what the ring stores: one usable key (or EMPTY) per slot, and what does not qualify. */
	private record View(ItemStack[] slots, List<ItemStack> rejected) {}

	private View view()
	{
		List<ItemStack> stored = LocksItemData.getKeyRingContents(this.stack, this.size).slots();
		ItemStack[] slots = new ItemStack[this.size];
		List<ItemStack> rejected = new ArrayList<>(0);
		int excess = 0;
		for(int s = 0; s < stored.size(); ++s)
		{
			ItemStack item = stored.get(s);
			if(item.isEmpty())
			{
				if(s < this.size)
					slots[s] = ItemStack.EMPTY;
				continue;
			}
			if(s >= this.size || !KeyCredentials.isRingStorable(item))
			{
				rejected.add(item);
				if(s < this.size)
					slots[s] = ItemStack.EMPTY;
				continue;
			}
			int max = Math.min(this.getSlotLimit(s), item.getMaxStackSize());
			if(item.getCount() > max)
			{
				excess += item.getCount() - max;
				item.setCount(max);
			}
			slots[s] = item;
		}
		for(int s = 0; s < this.size; ++s)
			if(slots[s] == null)
				slots[s] = ItemStack.EMPTY;
		if(excess > 0)
			Locks.LOGGER.warn("A key ring stored {} more item(s) than its stacks can hold; the excess is ignored", excess);
		return new View(slots, rejected);
	}

	/** Copies of every non-empty validated slot, in slot order. */
	public List<ItemStack> snapshot()
	{
		List<ItemStack> out = new ArrayList<>(this.size);
		for(ItemStack item : this.view().slots())
			if(!item.isEmpty())
				out.add(item.copy());
		return out;
	}

	/** How many slots hold a key. For the ring's model. */
	public int occupiedSlots()
	{
		int n = 0;
		for(ItemStack item : this.view().slots())
			if(!item.isEmpty())
				++n;
		return n;
	}

	/** Stored entries that are not usable contents (see the class description). */
	public int rejectedEntries()
	{
		return this.view().rejected().size();
	}

	@Override
	public int getSlots()
	{
		return this.size;
	}

	private boolean validSlot(int slot)
	{
		return slot >= 0 && slot < this.size;
	}

	@Override
	public ItemStack getStackInSlot(int slot)
	{
		return this.validSlot(slot) ? this.view().slots()[slot] : ItemStack.EMPTY;
	}

	@Override
	public void setStackInSlot(int slot, ItemStack stack)
	{
		if(!this.validSlot(slot) || (!stack.isEmpty() && !KeyCredentials.isRingStorable(stack)))
			return;
		this.write(slot, stack.copy());
	}

	@Override
	public ItemStack insertItem(int slot, ItemStack stack, boolean simulate)
	{
		if(stack.isEmpty())
			return ItemStack.EMPTY;
		if(!this.isItemValid(slot, stack))
			return stack;
		ItemStack existing = this.view().slots()[slot];
		int limit = Math.min(this.getSlotLimit(slot), stack.getMaxStackSize());
		if(!existing.isEmpty())
		{
			if(!ItemStack.isSameItemSameComponents(stack, existing))
				return stack;
			limit -= existing.getCount();
		}
		if(limit <= 0)
			return stack;
		int accepted = Math.min(limit, stack.getCount());
		if(!simulate)
			this.write(slot, existing.isEmpty() ? stack.copyWithCount(accepted) : existing.copyWithCount(existing.getCount() + accepted));
		return accepted == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - accepted);
	}

	@Override
	public ItemStack extractItem(int slot, int amount, boolean simulate)
	{
		if(amount <= 0 || !this.validSlot(slot))
			return ItemStack.EMPTY;
		ItemStack existing = this.view().slots()[slot];
		if(existing.isEmpty())
			return ItemStack.EMPTY;
		int taken = Math.min(amount, existing.getCount());
		ItemStack out = existing.copyWithCount(taken);
		if(!simulate)
			this.write(slot, taken >= existing.getCount() ? ItemStack.EMPTY : existing.copyWithCount(existing.getCount() - taken));
		return out;
	}

	@Override
	public int getSlotLimit(int slot)
	{
		return 64;
	}

	@Override
	public boolean isItemValid(int slot, @Nonnull ItemStack stack)
	{
		return this.validSlot(slot) && KeyCredentials.isRingStorable(stack);
	}

	/**
	 * Rewrites the ring's contents from its validated view with one slot replaced. Entries the view rejected move to the
	 * quarantine (bounded) in the same write, so a quarantined entry can never shadow a slot that was just written.
	 */
	private void write(int slot, ItemStack value)
	{
		View view = this.view();
		List<ItemStack> next = new ArrayList<>(this.size);
		for(int s = 0; s < this.size; ++s)
			next.add(s == slot ? value : view.slots()[s]);
		if(!view.rejected().isEmpty())
			quarantine(this.stack, view.rejected());
		LocksItemData.setKeyRingContents(this.stack, new KeyRingContents(next));
	}

	/** Adds items to a ring's quarantine, up to {@link #MAX_QUARANTINE}; anything beyond is discarded and logged. */
	public static void quarantine(ItemStack ring, List<ItemStack> items)
	{
		if(items.isEmpty())
			return;
		KeyRingContents held = ring.get(LocksDataComponents.KEY_RING_QUARANTINE.get());
		List<ItemStack> next = held == null ? new ArrayList<>() : new ArrayList<>(held.slots());
		int dropped = 0;
		for(ItemStack item : items)
		{
			if(next.size() >= MAX_QUARANTINE)
			{
				++dropped;
				continue;
			}
			next.add(item.copy());
		}
		ring.set(LocksDataComponents.KEY_RING_QUARANTINE.get(), new KeyRingContents(next));
		int moved = items.size() - dropped;
		Locks.LOGGER.warn("Moved {} unusable key ring entr{} to quarantine{}", moved, moved == 1 ? "y" : "ies",
			dropped > 0 ? " (" + dropped + " more over the limit of " + MAX_QUARANTINE + " were discarded)" : "");
	}

	/**
	 * Server side, when the ring's owner opens it: sets unusable entries aside, then returns every quarantined item to the
	 * player (into their inventory, or at their feet when it is full), exactly once, since a returned item leaves the ring.
	 * Raw entries an older build kept for items that did not exist are retried; the ones still unknown stay untouched.
	 * Returns how many items were handed back.
	 */
	public int recoverQuarantine(Player player)
	{
		if(this.rejectedEntries() > 0)
		{
			// A rewrite with no change moves rejected entries aside.
			int first = 0;
			this.write(first, this.view().slots()[first]);
		}
		List<ItemStack> back = new ArrayList<>();
		KeyRingContents held = this.stack.get(LocksDataComponents.KEY_RING_QUARANTINE.get());
		if(held != null)
			for(ItemStack item : held.slots())
				if(!item.isEmpty())
					back.add(item);
		this.stack.remove(LocksDataComponents.KEY_RING_QUARANTINE.get());
		this.recoverRaw(player.registryAccess(), back);
		int returned = 0;
		for(ItemStack item : back)
		{
			int max = item.getMaxStackSize();
			if(item.getCount() > max)
			{
				Locks.LOGGER.warn("A quarantined key ring entry held {} x {}; returning {}", item.getCount(), item.getItem(), max);
				item.setCount(max);
			}
			player.getInventory().placeItemBackInInventory(item);
			++returned;
		}
		if(returned > 0)
			Locks.LOGGER.info("Returned {} item(s) set aside from {}'s key ring", returned, player.getGameProfile().getName());
		return returned;
	}

	// Raw quarantined entries (custom_data) whose item exists again are moved to 'out'; the rest stay verbatim.
	private void recoverRaw(HolderLookup.Provider provider, List<ItemStack> out)
	{
		CustomData data = this.stack.get(DataComponents.CUSTOM_DATA);
		CompoundTag tag = data == null ? null : data.getUnsafe();
		if(tag == null || !tag.contains(KEY_QUARANTINE, Tag.TAG_LIST))
			return;
		ListTag raw = tag.getList(KEY_QUARANTINE, Tag.TAG_COMPOUND);
		ListTag kept = new ListTag();
		for(int i = 0; i < raw.size(); ++i)
		{
			CompoundTag entry = raw.getCompound(i);
			ItemStack item = LocksItemData.parseLegacyEntry(provider, entry);
			if(item.isEmpty())
				kept.add(entry.copy());
			else
				out.add(item);
		}
		if(kept.size() == raw.size())
			return;
		CustomData.update(DataComponents.CUSTOM_DATA, this.stack, t ->
		{
			if(kept.isEmpty())
				t.remove(KEY_QUARANTINE);
			else
				t.put(KEY_QUARANTINE, kept);
		});
	}
}
