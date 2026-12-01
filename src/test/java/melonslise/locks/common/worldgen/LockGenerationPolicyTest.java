package melonslise.locks.common.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.worldgen.LockGenerationPolicy.Rejection;
import melonslise.locks.common.worldgen.LockGenerationPolicy.Settings;
import melonslise.locks.common.worldgen.LockGenerationPolicy.TargetKind;

/**
 * Who gets an automatically generated lock. The shipped defaults matter as much as the rules: chests keep their
 * pre-1.8 behaviour, loot barrels are on, doors are off. Pure values, no Bootstrap.
 */
public class LockGenerationPolicyTest
{
	private static final Settings D = Settings.DEFAULTS;

	private static Settings with(boolean chests, boolean barrels, boolean doors, double barrelChance, boolean barrelNeedsLoot, boolean structureOnly)
	{
		return new Settings(chests, barrels, doors, 0.5d, barrelChance, barrelNeedsLoot, 0.25d, structureOnly, 0.4d);
	}

	@Test
	void shippedDefaults()
	{
		assertTrue(D.chests(), "existing chest generation stays on");
		assertTrue(D.barrels(), "loot barrels are locked by default");
		assertFalse(D.doors(), "doors are never locked until a server opts in");
		assertEquals(1.0d, D.baseChance());
		assertEquals(-1.0d, D.barrelChanceOverride(), "barrels inherit the base chance");
		assertTrue(D.barrelRequiresLootTable());
		assertEquals(0.10d, D.doorChance());
		assertTrue(D.doorStructureOnly());
		assertEquals(0.4d, D.enchantChance(), "the existing Generation Enchant Chance default is preserved");
		assertEquals(List.of("locks:wood_lock", "locks:copper_lock", "locks:iron_lock"), LockGenerationPolicy.DEFAULT_DOOR_LOCKS);
		assertEquals(List.of(4, 3, 1), LockGenerationPolicy.DEFAULT_DOOR_LOCK_WEIGHTS);
	}

