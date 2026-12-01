package melonslise.locks.common.compat.door;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;

/**
 * Which door mods are installed, at which versions, and which of Locks' protection hooks actually applied to them.
 *
 * <p>The mixin plugin ({@code DoorCompatMixinPlugin}) records every compatibility mixin it accepts or refuses here,
 * together with the reason, and confirms the ones that really applied. An adapter is {@link Support#SUPPORTED} only
 * when its mod is a supported version and every hook it needs is confirmed; anything else is a clear, logged
 * unsupported combination. New locks are then refused on those doors, while existing locks keep the protection the
 * remaining hooks give and keep their data; nothing claims support it does not have.
 */
public final class DoorCompat
{
	private DoorCompat() {}

	public record Support(boolean supported, String reason)
	{
		public static final Support OK = new Support(true, "supported");

		public static Support unsupported(String reason)
		{
			return new Support(false, reason);
		}
	}

	public enum HookState
	{
		/** The plugin accepted the mixin; it applies when its target class loads. */
		ACCEPTED,
		/** The mixin was applied to its target. */
		APPLIED,
		/** The plugin refused it: the mod is absent, unsupported, or the target signature is missing. */
		REFUSED
	}

	public record Hook(String mixin, String target, HookState state, String reason) {}

	// Written by the mixin plugin during early bootstrap, read at runtime. Keyed by mixin class name.
	private static final Map<String, Hook> HOOKS = new ConcurrentHashMap<>();

	// ---- Mod detection (safe both during mixin bootstrap and at runtime) --------------------------------------------

