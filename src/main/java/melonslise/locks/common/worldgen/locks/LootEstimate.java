package melonslise.locks.common.worldgen.locks;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * The estimated value of one loot table, and how far the estimate can be trusted.
 *
 * @param expectedValue         the expected value of one fill at a reference luck of 0. For {@link Completeness#PARTIAL}
 *                              it covers the understood entries only, so it is a lower bound; for
 *                              {@link Completeness#UNKNOWN} it carries no information
 * @param completeness          how much of the table was understood
 * @param unsupportedEntryTypes entry serializers that could not be priced, e.g. {@code apotheosis:random_gem}
 * @param unknownShare          the expected fraction of draws that land on unpriced entries, from 0 to 1
 * @param basis                 where the number came from
 * @param assumedTypes          conditions, functions and number providers read as neutral (assumed to pass, change
 *                              nothing, or roll once). They never lower the estimate to a false zero
 * @param missingReferences     referenced tables that are not loaded, read as unpriced
 * @param cyclic                a table referenced itself, directly or through others; that branch is read as unpriced
 */
public record LootEstimate(double expectedValue, Completeness completeness, Set<String> unsupportedEntryTypes, double unknownShare,
	Basis basis, Set<String> assumedTypes, Set<String> missingReferences, boolean cyclic)
{
	public enum Basis
	{
		/** Estimated from the table's own JSON. */
		ESTIMATED("estimated"),
		/** An administrator's 'Loot Table Value Overrides' entry. */
		TABLE_OVERRIDE("table_override"),
		/** A container's stored items, valued item by item (no loot table involved). */
		CONTENTS("contents"),
		/** No loot table with this id is loaded on the server; a container using it opens empty. */
		MISSING_TABLE("missing_table"),
		/** The table is loaded, but its JSON could not be read for valuation. */
		INVALID_TABLE("invalid_table");

		public final String id;

		Basis(String id)
		{
			this.id = id;
		}
	}

	public LootEstimate
	{
		expectedValue = Double.isFinite(expectedValue) && expectedValue > 0d ? expectedValue : 0d;
		unknownShare = Double.isFinite(unknownShare) ? Math.max(0d, Math.min(1d, unknownShare)) : 1d;
		// Sorted, so diagnostics list them in a stable order.
		unsupportedEntryTypes = Collections.unmodifiableSet(new TreeSet<>(unsupportedEntryTypes));
		assumedTypes = Collections.unmodifiableSet(new TreeSet<>(assumedTypes));
		missingReferences = Collections.unmodifiableSet(new TreeSet<>(missingReferences));
	}

	public static LootEstimate complete(double value, Basis basis)
	{
		return new LootEstimate(value, Completeness.COMPLETE, Set.of(), 0d, basis, Set.of(), Set.of(), false);
	}

	public static LootEstimate unknown(Basis basis)
	{
		return new LootEstimate(0d, Completeness.UNKNOWN, Set.of(), 1d, basis, Set.of(), Set.of(), false);
	}

	/** A table that is fully understood and worth nothing: no pools, zero rolls, or only empty entries. */
	public boolean isKnownZero()
	{
		return this.completeness == Completeness.COMPLETE && this.expectedValue <= 0d;
	}
}
