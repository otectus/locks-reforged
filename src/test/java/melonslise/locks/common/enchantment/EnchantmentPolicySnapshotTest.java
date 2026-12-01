package melonslise.locks.common.enchantment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Enablement versus acquisition frequency. A master switch that only hid enchantments while their effects kept
 * working, or a weight of zero that silently disabled an effect, would each be a real bug for server owners. Pure
 * data, no registry and no Bootstrap.
 */
public class EnchantmentPolicySnapshotTest
{
	@Test
	void defaultsEnableEverythingAtNeutralWeights()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.DEFAULTS;
		assertTrue(p.isMasterEnabled());
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
			assertTrue(p.isEnabled(kind), kind.id);
		for(AcquisitionSource source : AcquisitionSource.values())
		{
			assertTrue(p.isSourceEnabled(source), source.id);
			assertTrue(p.isIdentity(source), source.id + " must behave exactly like vanilla at defaults");
		}
		assertEquals(1d, p.traderLockEnchantChance());
		assertTrue(p.diagnostics().isEmpty());
	}

	@Test
	void effectiveEnablementIsMasterAndIndividualForAllTwelve()
	{
		assertEquals(12, LocksEnchantmentKind.values().length);
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
		{
			for(boolean master : new boolean[] {true, false})
				for(boolean own : new boolean[] {true, false})
				{
					EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder().master(master).enabled(kind, own).build();
					assertEquals(master && own, p.isEnabled(kind), kind.id + " master=" + master + " own=" + own);
					assertEquals(0d, master && own ? 0d : p.acquisitionFactor(AcquisitionSource.ENCHANTING_TABLE, kind),
						"a disabled enchantment never enters a random pool");
				}
		}
	}

	@Test
	void masterOffDisablesEveryEffect()
	{
		EnchantmentPolicySnapshot off = EnchantmentPolicySnapshot.builder().master(false).build();
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
			assertFalse(off.isEnabled(kind), kind.id);
	}

	@Test
	void zeroWeightExcludesFromAcquisitionButKeepsTheEffect()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder().kindMultiplier(LocksEnchantmentKind.SHOCKING, 0d).build();
		assertTrue(p.isEnabled(LocksEnchantmentKind.SHOCKING), "a frequency setting must never disable the effect");
		for(AcquisitionSource source : AcquisitionSource.values())
			assertEquals(0d, p.acquisitionFactor(source, LocksEnchantmentKind.SHOCKING), source.id);
		assertEquals(1d, p.acquisitionFactor(AcquisitionSource.RANDOM_LOOT, LocksEnchantmentKind.STURDY));
	}

	@Test
	void sourceDisableIsDistinctFromEffectDisable()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder().sourceEnabled(AcquisitionSource.VILLAGER_BOOKS, false).build();
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
		{
			assertTrue(p.isEnabled(kind));
			assertEquals(0d, p.acquisitionFactor(AcquisitionSource.VILLAGER_BOOKS, kind));
			assertEquals(1d, p.acquisitionFactor(AcquisitionSource.ENCHANTING_TABLE, kind), "other sources are untouched");
		}
		assertFalse(p.isIdentity(AcquisitionSource.VILLAGER_BOOKS));
		assertTrue(p.isIdentity(AcquisitionSource.ENCHANTING_TABLE));
	}

	@Test
	void effectiveWeightMultipliesBaselineSourceAndEnchantment()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder()
			.sourceMultiplier(AcquisitionSource.ENCHANTING_TABLE, 2.5d)
			.kindMultiplier(LocksEnchantmentKind.SILENT, 0.5d).build();
		// Silent is UNCOMMON: rarity weight 5.
		assertEquals(5d * 2.5d * 0.5d, p.effectiveWeight(AcquisitionSource.ENCHANTING_TABLE, LocksEnchantmentKind.SILENT, 5d), 1e-12);
		assertFalse(p.isIdentity(AcquisitionSource.ENCHANTING_TABLE));
		assertFalse(p.isIdentity(AcquisitionSource.RANDOM_LOOT), "a per-enchantment multiplier affects every source");
	}

	@Test
	void invalidMultipliersFallBackToNeutralWithADiagnostic()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder()
			.sourceMultiplier(AcquisitionSource.RANDOM_LOOT, Double.NaN)
			.kindMultiplier(LocksEnchantmentKind.FINESSE, 1e9)
			.kindMultiplier(LocksEnchantmentKind.GROUNDED, -1d)
			.traderLockEnchantChance(2d).build();
		assertEquals(1d, p.sourceMultiplier(AcquisitionSource.RANDOM_LOOT));
		assertEquals(1d, p.kindMultiplier(LocksEnchantmentKind.FINESSE), "out of range is not clamped to the maximum boost");
		assertEquals(1d, p.kindMultiplier(LocksEnchantmentKind.GROUNDED));
		assertEquals(1d, p.traderLockEnchantChance());
		assertEquals(4, p.diagnostics().size());
		assertTrue(p.diagnostics().get(1).contains("Finesse"), "the diagnostic names the rejected key");
	}

	@Test
	void boundaryMultipliersAreAccepted()
	{
		EnchantmentPolicySnapshot p = EnchantmentPolicySnapshot.builder()
			.kindMultiplier(LocksEnchantmentKind.AWARENESS, 0d)
			.kindMultiplier(LocksEnchantmentKind.STURDY, 100d).build();
		assertEquals(0d, p.kindMultiplier(LocksEnchantmentKind.AWARENESS));
		assertEquals(100d, p.kindMultiplier(LocksEnchantmentKind.STURDY));
		assertTrue(p.diagnostics().isEmpty());
	}

	@Test
	void onlyEnablementChangesCountAsEffectChanges()
	{
		EnchantmentPolicySnapshot base = EnchantmentPolicySnapshot.DEFAULTS;
		EnchantmentPolicySnapshot reweighted = EnchantmentPolicySnapshot.builder().kindMultiplier(LocksEnchantmentKind.COMPLEXITY, 3d).build();
		EnchantmentPolicySnapshot disabled = EnchantmentPolicySnapshot.builder().enabled(LocksEnchantmentKind.COMPLEXITY, false).build();
		assertTrue(base.sameEffects(reweighted), "reweighting must not end picking sessions");
		assertFalse(base.sameEffects(disabled), "disabling an effect must end picking sessions");
	}
}
