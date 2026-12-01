package melonslise.locks.common.item;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.mojang.serialization.Codec;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * The slot-indexed contents of a key ring, as an immutable component value.
 *
 * Slot positions are exact: index in the list is the slot, and an empty slot holds ItemStack.EMPTY. Every
 * stack is copied on the way in and on the way out, because NeoForge requires component values to behave
 * immutably for the component map's hash/equality semantics to hold.
 */
public record KeyRingContents(List<ItemStack> slots)
{
	public static final Codec<KeyRingContents> CODEC = ItemStack.OPTIONAL_CODEC.listOf().xmap(KeyRingContents::new, KeyRingContents::slots);

	public static final StreamCodec<RegistryFriendlyByteBuf, KeyRingContents> STREAM_CODEC =
		ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()).map(KeyRingContents::new, KeyRingContents::slots);

	public KeyRingContents(List<ItemStack> slots)
	{
		List<ItemStack> copy = new ArrayList<>(slots.size());
		for(ItemStack stack : slots)
			copy.add(stack.copy());
		this.slots = Collections.unmodifiableList(copy);
	}

	public static KeyRingContents empty(int size)
	{
		List<ItemStack> slots = new ArrayList<>(size);
		for(int a = 0; a < size; ++a)
			slots.add(ItemStack.EMPTY);
		return new KeyRingContents(slots);
	}

	/** Never expose mutable ItemStacks from the component, including through the record accessor. */
	@Override
	public List<ItemStack> slots()
	{
		return this.slots.stream().map(ItemStack::copy).toList();
	}

	public int size()
	{
		return this.slots.size();
	}

	/** A copy of the stack in the slot, or EMPTY when the slot is outside this value's range. */
	public ItemStack get(int slot)
	{
		return slot < 0 || slot >= this.slots.size() ? ItemStack.EMPTY : this.slots.get(slot).copy();
	}

	/** A new value with one slot replaced, grown with empty slots if the index is past the end. */
	public KeyRingContents withSlot(int slot, ItemStack stack)
	{
		List<ItemStack> next = new ArrayList<>(this.slots);
		while(next.size() <= slot)
			next.add(ItemStack.EMPTY);
		next.set(slot, stack);
		return new KeyRingContents(next);
	}

	// ItemStack has no value equality, so the record's generated equals/hashCode would compare identities and
	// make two structurally identical key rings look different to the component map.
	@Override
	public boolean equals(Object other)
	{
		if(this == other)
			return true;
		if(!(other instanceof KeyRingContents that) || that.slots.size() != this.slots.size())
			return false;
		for(int a = 0; a < this.slots.size(); ++a)
			if(!ItemStack.matches(this.slots.get(a), that.slots.get(a)))
				return false;
		return true;
	}

	@Override
	public int hashCode()
	{
		int hash = 1;
		for(ItemStack stack : this.slots)
			hash = hash * 31 + (stack.isEmpty() ? 0 : ItemStack.hashItemAndComponents(stack) * 31 + stack.getCount());
		return hash;
	}
}
