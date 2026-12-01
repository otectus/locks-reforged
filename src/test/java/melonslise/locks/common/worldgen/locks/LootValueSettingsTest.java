package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 'namespace:id=value' override lists: valid entries kept, every rejected entry explained once. */
public class LootValueSettingsTest
{
	@Test
	void validEntriesAreKept()
	{
		List<String> diag = new ArrayList<>();
		Map<String, Double> values = LootValueSettings.parseValues("Loot Entry Type Values",
			List.of("apotheosis:random_gem=6.0", " apotheosis:random_affix_item = 8 ", "diamond=5"), diag);
		assertTrue(diag.isEmpty(), diag.toString());
		assertEquals(Map.of("apotheosis:random_gem", 6d, "apotheosis:random_affix_item", 8d, "minecraft:diamond", 5d), values);
	}

	@Test
	void invalidEntriesAreRejectedWithDiagnostics()
	{
		List<String> diag = new ArrayList<>();
		Map<String, Double> values = LootValueSettings.parseValues("Loot Table Value Overrides",
			List.of("noequals", "=5", "mod:x=", "Bad Id=3", "mod:a=NaN", "mod:b=-1", "mod:c=Infinity", "mod:d=1e9", "mod:e=abc"), diag);
		assertTrue(values.isEmpty());
		assertEquals(9, diag.size(), diag.toString());
		assertTrue(diag.get(0).contains("'Loot Table Value Overrides'"), "each diagnostic names its key");
	}

	@Test
	void aRepeatedIdKeepsTheLaterValue()
	{
		List<String> diag = new ArrayList<>();
		Map<String, Double> values = LootValueSettings.parseValues("Item Value Overrides", List.of("minecraft:emerald=4", "minecraft:emerald=6"), diag);
		assertEquals(Map.of("minecraft:emerald", 6d), values);
		assertEquals(1, diag.size());
	}
}
