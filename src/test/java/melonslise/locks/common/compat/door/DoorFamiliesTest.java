package melonslise.locks.common.compat.door;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Dispatch coverage for the complete Macaw's Doors registry of the two supported releases: every one of the 245
 * registered blocks selects the adapter family its implementation class calls for. This proves dispatch only, not
 * redstone, persistence or multiplayer behaviour, which are runtime checks.
 */
public class DoorFamiliesTest
{
	private record Entry(String id, String implementation, List<String> hierarchy) {}

	private static List<Entry> inventory(String version) throws IOException
	{
		InputStream in = DoorFamiliesTest.class.getResourceAsStream("/fixtures/doors/mcwdoors-" + version + "-registry.txt");
		try(BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)))
		{
			return reader.lines().filter(l -> !l.isBlank() && !l.startsWith("#")).map(l ->
			{
				String[] parts = l.split(" ");
				return new Entry(parts[0], parts[1], Arrays.asList(parts[2].split(",")));
			}).toList();
		}
	}

	@Test
	void everyMacawBlockSelectsItsIntendedFamily() throws IOException
	{
		for(String version : new String[] { "1.1.5", "1.1.2" })
		{
			List<Entry> entries = inventory(version);
			assertEquals(245, entries.size(), version + " registers 245 blocks");
			Map<String, Integer> counts = new TreeMap<>();
			for(Entry entry : entries)
			{
				String expected = switch(entry.implementation())
				{
					case "GarageDoor" -> DoorFamilies.MCWDOORS_GARAGE;
					case "JapaneseDoors", "StableDoor" -> DoorFamilies.MCWDOORS_JAPANESE;
					case "DoorBlock" -> DoorFamilies.VANILLA_LEAF;
					default -> throw new AssertionError("unexpected class " + entry.implementation());
				};
				assertEquals(expected, DoorFamilies.select(entry.hierarchy()), entry.id());
				counts.merge(entry.implementation(), 1, Integer::sum);
			}
			assertEquals(Map.of("DoorBlock", 193, "GarageDoor", 6, "JapaneseDoors", 24, "StableDoor", 22), counts, version);
		}
	}

	@Test
	void bothPortcullisesAndAllFourGarageColoursAreGarages() throws IOException
	{
		for(Entry entry : inventory("1.1.5"))
			if(entry.id().contains("portcullis") || entry.id().contains("garage"))
				assertEquals(DoorFamilies.MCWDOORS_GARAGE, DoorFamilies.select(entry.hierarchy()), entry.id());
	}

	@Test
	void otherDoorModsSelectByClassMostSpecificFirst()
	{
		assertEquals(DoorFamilies.DRAMATIC_TALL_SLIDING, DoorFamilies.select(List.of("com.fizzware.dramaticdoors.neoforge.blocks.TallCreateSlidingDoorBlock",
			"com.fizzware.dramaticdoors.neoforge.blocks.TallDoorBlock", "net.minecraft.world.level.block.Block")));
		assertEquals(DoorFamilies.DRAMATIC_TALL, DoorFamilies.select(List.of("com.fizzware.dramaticdoors.neoforge.blocks.TallStableDoorBlock",
			"com.fizzware.dramaticdoors.neoforge.blocks.TallDoorBlock", "net.minecraft.world.level.block.Block")), "Macaw-derived tall doors are Dramatic Doors blocks");
		assertEquals(DoorFamilies.DRAMATIC_SHORT, DoorFamilies.select(List.of("com.fizzware.dramaticdoors.neoforge.blocks.ShortDoorBlock", "net.minecraft.world.level.block.Block")));
		assertEquals(DoorFamilies.DRAMATIC_TALL_SLIDING, DoorFamilies.select(List.of("com.fizzware.dramaticdoors.neoforge.addons.create.TallNeoForgeCreateSlidingDoorBlock",
			"com.fizzware.dramaticdoors.neoforge.blocks.TallCreateSlidingDoorBlock", "com.fizzware.dramaticdoors.neoforge.blocks.TallDoorBlock",
			"net.minecraft.world.level.block.Block")), "Dramatic's Create-addon tall doors are its sliding family");
		assertEquals(DoorFamilies.CREATE_SLIDING, DoorFamilies.select(List.of("com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock", "net.minecraft.world.level.block.DoorBlock")));
		assertEquals(DoorFamilies.MANYIDEAS_BIG, DoorFamilies.select(List.of("de.geheimagentnr1.manyideas_doors.elements.blocks.doors.big_doors.SomeBigDoor",
			"de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.BigDoor", "de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.multi_block.MultiBlock")));
		assertEquals(DoorFamilies.MANYIDEAS_DOUBLE, DoorFamilies.select(List.of("de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.DoubleDoorBlock",
			"net.minecraft.world.level.block.DoorBlock")));
	}

	@Test
	void dramaticDoorsFabricClassesInTheSameJarAreNotClaimed()
	{
		// The NeoForge jar also carries Dramatic Doors' Fabric classes; they never load under NeoForge, and nothing
		// installs door behaviour on them.
		assertNull(DoorFamilies.select(List.of("com.fizzware.dramaticdoors.fabric.blocks.TallDoorBlock", "net.minecraft.world.level.block.Block")));
		assertNull(DoorFamilies.select(List.of("com.fizzware.dramaticdoors.fabric.blocks.ShortDoorBlock", "net.minecraft.world.level.block.Block")));
	}

	@Test
	void namesAndTagsDoNotMakeADoor()
	{
		assertNull(DoorFamilies.select(List.of("com.example.FancyGarageDoorBlock", "net.minecraft.world.level.block.Block")), "a door-like name is not a door contract");
		assertNull(DoorFamilies.select(List.of("net.minecraft.world.level.block.TrapDoorBlock", "net.minecraft.world.level.block.Block")));
	}
}
