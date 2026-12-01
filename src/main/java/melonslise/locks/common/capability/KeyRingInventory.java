package melonslise.locks.common.capability;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nonnull;

import melonslise.locks.Locks;
import melonslise.locks.common.key.KeyCredentials;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * A key ring's contents, stored in the ring's own NBT ({@code Items}, one entry per used slot).
 *
 * <p>A real inventory contract, the same for every caller (the ring screen, other mods holding the capability, Curios):
 * <ul>
 * <li>only ordinary paired keys with a well-formed credential go in ({@link KeyCredentials#isRingStorable}); rings,
 * blanks, picks, the Master Key, unpaired or malformed keys and unrelated items are refused here, not just by the GUI;</li>
 * <li>simulation never writes anything; bad slot indexes and non-positive amounts change nothing;</li>
 * <li>reads go through a validated decode ({@link RingLayout}) of the current backing list, cached only for that exact
 * list object, so a replaced tag or list can never be read through a stale index;</li>
 * <li>{@link #getStackInSlot} returns a copy: changing it changes nothing. Every change goes through
 * {@link #setStackInSlot}, {@link #insertItem} or {@link #extractItem}, which write the ring's NBT.</li>
 * </ul>
 *
 * <p>Entries an older build stored that do not pass validation (a nested ring, a blank, a duplicate slot, an index out of
 * range, an unknown item) are never used as credentials and never deleted: the first write moves them to
 * {@code Quarantine}, and {@link #recoverQuarantine} hands every recoverable item back to the ring's owner once, when they
 * open it. Stack sizes above an item's own maximum cannot come from normal play; the excess is dropped from the
 * ring and logged.
 */
public class KeyRingInventory implements IItemHandlerModifiable
{
	public static final String KEY_ITEMS = "Items", KEY_QUARANTINE = "Quarantine";
	// Bounds what a corrupted or hostile ring can make the server keep around.
	public static final int MAX_QUARANTINE = 64;

	// Shared, never modified: the decode source for a ring with no Items list at all.
	private static final ListTag NO_ITEMS = new ListTag();

	public final int size;
	public final ItemStack stack;

	// Cache of the last decode, valid only while the stack's Items list is this exact object.
	private ListTag decodedFrom;
	private ItemStack[] slots;
	private int[] rejected = new int[0];

	public KeyRingInventory(ItemStack stack, int rows, int col)
	{
		this.size = rows * col;
		this.stack = stack;
	}

	/** Copies of the validated, non-empty contents of a key ring, through its own capability. Read-only. */
	public static List<ItemStack> validatedContents(ItemStack ring)
	{
		IItemHandler handler = ring.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
		return handler instanceof KeyRingInventory inv ? inv.snapshot() : List.of();
	}

	private static ListTag itemsList(ItemStack ring)
	{
		CompoundTag tag = ring.getTag();
		if(tag == null || !tag.contains(KEY_ITEMS, Tag.TAG_LIST))
			return NO_ITEMS;
		return tag.getList(KEY_ITEMS, Tag.TAG_COMPOUND);
	}

	private ItemStack[] contents()
	{
		ListTag list = itemsList(this.stack);
		if(list != this.decodedFrom || this.slots == null)
		{
			int[] excess = { 0 };
			RingLayout.Decoded<ItemStack> decoded = RingLayout.decode(list, this.size, entry ->
			{
				ItemStack item = ItemStack.of(entry);
				if(!KeyCredentials.isRingStorable(item))
					return null;
				int max = Math.min(this.getSlotLimit(0), item.getMaxStackSize());
				if(item.getCount() > max)
				{
					excess[0] += item.getCount() - max;
					item.setCount(max);
				}
				return item;
			});
			ItemStack[] out = new ItemStack[this.size];
			for(int s = 0; s < this.size; ++s)
			{
				ItemStack item = decoded.at(s);
				out[s] = item == null ? ItemStack.EMPTY : item;
			}
			if(excess[0] > 0)
				Locks.LOGGER.warn("A key ring stored {} more item(s) than its stacks can hold; the excess is ignored", excess[0]);
			this.slots = out;
			this.rejected = decoded.rejected().toIntArray();
			this.decodedFrom = list;
		}
		return this.slots;
	}

	/** Copies of every non-empty validated slot, in slot order. */
	public List<ItemStack> snapshot()
	{
		List<ItemStack> out = new ArrayList<>(this.size);
		for(ItemStack item : this.contents())
			if(!item.isEmpty())
				out.add(item.copy());
		return out;
	}

	/** How many slots hold a key. For the ring's model; allocates nothing. */
	public int occupiedSlots()
	{
		int n = 0;
		for(ItemStack item : this.contents())
			if(!item.isEmpty())
				++n;
		return n;
	}

	/** Stored entries that are not usable contents (see the class description). */
	public int rejectedEntries()
	{
		this.contents();
		return this.rejected.length;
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
		return this.validSlot(slot) ? this.contents()[slot].copy() : ItemStack.EMPTY;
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
		ItemStack existing = this.contents()[slot];
		int limit = Math.min(this.getSlotLimit(slot), stack.getMaxStackSize());
		if(!existing.isEmpty())
		{
			if(!ItemHandlerHelper.canItemStacksStack(stack, existing))
				return stack;
			limit -= existing.getCount();
		}
		if(limit <= 0)
			return stack;
		int accepted = Math.min(limit, stack.getCount());
		if(!simulate)
			this.write(slot, existing.isEmpty() ? ItemHandlerHelper.copyStackWithSize(stack, accepted) : ItemHandlerHelper.copyStackWithSize(existing, existing.getCount() + accepted));
		return accepted == stack.getCount() ? ItemStack.EMPTY : ItemHandlerHelper.copyStackWithSize(stack, stack.getCount() - accepted);
	}

	@Override
	public ItemStack extractItem(int slot, int amount, boolean simulate)
	{
		if(amount <= 0 || !this.validSlot(slot))
			return ItemStack.EMPTY;
		ItemStack existing = this.contents()[slot];
		if(existing.isEmpty())
			return ItemStack.EMPTY;
		int taken = Math.min(amount, existing.getCount());
		ItemStack out = ItemHandlerHelper.copyStackWithSize(existing, taken);
		if(!simulate)
			this.write(slot, taken >= existing.getCount() ? ItemStack.EMPTY : ItemHandlerHelper.copyStackWithSize(existing, existing.getCount() - taken));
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
	 * Rewrites the ring's NBT from its validated contents with one slot replaced. Entries the decode rejected move to
	 * {@code Quarantine} (bounded) in the same write, so a quarantined entry can never shadow a slot that was just written.
	 */
	private void write(int slot, ItemStack value)
	{
		ItemStack[] current = this.contents();
		ListTag old = this.decodedFrom;
		int[] rejected = this.rejected;
		CompoundTag tag = this.stack.getOrCreateTag();
		ListTag fresh = new ListTag();
		ItemStack[] next = Arrays.copyOf(current, current.length);
		next[slot] = value;
		for(int s = 0; s < this.size; ++s)
		{
			if(next[s].isEmpty())
				continue;
			CompoundTag entry = new CompoundTag();
			entry.putInt(RingLayout.KEY_SLOT, s);
			next[s].save(entry);
			fresh.add(entry);
		}
		if(rejected.length > 0)
			quarantine(tag, old, rejected);
		tag.put(KEY_ITEMS, fresh);
		this.decodedFrom = fresh;
		this.slots = next;
		this.rejected = new int[0];
	}

	private static void quarantine(CompoundTag tag, ListTag source, int[] indices)
	{
		ListTag held = tag.contains(KEY_QUARANTINE, Tag.TAG_LIST) ? tag.getList(KEY_QUARANTINE, Tag.TAG_COMPOUND) : new ListTag();
		int dropped = 0;
		for(int index : indices)
		{
			if(index < 0 || index >= source.size() || !(source.get(index) instanceof CompoundTag entry))
				continue;
			if(held.size() >= MAX_QUARANTINE)
			{
				++dropped;
				continue;
			}
			held.add(entry.copy());
		}
		tag.put(KEY_QUARANTINE, held);
		Locks.LOGGER.warn("Moved {} unusable key ring entr{} to quarantine{}", indices.length - dropped, indices.length - dropped == 1 ? "y" : "ies",
			dropped > 0 ? " (" + dropped + " more over the limit of " + MAX_QUARANTINE + " were discarded)" : "");
	}

	/**
	 * Server side, when the ring's owner opens it: sets unusable entries aside, then returns every quarantined entry that
	 * is still a real item to the player (into their inventory, or at their feet when it is full), exactly once, since a
	 * returned entry leaves the ring. Entries for items that no longer exist stay quarantined untouched. Returns how many
	 * items were handed back.
	 */
	public int recoverQuarantine(Player player)
	{
		if(this.rejectedEntries() > 0)
		{
			// A rewrite with no change moves rejected entries aside.
			int first = 0;
			this.write(first, this.contents()[first]);
		}
		CompoundTag tag = this.stack.getTag();
		if(tag == null || !tag.contains(KEY_QUARANTINE, Tag.TAG_LIST))
			return 0;
		ListTag held = tag.getList(KEY_QUARANTINE, Tag.TAG_COMPOUND);
		ListTag kept = new ListTag();
		int returned = 0;
		for(int i = 0; i < held.size(); ++i)
		{
			CompoundTag entry = held.getCompound(i);
			ItemStack item = ItemStack.of(entry);
			if(item.isEmpty())
			{
				kept.add(entry);
				continue;
			}
			int max = item.getMaxStackSize();
			if(item.getCount() > max)
			{
				Locks.LOGGER.warn("A quarantined key ring entry held {} x {}; returning {}", item.getCount(), item.getItem(), max);
				item.setCount(max);
			}
			player.getInventory().placeItemBackInInventory(item);
			++returned;
		}
		if(kept.isEmpty())
			tag.remove(KEY_QUARANTINE);
		else
			tag.put(KEY_QUARANTINE, kept);
		if(returned > 0)
			Locks.LOGGER.info("Returned {} item(s) set aside from {}'s key ring", returned, player.getGameProfile().getName());
		return returned;
	}
}
