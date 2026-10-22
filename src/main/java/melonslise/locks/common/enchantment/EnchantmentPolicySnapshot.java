package melonslise.locks.common.enchantment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One immutable, fully validated view of the enchantment settings. Built once per config load and published whole,
 * so a world-generation thread can never observe half of a reload. Pure data: no registry, no config spec.
 *
 * <p>Two independent questions live here and must never be confused:
 * <ul>
 * <li><b>Enablement</b> — master switch AND the enchantment's own switch. A disabled enchantment has no effect
 * anywhere and enters no random pool, but its registry entry and every stack's NBT are untouched, so re-enabling it
 * restores the saved enchantment.</li>
 * <li><b>Acquisition frequency</b> — per-source {@code Enabled}/{@code Appearance Multiplier} and per-enchantment
 * {@code Acquisition Weight Multiplier}. These only reshape random selection. A multiplier of zero excludes an
 * enchantment from random acquisition while its effect keeps working on stacks that already carry it.</li>
 * </ul>
 */
public final class EnchantmentPolicySnapshot
{
	public static final double MIN_MULTIPLIER = 0.0d, MAX_MULTIPLIER = 100.0d;

	private static final LocksEnchantmentKind[] KINDS = LocksEnchantmentKind.values();
	private static final AcquisitionSource[] SOURCES = AcquisitionSource.values();

	public static final EnchantmentPolicySnapshot DEFAULTS = builder().build();

	private final boolean master;
	private final boolean[] individual;
	private final boolean[] sourceEnabled;
	private final double[] sourceMultiplier;
	private final double[] kindMultiplier;
	private final double traderLockEnchantChance;
	private final List<String> diagnostics;

	private EnchantmentPolicySnapshot(Builder b, List<String> diagnostics)
	{
		this.master = b.master;
		this.individual = b.individual.clone();
		this.sourceEnabled = b.sourceEnabled.clone();
		this.sourceMultiplier = b.sourceMultiplier.clone();
		this.kindMultiplier = b.kindMultiplier.clone();
		this.traderLockEnchantChance = b.traderLockEnchantChance;
		this.diagnostics = List.copyOf(diagnostics);
	}

	public boolean isMasterEnabled()
	{
		return this.master;
	}

	/** Effective enablement: the master switch AND the enchantment's own existing switch. */
	public boolean isEnabled(LocksEnchantmentKind kind)
	{
		return this.master && this.individual[kind.ordinal()];
	}

	public boolean isSourceEnabled(AcquisitionSource source)
	{
		return this.sourceEnabled[source.ordinal()];
	}

	public double sourceMultiplier(AcquisitionSource source)
	{
		return this.sourceMultiplier[source.ordinal()];
	}

	public double kindMultiplier(LocksEnchantmentKind kind)
	{
		return this.kindMultiplier[kind.ordinal()];
	}

	public double traderLockEnchantChance()
	{
		return this.traderLockEnchantChance;
	}

	/**
	 * The relative factor applied to one Locks enchantment's baseline weight in one source:
	 * {@code sourceAppearanceMultiplier * enchantmentAcquisitionMultiplier}, or 0 when the enchantment is disabled or
	 * the source is switched off. Multiplying every candidate of a pool by the same factor leaves the odds unchanged,
	 * so this is a weight, not a percentage.
	 */
	public double acquisitionFactor(AcquisitionSource source, LocksEnchantmentKind kind)
	{
		if(!this.isEnabled(kind) || !this.isSourceEnabled(source))
			return 0d;
		return this.sourceMultiplier(source) * this.kindMultiplier(kind);
	}

	/** {@code effectiveWeight = sourceBaselineWeight * sourceAppearanceMultiplier * enchantmentAcquisitionMultiplier}. */
	public double effectiveWeight(AcquisitionSource source, LocksEnchantmentKind kind, double baselineWeight)
	{
		return baselineWeight * this.acquisitionFactor(source, kind);
	}

	/**
	 * Whether this source's Locks candidates are exactly what vanilla would offer. Disabled enchantments do not break
	 * identity: vanilla's discovery, trade and book predicates already exclude them. When true, the selection hooks
	 * leave vanilla's code path, odds and random-number sequence completely untouched.
	 */
	public boolean isIdentity(AcquisitionSource source)
	{
		if(!this.isSourceEnabled(source) || this.sourceMultiplier(source) != 1d)
			return false;
		for(double multiplier : this.kindMultiplier)
			if(multiplier != 1d)
				return false;
		return true;
	}

