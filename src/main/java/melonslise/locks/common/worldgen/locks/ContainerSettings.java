package melonslise.locks.common.worldgen.locks;

/**
 * The '[Generated Containers]' switches plus the trapped-chest switch, compiled from {@code locks-common.toml}. Like
 * {@link melonslise.locks.common.worldgen.LockGenerationPolicy.Settings}, {@link #DEFAULTS} is the single source of
 * the shipped defaults: the config spec reads them from here.
 *
 * @param enabled        'Enable Generated Container Locks': the master switch for automatic container locks
 * @param trappedChests  'Generate Trapped Chest Locks'
 * @param prefilled      'Include Prefilled Containers': generated containers with stored items and no loot table
 * @param moddedAdapters 'Enable Modded Container Adapters': containers from other mods, through registered adapters
 * @param lootr          'Include Lootr Containers': the opt-in Lootr adapter
 */
public record ContainerSettings(boolean enabled, boolean trappedChests, boolean prefilled, boolean moddedAdapters, boolean lootr,
	UnknownLootPolicy unknownPolicy, DiagnosticsLevel diagnostics)
{
	public static final ContainerSettings DEFAULTS = new ContainerSettings(true, true, true, true, false, UnknownLootPolicy.WEIGHTED_RANDOM_LOCK,
		DiagnosticsLevel.OFF);

	/** Used before the common config first loads. */
	public static final ContainerSettings INACTIVE = new ContainerSettings(false, false, false, false, false, UnknownLootPolicy.SKIP_UNKNOWN,
		DiagnosticsLevel.OFF);
}