	/** The installed version string of a mod, or null when it is absent. Uses LoadingModList so it works early. */
	@Nullable
	public static String modVersion(String modId)
	{
		try
		{
			if(ModList.get() != null)
				return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getVersion().toString()).orElse(null);
		}
		catch(Throwable ignored) {}
		try
		{
			LoadingModList list = LoadingModList.get();
			if(list == null)
				return null;
			ModFileInfo file = list.getModFileById(modId);
			if(file == null)
				return null;
			return file.getMods().stream().filter(m -> m.getModId().equals(modId)).findFirst().map(m -> m.getVersion().toString()).orElse(null);
		}
		catch(Throwable t)
		{
			return null;
		}
	}

	public static boolean isLoaded(String modId)
	{
		return modVersion(modId) != null;
	}

	// ---- Version policy ---------------------------------------------------------------------------------------------

	/** The Macaw's Doors garage family for an installed version, or null when the version is not supported. */
	@Nullable
	public static String macawGarageFamily(@Nullable String version)
	{
		if(version == null)
			return null;
		return switch(version)
		{
			case "1.1.5" -> "retracting";
			case "1.1.2" -> "persistent";
			default -> null;
		};
	}

	/** Whether a version string starts with one of the verified release lines. */
	public static boolean versionIn(@Nullable String version, String... prefixes)
	{
		if(version == null)
			return false;
		for(String prefix : prefixes)
			if(version.equals(prefix) || version.startsWith(prefix + ".") || version.startsWith(prefix + "-"))
				return true;
		return false;
	}

	// ---- Hook bookkeeping -------------------------------------------------------------------------------------------

	public static void recordHook(String mixin, String target, HookState state, String reason)
	{
		// Once applied, a hook stays applied: a later refusal for another target of the same mixin cannot undo it.
		HOOKS.merge(mixin, new Hook(mixin, target, state, reason), (old, now) -> old.state() == HookState.APPLIED ? old : now);
	}

	public static Map<String, Hook> hooks()
	{
		return new TreeMap<>(HOOKS);
	}

	/**
	 * Whether every named hook was confirmed applied. A hook that was accepted but whose target class never loaded
	 * is not yet confirmed; door classes load during block registration, so by the time a world runs every hook for an
	 * installed door mod has either applied or been refused.
	 */
	public static boolean hooksApplied(Set<String> mixins)
	{
		for(String mixin : mixins)
		{
			Hook hook = HOOKS.get(mixin);
			if(hook == null || hook.state() != HookState.APPLIED)
				return false;
		}
		return true;
	}

	@Nullable
	public static Hook hook(String mixin)
	{
		return HOOKS.get(mixin);
	}

	// ---- Configuration ----------------------------------------------------------------------------------------------

	/** Whether new door-aware locks may be placed on a mod's doors. Existing locks are enforced regardless. */
	public static boolean discoveryEnabled(String modId)
	{
		if(!LocksServerConfig.SPEC.isLoaded())
			return true;
		if(!LocksServerConfig.DOOR_COMPAT_ENABLE.get())
			return "minecraft".equals(modId);
		return switch(modId)
		{
			case "mcwdoors" -> LocksServerConfig.DOOR_DISCOVER_MACAW.get();
			case "dramaticdoors" -> LocksServerConfig.DOOR_DISCOVER_DRAMATIC.get();
			case "manyideas_core" -> LocksServerConfig.DOOR_DISCOVER_MANYIDEAS.get();
			case "create" -> LocksServerConfig.DOOR_DISCOVER_CREATE.get();
			default -> true;
		};
	}

	public static DoorLimits limits()
	{
		if(!LocksServerConfig.SPEC.isLoaded())
			return DoorLimits.DEFAULTS;
		return new DoorLimits(LocksServerConfig.MAX_DOOR_MEMBERS.get(), LocksServerConfig.MAX_DOOR_OPERATION_BLOCKS.get(), LocksServerConfig.MAX_DOOR_SPAN.get());
	}

	// ---- Diagnostics ------------------------------------------------------------------------------------------------

	private static final Map<String, AtomicLong> LAST_LOGGED = new ConcurrentHashMap<>();
	private static final long LOG_INTERVAL_MS = 30_000L;

	/**
	 * A rate-limited technical diagnostic: at most one line per key every 30 seconds, and only with
	 * {@code Log Door Compatibility Diagnostics} on. Repeated automated failures (redstone, AI) therefore stay quiet.
	 */
	public static void diagnostic(String key, String message, Object... args)
	{
		if(!LocksServerConfig.SPEC.isLoaded() || !LocksServerConfig.LOG_DOOR_DIAGNOSTICS.get())
			return;
		long now = System.currentTimeMillis();
		AtomicLong last = LAST_LOGGED.computeIfAbsent(key, k -> new AtomicLong(0L));
		long prev = last.get();
		if(now - prev < LOG_INTERVAL_MS || !last.compareAndSet(prev, now))
			return;
		Locks.LOGGER.info("[Doors] " + message, args);
	}

	/** One summary at server start: which door mods were found, at which versions, and what Locks did about each. */
	public static void logStartupSummary()
	{
		// Only door families that actually have blocks registered. A family whose classes never loaded (Dramatic Doors'
		// Create-style doors without Create, for example) has nothing to protect, and its hook could not apply anyway.
		java.util.Set<DoorAdapter> present = new java.util.LinkedHashSet<>();
		for(net.minecraft.world.level.block.Block block : BuiltInRegistries.BLOCK)
		{
			String family = DoorAdapterRegistry.familyOf(block);
			DoorAdapter adapter = family == null ? null : DoorAdapterRegistry.byFamily(family);
			if(adapter != null)
				present.add(adapter);
		}
		for(DoorAdapter adapter : DoorAdapterRegistry.adapters())
		{
			if(!present.contains(adapter))
				continue;
			Support support = adapter.support();
			if(support.supported())
				Locks.LOGGER.info("Door compatibility '{}' active for {} {}", adapter.id(), adapter.modId(), String.valueOf(modVersion(adapter.modId())));
			else
				Locks.LOGGER.error("Door compatibility '{}' is UNAVAILABLE for {} {}: {}. New locks on these doors are refused; existing ones keep their data. "
					+ "Return to a supported version, or unlock and remove those locks there.", adapter.id(), adapter.modId(), String.valueOf(modVersion(adapter.modId())), support.reason());
		}
		// Hooks for an absent mod, for the other release family of an installed one, or for a setter the installed version
		// does not override are expected; anything else is worth a warning.
		for(Hook hook : hooks().values())
			if(hook.state() == HookState.REFUSED && !hook.reason().startsWith("absent") && !hook.reason().startsWith("no-override") && !hook.reason().contains("is not a verified version"))
				Locks.LOGGER.warn("Door compatibility hook {} on {} was not applied: {}", hook.mixin(), hook.target(), hook.reason());
			else if(hook.state() == HookState.REFUSED)
				Locks.LOGGER.debug("Door compatibility hook {} not applied: {}", hook.mixin(), hook.reason());
	}
}
