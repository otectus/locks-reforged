package melonslise.locks.common.compat.create;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.config.LocksServerConfig;

/**
 * Which Create release is installed and which of Locks' Create hooks actually applied to it.
 *
 * <p>Two release lines are supported, each verified against a pinned artifact: <b>0.5.1</b> (0.5.1.j) and <b>6.0</b>
 * (6.0.8). Every hook lives in {@code locks_create.mixins.json} and is selected by {@code CreateCompatMixinPlugin}, which
 * checks the installed version and the target's real bytecode before applying anything, and records the outcome here.
 * The vault adapter is active only when every vault hook applied; anything else is reported at startup and new vault
 * locks are refused with a clear message instead of protecting part of a vault. Nothing here loads a Create class.
 */
public final class CreateCompat
{
	public static final String MOD_ID = "create";
	private static final String PKG = "melonslise.locks.mixin.compat.create.";
	public static final String VAULT_ENTITY_HOOK = PKG + "ItemVaultBlockEntityMixin", VAULT_BLOCK_HOOK = PKG + "ItemVaultBlockMixin",
		CONNECTIVITY_HOOK = PKG + "ConnectivityHandlerMixin", CONTRAPTION_HOOK = PKG + "ContraptionMixin", CRAFTER_HOOK = PKG + "MechanicalCrafterBlockEntityMixin";
	/** Every hook a protected vault depends on: its inventory guard, wrench refusal, merge refusal and movement refusal. */
	public static final Set<String> VAULT_HOOKS = Set.of(VAULT_ENTITY_HOOK, VAULT_BLOCK_HOOK, CONNECTIVITY_HOOK, CONTRAPTION_HOOK);

	public enum Family
	{
		V0_5_1("0.5.1"),
		V6_0("6.0");

		public final String line;

		Family(String line)
		{
			this.line = line;
		}
	}

	private CreateCompat() {}

	@Nullable
	public static String version()
	{
		return DoorCompat.modVersion(MOD_ID);
	}

	public static boolean installed()
	{
		return INSTALLED;
	}

	// Resolved once: mod presence cannot change while the game runs.
	private static final boolean INSTALLED = version() != null;

	/** The supported release line of an installed version, or null when it is not one this build was verified against. */
	@Nullable
	public static Family family(@Nullable String version)
	{
		if(DoorCompat.versionIn(version, Family.V0_5_1.line))
			return Family.V0_5_1;
		if(DoorCompat.versionIn(version, Family.V6_0.line))
			return Family.V6_0;
		return null;
	}

	// ---- Hook bookkeeping -------------------------------------------------------------------------------------------

	private static final Map<String, DoorCompat.Hook> HOOKS = new ConcurrentHashMap<>();

	public static void recordHook(String mixin, String target, DoorCompat.HookState state, String reason)
	{
		HOOKS.merge(mixin, new DoorCompat.Hook(mixin, target, state, reason), (old, now) -> old.state() == DoorCompat.HookState.APPLIED ? old : now);
	}

	public static Map<String, DoorCompat.Hook> hooks()
	{
		return new TreeMap<>(HOOKS);
	}

	public static boolean applied(String mixin)
	{
		DoorCompat.Hook hook = HOOKS.get(mixin);
		return hook != null && hook.state() == DoorCompat.HookState.APPLIED;
	}

	/**
	 * Applies every accepted hook now instead of whenever Create first uses its class, so the startup summary and the
	 * adapter's support decision rest on confirmed hooks. Loading a class does not initialize it.
	 */
	public static void confirmHooks()
	{
		if(!INSTALLED)
			return;
		for(DoorCompat.Hook hook : HOOKS.values())
		{
			if(hook.state() != DoorCompat.HookState.ACCEPTED)
				continue;
			try
			{
				Class.forName(hook.target(), false, CreateCompat.class.getClassLoader());
			}
			catch(Throwable t)
			{
				recordHook(hook.mixin(), hook.target(), DoorCompat.HookState.REFUSED, "target could not be loaded: " + t);
			}
		}
	}

	// ---- Support ------------------------------------------------------------------------------------------------

	/** Whether vault locks are fully protected by this build on the installed Create. */
	public static boolean vaultsSupported()
	{
		if(!INSTALLED || family(version()) == null)
			return false;
		for(String hook : VAULT_HOOKS)
			if(!applied(hook))
				return false;
		return true;
	}

	/** Whether new vault locks may be placed: supported, and switched on in the server config. */
	public static boolean vaultsEnabled()
	{
		return vaultsSupported() && (!LocksServerConfig.SPEC.isLoaded() || LocksServerConfig.CREATE_ENABLE_VAULTS.get());
	}

	/** Whether the mechanical crafter returns the source of a key pairing. */
	public static boolean crafterSupported()
	{
		return INSTALLED && family(version()) != null && applied(CRAFTER_HOOK);
	}

	public static void logStartupSummary()
	{
		if(!INSTALLED)
			return;
		String version = version();
		Family family = family(version);
		if(family == null)
			Locks.LOGGER.error("Create {} is installed, but Locks Reforged supports Create vault locks only on Create 0.5.1.x and 6.0.x. New locks on item vaults are refused; mechanical crafters do not pair keys.", version);
		for(DoorCompat.Hook hook : hooks().values())
			if(hook.state() == DoorCompat.HookState.APPLIED)
				Locks.LOGGER.info("Create hook {} applied to {}", hook.mixin().substring(PKG.length()), hook.target());
			else
				Locks.LOGGER.warn("Create hook {} not applied to {}: {}", hook.mixin().startsWith(PKG) ? hook.mixin().substring(PKG.length()) : hook.mixin(), hook.target(), hook.reason());
		if(vaultsSupported())
			Locks.LOGGER.info("Create {} detected ({} line): item vaults lock whole, locked vaults refuse automation, and vaults with a lock cannot be rebuilt or moved", version, family.line);
		else if(family != null)
			Locks.LOGGER.error("Create {} detected but the vault adapter is incomplete; new locks on item vaults are refused", version);
		if(family != null && !crafterSupported())
			Locks.LOGGER.warn("Create {}: the mechanical crafter hook did not apply; key pairing in mechanical crafters is refused", version);
	}
}