	@Test
	void chestsKeepTheUnresolvedLootTableRule()
	{
		assertNull(LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, false, false, true, false));
		assertEquals(Rejection.NO_LOOT_TABLE, LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, false, false, false, false));
	}

	@Test
	void barrelsFollowTheirOwnLootTableSwitch()
	{
		assertEquals(Rejection.NO_LOOT_TABLE, LockGenerationPolicy.containerEligibility(D, TargetKind.BARREL, false, false, false, false));
		Settings anyBarrel = with(true, true, false, -1d, false, true);
		assertNull(LockGenerationPolicy.containerEligibility(anyBarrel, TargetKind.BARREL, false, false, false, false));
		assertEquals(Rejection.NO_LOOT_TABLE, LockGenerationPolicy.containerEligibility(anyBarrel, TargetKind.CHEST, false, false, false, false),
			"the barrel switch never loosens the chest rule");
	}

	@Test
	void categorySwitchesAreIndependent()
	{
		Settings noChests = with(false, true, false, -1d, true, true);
		assertEquals(Rejection.DISABLED_CATEGORY, LockGenerationPolicy.containerEligibility(noChests, TargetKind.CHEST, false, false, true, false));
		assertNull(LockGenerationPolicy.containerEligibility(noChests, TargetKind.BARREL, false, false, true, false));
	}

	@Test
	void exclusionsWinOverCategories()
	{
		assertEquals(Rejection.EXCLUDED_DIMENSION, LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, true, false, true, false));
		assertEquals(Rejection.BLACKLISTED_BLOCK, LockGenerationPolicy.containerEligibility(D, TargetKind.BARREL, false, true, true, false));
		assertEquals(Rejection.EXCLUDED_TABLE, LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, false, false, true, true));
	}

	@Test
	void barrelChanceInheritsOrOverrides()
	{
		assertEquals(0.5d, LockGenerationPolicy.chance(with(true, true, false, -1d, true, true), TargetKind.BARREL));
		assertEquals(0.2d, LockGenerationPolicy.chance(with(true, true, false, 0.2d, true, true), TargetKind.BARREL));
		assertEquals(0d, LockGenerationPolicy.chance(with(true, true, false, 0d, true, true), TargetKind.BARREL), "0 is an override, not inherit");
		assertEquals(0.5d, LockGenerationPolicy.chance(with(true, true, false, 0.2d, true, true), TargetKind.CHEST));
		assertEquals(0.25d, LockGenerationPolicy.chance(with(true, true, true, -1d, true, true), TargetKind.DOOR));
	}

	@Test
	void chanceSemanticsMatchTheHistoricHelper()
	{
		assertTrue(LockGenerationPolicy.passes(1d, 0.999d));
		assertFalse(LockGenerationPolicy.consumesRoll(1d), "the 1.0 default never touches the random sequence");
		assertFalse(LockGenerationPolicy.passes(0d, 0d));
		assertFalse(LockGenerationPolicy.consumesRoll(0d));
		assertTrue(LockGenerationPolicy.passes(0.1d, 0.1d), "inclusive at the boundary");
		assertFalse(LockGenerationPolicy.passes(0.1d, 0.1000001d));
	}

	@Test
	void doorsStayOffByDefault()
	{
		assertEquals(Rejection.DISABLED_CATEGORY, LockGenerationPolicy.doorEligibility(D, false, false, true, false));
	}

	@Test
	void doorStructureRules()
	{
		Settings structureOnly = with(true, true, true, -1d, true, true);
		Settings anywhere = with(true, true, true, -1d, true, false);
		assertNull(LockGenerationPolicy.doorEligibility(structureOnly, false, false, true, false));
		assertEquals(Rejection.OUTSIDE_STRUCTURE, LockGenerationPolicy.doorEligibility(structureOnly, false, false, false, false));
		assertNull(LockGenerationPolicy.doorEligibility(anywhere, false, false, false, false));
		assertEquals(Rejection.EXCLUDED_STRUCTURE, LockGenerationPolicy.doorEligibility(anywhere, false, false, false, true), "deny wins everywhere");
		assertEquals(Rejection.EXCLUDED_STRUCTURE, LockGenerationPolicy.doorEligibility(structureOnly, false, false, true, true), "deny wins over allow");
		assertEquals(Rejection.EXCLUDED_DIMENSION, LockGenerationPolicy.doorEligibility(structureOnly, true, false, true, false));
	}

	@Test
	void structureAllowAndDenyLists()
	{
		assertTrue(LockGenerationPolicy.structureAllowed(false, true, false), "an empty allowlist allows every structure");
		assertTrue(LockGenerationPolicy.structureAllowed(false, false, true));
		assertFalse(LockGenerationPolicy.structureAllowed(false, false, false));
		assertFalse(LockGenerationPolicy.structureAllowed(true, true, false), "deny entries win");
		assertFalse(LockGenerationPolicy.structureAllowed(true, false, true));
	}

	@Test
	void canonicalHalves()
	{
		assertEquals(64, LockGenerationPolicy.doorLowerY(false, 64));
		assertEquals(64, LockGenerationPolicy.doorLowerY(true, 65), "either half resolves to the lower one");
		assertTrue(LockGenerationPolicy.ownsChest(true, false, false), "single chest");
		assertTrue(LockGenerationPolicy.ownsChest(false, true, false), "left half owns the double chest");
		assertFalse(LockGenerationPolicy.ownsChest(false, false, false), "right half never rolls it again");
		assertTrue(LockGenerationPolicy.ownsChest(false, false, true), "a Lootr container is its own target");
	}

	@Test
	void prefilledTreasureNeedsNoLootTable()
	{
		assertNull(LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, false, false, false, false, true),
			"a trusted prefilled chest is eligible without a loot table");
		assertEquals(Rejection.NO_LOOT_TABLE, LockGenerationPolicy.containerEligibility(D, TargetKind.CHEST, false, false, false, false, false),
			"an empty or untrusted chest without a loot table is not");
		assertNull(LockGenerationPolicy.containerEligibility(D, TargetKind.BARREL, false, false, false, false, true));
		assertEquals(Rejection.DISABLED_CATEGORY, LockGenerationPolicy.containerEligibility(with(false, true, false, -1d, true, true), TargetKind.CHEST, false, false,
			false, false, true), "a category switch still wins");
	}

	@Test
	void lootTableDenyWinsOverAllow()
	{
		assertFalse(LockGenerationPolicy.tableExcluded(false, true, false), "empty allowlist: every table is allowed");
		assertFalse(LockGenerationPolicy.tableExcluded(false, false, true));
		assertTrue(LockGenerationPolicy.tableExcluded(false, false, false), "not on a non-empty allowlist");
		assertTrue(LockGenerationPolicy.tableExcluded(true, false, true), "denied even when allowlisted");
		assertTrue(LockGenerationPolicy.tableExcluded(true, true, false));
	}

	@Test
	void rejectionIdsAreUnique()
	{
		Set<String> ids = new HashSet<>();
		for(Rejection r : Rejection.values())
			assertTrue(ids.add(r.id), "duplicate reason id " + r.id);
	}

	@Test
	void eachCanonicalTargetIsRolledOncePerPass()
	{
		LockGenerationPolicy.PassDeduplicator pass = new LockGenerationPolicy.PassDeduplicator();
		assertTrue(pass.first(10, 64, -3));
		assertFalse(pass.first(10, 64, -3), "a second hook or half reporting the same target is ignored");
		assertTrue(pass.first(10, 65, -3));
		assertTrue(pass.first(-10, 64, 3));
	}
}
