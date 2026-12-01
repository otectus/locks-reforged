package melonslise.locks.common.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Explicit allow/deny matching: exact ids, trailing-star prefixes and tags — never substrings. No Bootstrap. */
public class IdMatcherTest
{
	@Test
	void exactAndPrefixMatching()
	{
		List<String> diag = new ArrayList<>();
		IdMatcher m = IdMatcher.parse("Container Loot Table Denylist", List.of("minecraft:chests/spawn_bonus_chest", "mymod:chests/rewards/*", "other:*"), false, diag);
		assertTrue(diag.isEmpty());
		assertTrue(m.matchesId("minecraft:chests/spawn_bonus_chest"));
		assertFalse(m.matchesId("minecraft:chests/spawn_bonus_chest_2"), "exact ids do not match by prefix");
		assertTrue(m.matchesId("mymod:chests/rewards/boss"));
		assertFalse(m.matchesId("mymod:chests/reward"));
		assertTrue(m.matchesId("other:anything/at/all"));
		assertFalse(m.matchesId("minecraft:chests/simple_dungeon"), "no substring guessing");
	}

	@Test
	void tagsAreKeptForStructureLists()
	{
		List<String> diag = new ArrayList<>();
		IdMatcher m = IdMatcher.parse("Door Structure Allowlist", List.of("#minecraft:village", "minecraft:igloo"), true, diag);
		assertTrue(diag.isEmpty());
		assertEquals(List.of("minecraft:village"), m.tags());
		assertTrue(m.matchesId("minecraft:igloo"));
		assertFalse(m.matchesId("#minecraft:village"));
	}

	@Test
	void malformedEntriesAreRejectedWithTheirKey()
	{
		List<String> diag = new ArrayList<>();
		IdMatcher m = IdMatcher.parse("Generation Dimension Denylist", List.of("the_nether", "minecraft:*/x", "MineCraft:Nether", "", "#minecraft:x"), false, diag);
		assertTrue(m.isEmpty());
		assertEquals(5, diag.size());
		assertTrue(diag.get(0).contains("Generation Dimension Denylist") && diag.get(0).contains("the_nether"));
	}

	@Test
	void emptyMatcherMatchesNothing()
	{
		assertTrue(IdMatcher.none().isEmpty());
		assertFalse(IdMatcher.none().matchesId("minecraft:overworld"));
	}
}
