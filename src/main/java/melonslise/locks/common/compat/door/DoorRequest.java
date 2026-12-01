package melonslise.locks.common.compat.door;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * One native request against a door, as seen at a guarded entry point. The actor is whoever the native call names:
 * a player for an interaction, a mob for AI, or nobody for redstone, sensors and scheduled ticks. Only a player the
 * guard has validated itself becomes an Awareness-capable actor; see {@link DoorGuard}.
 */
public record DoorRequest(Kind kind, @Nullable Entity actor, boolean open, @Nullable Direction facing, ItemStack held, @Nullable Block neighbor)
{
	public enum Kind
	{
		/** {@code BlockState#useItemOn} or {@code #useWithoutItem}: a click, or another mod calling the dispatcher for a neighbouring leaf. */
		USE,
		/** {@code BlockState#handleNeighborChanged}: redstone and other neighbour updates. */
		NEIGHBOR_CHANGED,
		/** A setter such as {@code DoorBlock#setOpen} or a mod's own one (AI, contraptions, other mods). */
		SET_OPEN,
		/** A mod's own toggle helper, called directly. {@link #open} and {@link #facing} carry its arguments. */
		HELPER,
		/** A scheduled tick that the block uses to change its own state. */
		TICK
	}

	public static DoorRequest use(Player player, ItemStack held)
	{
		return new DoorRequest(Kind.USE, player, false, null, held, null);
	}

	/** @param neighbor the block whose change caused the update; doors ignore updates from their own kind */
	public static DoorRequest neighborChanged(@Nullable Block neighbor)
	{
		return new DoorRequest(Kind.NEIGHBOR_CHANGED, null, false, null, ItemStack.EMPTY, neighbor);
	}

	public static DoorRequest setOpen(@Nullable Entity actor, boolean open)
	{
		return new DoorRequest(Kind.SET_OPEN, actor, open, null, ItemStack.EMPTY, null);
	}

	public static DoorRequest helper(boolean open, @Nullable Direction facing)
	{
		return new DoorRequest(Kind.HELPER, null, open, facing, ItemStack.EMPTY, null);
	}

	public static DoorRequest tick()
	{
		return new DoorRequest(Kind.TICK, null, false, null, ItemStack.EMPTY, null);
	}
}