	/** Whether the two snapshots apply exactly the same enchantment effects (enablement only, not frequency). */
	public boolean sameEffects(EnchantmentPolicySnapshot other)
	{
		if(other == null)
			return false;
		for(LocksEnchantmentKind kind : KINDS)
			if(this.isEnabled(kind) != other.isEnabled(kind))
				return false;
		return true;
	}

	/** Validation messages produced while building, naming the rejected key and value. Empty when all inputs held. */
	public List<String> diagnostics()
	{
		return this.diagnostics;
	}

	@Override
	public String toString()
	{
		List<String> off = new ArrayList<>();
		for(LocksEnchantmentKind kind : KINDS)
			if(!this.isEnabled(kind))
				off.add(kind.id);
		return "EnchantmentPolicy{master=" + this.master + ", disabled=" + off
			+ ", sources=" + Arrays.toString(this.sourceEnabled) + ", sourceMultipliers=" + Arrays.toString(this.sourceMultiplier)
			+ ", weightMultipliers=" + Arrays.toString(this.kindMultiplier) + ", traderLockEnchantChance=" + this.traderLockEnchantChance + "}";
	}

	public static Builder builder()
	{
		return new Builder();
	}

	public static final class Builder
	{
		private boolean master = true;
		private final boolean[] individual = filled(KINDS.length, true);
		private final boolean[] sourceEnabled = filled(SOURCES.length, true);
		private final double[] sourceMultiplier = filled(SOURCES.length, 1d);
		private final double[] kindMultiplier = filled(KINDS.length, 1d);
		private double traderLockEnchantChance = 1d;
		private final List<String> diagnostics = new ArrayList<>();

		private Builder() {}

		public Builder master(boolean enabled)
		{
			this.master = enabled;
			return this;
		}

		public Builder enabled(LocksEnchantmentKind kind, boolean enabled)
		{
			this.individual[kind.ordinal()] = enabled;
			return this;
		}

		public Builder sourceEnabled(AcquisitionSource source, boolean enabled)
		{
			this.sourceEnabled[source.ordinal()] = enabled;
			return this;
		}

		public Builder sourceMultiplier(AcquisitionSource source, double multiplier)
		{
			this.sourceMultiplier[source.ordinal()] = this.validMultiplier("Enchantments.Acquisition." + source.id + ".Appearance Multiplier", multiplier);
			return this;
		}

		public Builder kindMultiplier(LocksEnchantmentKind kind, double multiplier)
		{
			this.kindMultiplier[kind.ordinal()] = this.validMultiplier("Enchantments.Acquisition.Acquisition Weight Multipliers." + kind.label, multiplier);
			return this;
		}

		public Builder traderLockEnchantChance(double chance)
		{
			if(Double.isFinite(chance) && chance >= 0d && chance <= 1d)
				this.traderLockEnchantChance = chance;
			else
				this.diagnostics.add("Enchantments.Acquisition.wandering_trader_locks.Lock Enchant Chance = " + chance + " is not a probability in [0, 1]; using 1.0");
			return this;
		}

		// Out-of-range or non-finite values fall back to the neutral 1.0 rather than being clamped: a clamp would turn
		// a typo like 1e9 into the maximum boost, which is the opposite of what a broken value should do.
		private double validMultiplier(String key, double value)
		{
			if(Double.isFinite(value) && value >= MIN_MULTIPLIER && value <= MAX_MULTIPLIER)
				return value;
			this.diagnostics.add(key + " = " + value + " is not a finite multiplier in [" + MIN_MULTIPLIER + ", " + MAX_MULTIPLIER + "]; using 1.0");
			return 1d;
		}

		public EnchantmentPolicySnapshot build()
		{
			return new EnchantmentPolicySnapshot(this, this.diagnostics);
		}

		private static boolean[] filled(int length, boolean value)
		{
			boolean[] array = new boolean[length];
			Arrays.fill(array, value);
			return array;
		}

		private static double[] filled(int length, double value)
		{
			double[] array = new double[length];
			Arrays.fill(array, value);
			return array;
		}
	}
}
