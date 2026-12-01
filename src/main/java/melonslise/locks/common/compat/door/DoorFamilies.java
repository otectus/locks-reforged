package melonslise.locks.common.compat.door;

import java.util.List;

import javax.annotation.Nullable;

/**
 * The dispatch table: which door family a block belongs to, decided from its actual class hierarchy, most specific
 * first and plain vanilla-style doors last. Kept as pure name matching so the complete Macaw's Doors registry inventory
 * can be checked against it under the plain test harness, without loading any door mod.
 *
 * <p>Selection never looks at registry names, textures, materials, tags or an {@code open} property: a datapack tag
 * cannot install door behaviour on an unfamiliar block, and generated wood variants inherit their family through
 * their class.
 */
public final class DoorFamilies
{
	private DoorFamilies() {}

	public static final String MCWDOORS_GARAGE = "mcwdoors_garage", MCWDOORS_JAPANESE = "mcwdoors_japanese", MANYIDEAS_BIG = "manyideas_big",
		MANYIDEAS_DOUBLE = "manyideas_double", DRAMATIC_TALL_SLIDING = "dramatic_tall_sliding", DRAMATIC_TALL = "dramatic_tall",
		DRAMATIC_SHORT = "dramatic_short", CREATE_SLIDING = "create_sliding", VANILLA_LEAF = "vanilla_leaf";

	private record Rule(String className, String family) {}

	// Order matters: a subclass rule must come before its superclass rule. Dramatic Doors' NeoForge jar also carries its
	// Fabric classes, which never load under NeoForge; only its neoforge package is matched.
	private static final List<Rule> RULES = List.of(
		new Rule("com.mcwdoors.kikoz.objects.GarageDoor", MCWDOORS_GARAGE),
		new Rule("de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.BigDoor", MANYIDEAS_BIG),
		new Rule("com.fizzware.dramaticdoors.neoforge.blocks.TallCreateSlidingDoorBlock", DRAMATIC_TALL_SLIDING),
		new Rule("com.fizzware.dramaticdoors.neoforge.blocks.TallDoorBlock", DRAMATIC_TALL),
		new Rule("com.fizzware.dramaticdoors.neoforge.blocks.ShortDoorBlock", DRAMATIC_SHORT),
		new Rule("com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock", CREATE_SLIDING),
		new Rule("de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.doors.DoubleDoorBlock", MANYIDEAS_DOUBLE),
		new Rule("com.mcwdoors.kikoz.objects.JapaneseDoors", MCWDOORS_JAPANESE),
		new Rule("net.minecraft.world.level.block.DoorBlock", VANILLA_LEAF));

	/**
	 * The family for a class hierarchy, listed from the block's own class up to {@code Object}, or null when no door
	 * family claims it.
	 */
	@Nullable
	public static String select(List<String> hierarchy)
	{
		for(Rule rule : RULES)
			if(hierarchy.contains(rule.className()))
				return rule.family();
		return null;
	}

	/** The family of a runtime class. */
	@Nullable
	public static String select(Class<?> type)
	{
		java.util.ArrayList<String> names = new java.util.ArrayList<>(8);
		for(Class<?> c = type; c != null; c = c.getSuperclass())
			names.add(c.getName());
		return select(names);
	}
}
