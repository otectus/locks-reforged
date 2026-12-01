package melonslise.locks.common.service;

import java.util.ArrayList;
import java.util.List;

import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.LocksUtil;
import melonslise.locks.mixin.CompoundContainerAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Matches open container views to the inventory positions a lock protects.
 *
 * <p>Supported views: {@link ChestMenu} backed by a block entity (chests, trapped chests, barrels, and modded
 * containers that reuse the vanilla chest menu) or by a joined double chest, whose two halves are both protected
 * positions; and the hopper, dispenser/dropper and shulker box menus ({@link View}). Arbitrary custom menus are not
 * claimed: a mod with its own menu needs its own adapter here. Create vaults have no menu at all.
 */
public final class ContainerViewGuard
{
	private ContainerViewGuard() {}

	/** A vanilla menu that shows one block inventory; implemented by the menu mixins. */
	public interface View
	{
		Container locks$viewedContainer();
	}

	/** The block inventory a supported menu shows, or null for any other menu. */
	private static Container viewed(AbstractContainerMenu menu)
	{
		if(menu instanceof ChestMenu chest)
			return chest.getContainer();
		if(menu instanceof View view)
			return view.locks$viewedContainer();
		return null;
	}

	/** The protected positions behind a supported view, or an empty list for any other menu. */
	public static List<BlockPos> protectedPositions(AbstractContainerMenu menu)
	{
		Container container = viewed(menu);
		return container == null ? List.of() : positionsOf(container, null);
	}

	public static List<BlockPos> positionsOf(Container container, Level expectedLevel)
	{
		if(container instanceof BlockEntity be)
			return expectedLevel == null || be.getLevel() == expectedLevel ? List.of(be.getBlockPos()) : List.of();
		if(container instanceof CompoundContainerAccessor joined)
		{
			List<BlockPos> out = new ArrayList<>(2);
			out.addAll(positionsOf(joined.locks$getFirst(), expectedLevel));
			out.addAll(positionsOf(joined.locks$getSecond(), expectedLevel));
			return out;
		}
		return List.of();
	}

	/**
	 * Whether a joined double chest has a locked half, for automation (no player, so no Awareness exemption). A single
	 * block's container is checked at its own position by the caller already.
	 */
	public static boolean isLockedForAutomation(Container container, Level level)
	{
		if(!(container instanceof CompoundContainerAccessor))
			return false;
		for(BlockPos pos : positionsOf(container, level))
			if(level.hasChunkAt(pos) && LocksUtil.locked(level, pos))
				return true;
		return false;
	}

	/**
	 * Whether any position behind this inventory is locked against the player. Uses the same per-player rule as the
	 * block itself, so an Awareness owner keeps their own view. Server-side only; never loads a chunk.
	 */
	public static boolean isLockedAgainst(Container container, Player player)
	{
		Level level = player.level();
		if(level.isClientSide)
			return false;
		for(BlockPos pos : positionsOf(container, level))
			if(LocksUtil.lockedAgainst(level, pos, player))
				return true;
		return false;
	}

	/**
	 * Closes every supported view of an inventory inside {@code bounds}, through {@link ServerPlayer#closeContainer}
	 * so the carried cursor stack goes back to the player like any normal close. Unrelated menus — crafting tables,
	 * a chest next door, the player's own inventory — stay open. Returns how many views were closed.
	 */
	public static int closeViews(ServerLevel level, Cuboid6i bounds)
	{
		int closed = 0;
		for(ServerPlayer player : List.copyOf(level.players()))
		{
			AbstractContainerMenu menu = player.containerMenu;
			Container container = menu == player.inventoryMenu ? null : viewed(menu);
			if(container == null)
				continue;
			for(BlockPos pos : positionsOf(container, level))
				if(bounds.intersects(pos))
				{
					player.closeContainer();
					++closed;
					break;
				}
		}
		return closed;
	}
}
