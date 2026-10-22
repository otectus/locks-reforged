package melonslise.locks.common.worldgen;

import java.util.List;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The rules for automatic lock generation, over plain values so they can be reasoned about and unit-tested without
 * a world. World-generation code gathers block, loot and structure facts and asks here; geometry lives in
 * {@link melonslise.locks.common.service.LockTargetResolver} and registration in {@link GeneratedLocks}.
 *
 * <p>Every refusal carries a {@link Rejection} so debug logging can say exactly why a candidate stayed unlocked.
 * These switches govern automatic generation only — never manual placement, existing locks, or {@code /locks ensure}.
 */
public final class LockGenerationPolicy
{
	public enum TargetKind
	{
		CHEST,
		BARREL,
		DOOR
	}

	public enum Rejection
	{
		DISABLED_CATEGORY("disabled_category"),
		EXCLUDED_DIMENSION("excluded_dimension"),
		BLACKLISTED_BLOCK("blacklisted_block"),
		NO_LOOT_TABLE("no_loot_table"),
		EXCLUDED_TABLE("excluded_table"),
		BELOW_VALUE_THRESHOLD("below_value_threshold"),
		CHANCE_FAILED("chance_failed"),
		EXISTING_LOCK("existing_lock"),
		UNSUPPORTED_TARGET("unsupported_target"),
		UNSUPPORTED_GEOMETRY("unsupported_geometry"),
		NON_CANONICAL_HALF("non_canonical_half"),
		UNAVAILABLE_CHUNK("unavailable_chunk"),
		OUTSIDE_STRUCTURE("outside_structure"),
		EXCLUDED_STRUCTURE("excluded_structure"),
		EMPTY_POOL("empty_pool");

		public final String id;

		Rejection(String id)
		{
			this.id = id;
		}
	}

	/**
	 * The scalar generation settings. {@link #DEFAULTS} is the single source of the shipped defaults: the common config
	 * spec reads its default values from here, so the defaults the tests check are the ones players get.
	 *
	 * @param barrelChanceOverride negative inherits {@code baseChance}; otherwise a probability in [0, 1]
	 */
	public record Settings(boolean chests, boolean barrels, boolean doors, double baseChance, double barrelChanceOverride,
		boolean barrelRequiresLootTable, double doorChance, boolean doorStructureOnly, double enchantChance)
	{
		public static final Settings DEFAULTS = new Settings(true, true, false, 1.0d, -1.0d, true, 0.10d, true, 0.4d);

		public boolean enabled(TargetKind kind)
		{
			return switch(kind)
			{
				case CHEST -> this.chests;
				case BARREL -> this.barrels;
				case DOOR -> this.doors;
			};
		}
	}

	public static final List<String> DEFAULT_DOOR_LOCKS = List.of("locks:wood_lock", "locks:copper_lock", "locks:iron_lock");
	public static final List<Integer> DEFAULT_DOOR_LOCK_WEIGHTS = List.of(4, 3, 1);

	private LockGenerationPolicy() {}

	/**
	 * Container eligibility before any random roll, or null when eligible. Order matters only for which reason is
	 * reported; every check must pass. Chests keep their historic rule (unresolved loot table required); barrels follow
	 * the same rule unless 'Barrel Requires Loot Table' is off. A denied loot table blocks only automatic generation.
	 */
	public static Rejection containerEligibility(Settings s, TargetKind kind, boolean dimensionExcluded, boolean blacklisted,
		boolean hasLootTable, boolean tableExcluded)
	{
		if(!s.enabled(kind))
			return Rejection.DISABLED_CATEGORY;
		if(dimensionExcluded)
			return Rejection.EXCLUDED_DIMENSION;
		if(blacklisted)
			return Rejection.BLACKLISTED_BLOCK;
		if(!hasLootTable && (kind == TargetKind.CHEST || (kind == TargetKind.BARREL && s.barrelRequiresLootTable())))
			return Rejection.NO_LOOT_TABLE;
		if(hasLootTable && tableExcluded)
			return Rejection.EXCLUDED_TABLE;
		return null;
	}

	/**
	 * Door eligibility before the chance roll, or null when eligible. A deny-listed structure always wins; with
	 * structure-only eligibility the door must sit inside a piece of an allowed structure.
	 *
	 * @param insideAllowedPiece the door is inside the bounding box of a piece belonging to a structure that passes the
	 *                           allowlist (an empty allowlist allows every structure) and is not deny-listed
	 * @param insideDeniedPiece  the door is inside a piece of a deny-listed structure
	 */
	public static Rejection doorEligibility(Settings s, boolean dimensionExcluded, boolean blacklisted, boolean insideAllowedPiece, boolean insideDeniedPiece)
	{
		if(!s.doors())
			return Rejection.DISABLED_CATEGORY;
		if(dimensionExcluded)
			return Rejection.EXCLUDED_DIMENSION;
		if(blacklisted)
			return Rejection.BLACKLISTED_BLOCK;
		if(insideDeniedPiece)
			return Rejection.EXCLUDED_STRUCTURE;
		if(s.doorStructureOnly() && !insideAllowedPiece)
			return Rejection.OUTSIDE_STRUCTURE;
		return null;
	}

	/** Whether a structure passes the allow/deny lists: deny entries win, and an empty allowlist allows everything. */
	public static boolean structureAllowed(boolean denied, boolean allowlistEmpty, boolean allowlisted)
	{
		return !denied && (allowlistEmpty || allowlisted);
	}

	/** The probability that applies to one eligible target of this kind. */
	public static double chance(Settings s, TargetKind kind)
	{
		return switch(kind)
		{
			case CHEST -> s.baseChance();
			case BARREL -> s.barrelChanceOverride() < 0d ? s.baseChance() : s.barrelChanceOverride();
			case DOOR -> s.doorChance();
		};
	}

	/**
	 * Whether a roll passes a chance, with the long-standing semantics of {@code LocksUtil.chance}: exactly 1 always
	 * passes and exactly 0 always fails without consuming a roll, so the shipped default of 1.0 never touches the
	 * random sequence.
	 */
	public static boolean passes(double chance, double roll)
	{
		return chance >= 1d || (chance > 0d && roll <= chance);
	}

	public static boolean consumesRoll(double chance)
	{
		return chance > 0d && chance < 1d;
	}

	/** Lower-half y of a door leaf, given the y of either half. A leaf is one record covering both halves. */
	public static int doorLowerY(boolean upperHalf, int y)
	{
		return upperHalf ? y - 1 : y;
	}

	/**
	 * Whether this half of a chest owns generation for the chest it belongs to. A joined double chest is one target
	 * owned by its left half, so the chunk holding the right half never rolls it again. A Lootr container is a single
	 * independent target whatever its neighbour is.
	 */
	public static boolean ownsChest(boolean single, boolean leftHalf, boolean lootrTarget)
	{
		return single || leftHalf || lootrTarget;
	}

	/**
	 * Canonical-target deduplication for one placement pass: one roll per canonical position, however many hooks or
	 * halves report it.
	 */
	public static final class PassDeduplicator
	{
		private final LongSet seen = new LongOpenHashSet();

		/** True the first time a canonical position is offered in this pass, false for every repeat. */
		public boolean first(int x, int y, int z)
		{
			return this.seen.add(pack(x, y, z));
		}

		private static long pack(int x, int y, int z)
		{
			// Same layout as BlockPos#asLong, duplicated so this class stays free of Minecraft types.
			return ((long) x & 0x3FFFFFFL) << 38 | ((long) y & 0xFFFL) | ((long) z & 0x3FFFFFFL) << 12;
		}
	}
}
