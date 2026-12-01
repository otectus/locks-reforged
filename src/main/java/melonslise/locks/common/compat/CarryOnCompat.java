package melonslise.locks.common.compat;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import melonslise.locks.common.util.Lockable;
import melonslise.locks.common.util.LocksUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.fml.ModList;

import java.util.UUID;

/**
 * Soft compatibility with the Carry On mod ("carryon"): when a player picks up a locked/lockable
 * block, the existing lock is moved with it instead of being orphaned. This class is the gate +
 * authorization policy; the actual lock movement lives in {@link CarriedLockTransfer} and the thin
 * mixins under {@code melonslise.locks.mixin.carryon}. Follows the same optional-dep pattern as
 * {@link CuriosHelper} — everything here is inert unless {@code carryon} is installed and enabled.
 */
public final class CarryOnCompat
{
	private static boolean carryOnLoaded = false;
	private static boolean curiosLoaded = false;
	// Whether the Carry On adapter was actually COMPILED into this build. The mixins under
	// melonslise.locks.mixin.carryon are excluded from the source set when the Carry On jar is not vendored, so
	// the mod being installed says nothing about whether this jar can talk to it.
	private static boolean adapterCompiled = false;

	private static final String ADAPTER_CLASS = "melonslise.locks.mixin.carryon.CarryOnDataMixin";

	// Marks the block position currently being picked up by an authorized Carry On carry, so that
	// LocksForgeEvents.onBlockBreak (which Carry On triggers as its pickup gate) does not veto it.
	// Server pickup runs on the main thread; the marker is scoped to the single tryPickUpBlock call.
	private static final ThreadLocal<BlockPos> AUTHORIZED_PICKUP = new ThreadLocal<>();

	private CarryOnCompat() {}

	public static void init()
	{
		carryOnLoaded = ModList.get().isLoaded("carryon");
		curiosLoaded = ModList.get().isLoaded("curios");
		adapterCompiled = adapterPresent();
		if (adapterCompiled && carryOnLoaded)
			Locks.LOGGER.info("Carry On detected and the Locks adapter is present — locks will be carried with their blocks");
		else if (carryOnLoaded)
			Locks.LOGGER.warn("Carry On is installed but this Locks build was compiled without the Carry On adapter — locks will NOT be carried with their blocks");
		else if (adapterCompiled)
			Locks.LOGGER.debug("Carry On adapter compiled in, but Carry On is not installed");
	}

	// Looks for the adapter's class file instead of loading the class. The adapter is a mixin class, and the mixin
	// system refuses to load mixin classes directly, so the Class.forName probe used in 1.7.5 always failed and
	// reported the adapter missing — which switched the whole Carry On integration off. A resource lookup loads
	// nothing and is true exactly when the build compiled the adapter in.
	private static boolean adapterPresent()
	{
		String resource = ADAPTER_CLASS.replace('.', '/') + ".class";
		return CarryOnCompat.class.getClassLoader().getResource(resource) != null;
	}

	public static boolean isCarryOnLoaded()
	{
		return carryOnLoaded;
	}

	/** Whether this build actually contains the compiled Carry On adapter. */
	public static boolean isAdapterCompiled()
	{
		return adapterCompiled;
	}

	/** True when the adapter is compiled in, Carry On is present, and the compatibility master toggle is on. */
	public static boolean enabled()
	{
		return adapterCompiled && carryOnLoaded && LocksServerConfig.CARRYON_ENABLE.get();
	}

	public static boolean denyPartialMultiBlock()
	{
		return LocksServerConfig.CARRYON_DENY_PARTIAL_MULTIBLOCK.get();
	}

	public static boolean logTransfers()
	{
		return LocksServerConfig.CARRYON_LOG_TRANSFERS.get();
	}

	public static void log(String msg, Object... args)
	{
		if (logTransfers())
			Locks.LOGGER.info("[CarryOn] " + msg, args);
	}

	/**
	 * Whether {@code player} may carry away a block covered by {@code lkb}. Unlocked lockables are
	 * always movable. Locked ones respect the config: optionally forbidden outright, optionally
	 * requiring authorization (matching key / key ring / master key anywhere in the inventory,
	 * Awareness owner, or creative). Because Carry On requires empty hands to pick up, the whole
	 * inventory is scanned rather than just the held item: a deliberate, separate policy from a click,
	 * which only ever reads the held item. Credentials are read through the same validated rules as
	 * everywhere else, never written.
	 */
	public static boolean canMoveLockedBlock(Player player, Lockable lkb)
	{
		if (!lkb.lock.isLocked())
			return true;
		if (!LocksServerConfig.CARRYON_ALLOW_LOCKED.get())
			return false;
		if (!LocksServerConfig.CARRYON_REQUIRE_AUTH.get())
			return true;
		if (player.isCreative())
			return true;

		Credential credential = lkb.lock.credential;

		Inventory inv = player.getInventory();
		if (hasMatchingCredential(inv.items, credential) || hasMatchingCredential(inv.offhand, credential))
			return true;

		// Awareness: the player who placed the lock can carry it without a key.
		if (LocksUtil.ownsAwareness(lkb, player))
			return true;

		// Curios key rings (worn in a curio slot rather than the main inventory).
		if (curiosLoaded && CuriosHelper.wornCredentials(player).contains(credential))
			return true;

		return false;
	}

	private static boolean hasMatchingCredential(Iterable<ItemStack> stacks, Credential credential)
	{
		for (ItemStack stack : stacks)
		{
			switch (KeyCredentials.classify(stack))
			{
				case MASTER_KEY:
					return true;
				case KEY:
					if (KeyCredentials.keyMatches(stack, credential))
						return true;
					break;
				case KEY_RING:
					if (KeyCredentials.ringCredentials(stack).contains(credential))
						return true;
					break;
				default:
					break;
			}
		}
		return false;
	}

	public static void markAuthorizedPickup(BlockPos pos)
	{
		AUTHORIZED_PICKUP.set(pos);
	}

	public static void clearAuthorizedPickup()
	{
		AUTHORIZED_PICKUP.remove();
	}

	/** Read by LocksForgeEvents.onBlockBreak to let an authorized Carry On pickup through. */
	public static boolean isAuthorizedPickup(BlockPos pos)
	{
		BlockPos marked = AUTHORIZED_PICKUP.get();
		return marked != null && marked.equals(pos);
	}
}
