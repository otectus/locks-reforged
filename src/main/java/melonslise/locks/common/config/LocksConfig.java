package melonslise.locks.common.config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.common.collect.Lists;

import melonslise.locks.Locks;
import melonslise.locks.common.init.LockTypeRegistry;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.registries.ForgeRegistries;
import melonslise.locks.common.worldgen.GenerationConfig;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import java.util.ArrayList;
import java.util.function.Function;
import melonslise.locks.common.item.LockItem;
import melonslise.locks.common.worldgen.GeneratedLocks;
import melonslise.locks.common.worldgen.IdMatcher;
import melonslise.locks.common.worldgen.LockPool;
import melonslise.locks.common.worldgen.LootTierTable;
import melonslise.locks.common.worldgen.BlockMatcher;
import melonslise.locks.common.worldgen.locks.ContainerSettings;
import melonslise.locks.common.worldgen.locks.DiagnosticsLevel;
import melonslise.locks.common.worldgen.locks.LootValueSettings;
import melonslise.locks.common.worldgen.locks.UnknownLootPolicy;

public final class LocksConfig
{
	public static final ForgeConfigSpec SPEC;

	public static final ForgeConfigSpec.DoubleValue GENERATION_CHANCE;
	public static final ForgeConfigSpec.DoubleValue GENERATION_ENCHANT_CHANCE;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENERATED_LOCKS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends Integer>> GENERATED_LOCK_WEIGHTS;
	public static final ForgeConfigSpec.BooleanValue RANDOMIZE_LOADED_LOCKS;

	// Lock stat overrides (sentinel -1 = use JSON default)
	public static final ForgeConfigSpec.IntValue WOOD_LOCK_LENGTH, WOOD_LOCK_ENCHANT, WOOD_LOCK_RESISTANCE, WOOD_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue COPPER_LOCK_LENGTH, COPPER_LOCK_ENCHANT, COPPER_LOCK_RESISTANCE, COPPER_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue IRON_LOCK_LENGTH, IRON_LOCK_ENCHANT, IRON_LOCK_RESISTANCE, IRON_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue STEEL_LOCK_LENGTH, STEEL_LOCK_ENCHANT, STEEL_LOCK_RESISTANCE, STEEL_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue GOLD_LOCK_LENGTH, GOLD_LOCK_ENCHANT, GOLD_LOCK_RESISTANCE, GOLD_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue DIAMOND_LOCK_LENGTH, DIAMOND_LOCK_ENCHANT, DIAMOND_LOCK_RESISTANCE, DIAMOND_LOCK_PICK_WEAR;
	public static final ForgeConfigSpec.IntValue NETHERITE_LOCK_LENGTH, NETHERITE_LOCK_ENCHANT, NETHERITE_LOCK_RESISTANCE, NETHERITE_LOCK_PICK_WEAR;

	// Lockpick stat overrides (sentinel -1.0 = use JSON default)
	public static final ForgeConfigSpec.DoubleValue WOOD_PICK_STRENGTH, COPPER_PICK_STRENGTH, IRON_PICK_STRENGTH, STEEL_PICK_STRENGTH;
	public static final ForgeConfigSpec.DoubleValue GOLD_PICK_STRENGTH, DIAMOND_PICK_STRENGTH, NETHERITE_PICK_STRENGTH;

	// Loot-scaled lock generation
	public static final ForgeConfigSpec.BooleanValue LOOT_SCALED_LOCKS;
	public static final ForgeConfigSpec.DoubleValue DEFAULT_ITEM_VALUE;
	public static final ForgeConfigSpec.DoubleValue ENCHANT_VALUE_BONUS;
	public static final ForgeConfigSpec.DoubleValue RARITY_COMMON_MULT;
	public static final ForgeConfigSpec.DoubleValue RARITY_UNCOMMON_MULT;
	public static final ForgeConfigSpec.DoubleValue RARITY_RARE_MULT;
	public static final ForgeConfigSpec.DoubleValue RARITY_EPIC_MULT;
	public static final ForgeConfigSpec.ConfigValue<List<? extends Double>> LOOT_VALUE_TIERS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> ITEM_VALUE_OVERRIDES;

	// Generation targets (automatic generation only)
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENERATION_DIMENSION_DENYLIST;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CONTAINER_LOOT_TABLE_DENYLIST;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CONTAINER_LOOT_TABLE_ALLOWLIST;
	public static final ForgeConfigSpec.BooleanValue GENERATE_CHEST_LOCKS;
	public static final ForgeConfigSpec.BooleanValue GENERATE_TRAPPED_CHEST_LOCKS;
	public static final ForgeConfigSpec.BooleanValue GENERATE_BARREL_LOCKS;
	public static final ForgeConfigSpec.DoubleValue BARREL_GENERATION_CHANCE;
	public static final ForgeConfigSpec.BooleanValue BARREL_REQUIRES_LOOT_TABLE;
	public static final ForgeConfigSpec.BooleanValue GENERATE_DOOR_LOCKS;
	public static final ForgeConfigSpec.DoubleValue DOOR_GENERATION_CHANCE;
	public static final ForgeConfigSpec.BooleanValue DOOR_STRUCTURE_ONLY;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DOOR_GENERATED_LOCKS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends Integer>> DOOR_GENERATED_LOCK_WEIGHTS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DOOR_STRUCTURE_ALLOWLIST;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DOOR_STRUCTURE_DENYLIST;

	// Generated containers: discovery, valuation fallbacks and diagnostics shared by every automatic pass
	public static final ForgeConfigSpec.BooleanValue ENABLE_GENERATED_CONTAINER_LOCKS;
	public static final ForgeConfigSpec.BooleanValue INCLUDE_PREFILLED_CONTAINERS;
	public static final ForgeConfigSpec.BooleanValue ENABLE_MODDED_CONTAINER_ADAPTERS;
	public static final ForgeConfigSpec.BooleanValue INCLUDE_LOOTR_CONTAINERS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENERATED_CONTAINER_BLOCK_ALLOWLIST;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> GENERATED_CONTAINER_BLOCK_DENYLIST;
	public static final ForgeConfigSpec.EnumValue<UnknownLootPolicy> UNKNOWN_LOOT_TABLE_POLICY;
	public static final ForgeConfigSpec.ConfigValue<String> UNKNOWN_LOOT_DEFAULT_TIER;
	public static final ForgeConfigSpec.EnumValue<DiagnosticsLevel> GENERATION_DIAGNOSTICS;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> LOOT_TABLE_VALUE_OVERRIDES;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> LOOT_ENTRY_TYPE_VALUES;

	// The compiled generation policy, rebuilt atomically on every load/reload. Worker threads read only this.
	private static volatile GenerationConfig generation = GenerationConfig.INACTIVE;
	public static Map<ResourceLocation, Double> itemValueOverrides;

	static
	{
		ForgeConfigSpec.Builder cfg = new ForgeConfigSpec.Builder();

		GENERATION_CHANCE = cfg
			.comment("Chance that an eligible generated chest receives a lock. Set to 1.0 for every chest, lower to skip some.",
				"Barrels use this too unless [Generation Targets.Barrels] 'Barrel Generation Chance' overrides it.",
				"Renamed from 'Generation Chance' in 1.5.0 to reset stale configs where the old key was marked as unused.")
			.defineInRange("Lock Generation Chance", LockGenerationPolicy.Settings.DEFAULTS.baseChance(), 0d, 1d);
		GENERATION_ENCHANT_CHANCE = cfg
			.comment("Chance that a newly generated lock (chest, barrel or door) attempts enchantment selection. Set to 0 to disable.",
				"Which enchantments can appear, and how often each does, is set by [Enchantments.Acquisition] in the server config",
				"(source 'generated_locks'); disabled enchantments are never selected.")
			.defineInRange("Generation Enchant Chance", LockGenerationPolicy.Settings.DEFAULTS.enchantChance(), 0d, 1d);
		GENERATED_LOCKS = cfg
			.comment("Items that can be generated as locks (must be instance of LockItem in code!)")
			.defineList("Generated Locks", Lists.newArrayList("locks:wood_lock", "locks:copper_lock", "locks:iron_lock", "locks:steel_lock", "locks:gold_lock", "locks:diamond_lock", "locks:netherite_lock"), e -> e instanceof String);
		GENERATED_LOCK_WEIGHTS= cfg
			.comment("WARNING: THE AMOUNT OF NUMBERS SHOULD BE EQUAL TO THE AMOUNT OF GENERATED LOCK ITEMS!!!", "The relative probability that the corresponding lock item will be generated on a chest. Higher number = higher chance to generate")
			.defineList("Generated Lock Chances", Lists.newArrayList(3, 3, 3, 2, 2, 1, 1), e -> e instanceof Integer);
		RANDOMIZE_LOADED_LOCKS = cfg
			.comment("Randomize lock IDs and combinations when loading them from a structure file. Randomization works just like during world generation")
			.define("Randomize Loaded Locks", false);

		LockGenerationPolicy.Settings defaults = LockGenerationPolicy.Settings.DEFAULTS;
		cfg.comment("Which naturally generated blocks receive locks. These switches control AUTOMATIC generation only: they never",
				"affect manual lock placement, locks that already exist, or the '/locks ensure' command.",
				"Changes apply to chunks generated from now on and to Respawning Structures respawns. Areas that were already",
				"generated are never rescanned or relocked, including when this update is first installed.",
				"Blocks in the block tag 'locks:generation_blacklist' are never locked automatically, whatever their category.",
				"On a server, the server's copy of this file decides world generation.").push("Generation Targets");
		GENERATION_DIMENSION_DENYLIST = cfg
			.comment("Dimensions where no lock is generated automatically. Exact dimension ids, e.g. 'minecraft:the_nether'.")
			.defineList("Generation Dimension Denylist", Lists.newArrayList(), e -> e instanceof String);
		CONTAINER_LOOT_TABLE_DENYLIST = cfg
			.comment("Loot tables whose chests and barrels never receive a generated lock, e.g. starter or reward chests.",
				"Exact ids ('minecraft:chests/spawn_bonus_chest'), or a prefix ending in '*' ('mymod:chests/rewards/*', 'mymod:*').",
				"Manual locks on these containers are unaffected.")
			.defineList("Container Loot Table Denylist", Lists.newArrayList(), e -> e instanceof String);
		CONTAINER_LOOT_TABLE_ALLOWLIST = cfg
			.comment("If not empty, only chests and barrels with these loot tables receive a generated lock. Same formats as the",
				"denylist, which always wins. Empty (the default) allows every loot table. Prefilled containers have no loot table",
				"and are not affected by either list.")
			.defineList("Container Loot Table Allowlist", Lists.newArrayList(), e -> e instanceof String);
		cfg.push("Chests");
		GENERATE_CHEST_LOCKS = cfg
			.comment("Lock eligible naturally generated chests: chests that still have an unresolved loot table, and with",
				"[Generated Containers] 'Include Prefilled Containers' also generated chests that already hold items.")
			.define("Generate Chest Locks", defaults.chests());
		GENERATE_TRAPPED_CHEST_LOCKS = cfg
			.comment("Also lock eligible generated trapped chests (the vanilla trapped chest, TrappedChestBlock subclasses and the",
				"'forge:chests/trapped' block tag). false leaves trapped chests unlocked while ordinary chests are still locked.")
			.define("Generate Trapped Chest Locks", ContainerSettings.DEFAULTS.trappedChests());
		cfg.pop();
		cfg.push("Barrels");
		GENERATE_BARREL_LOCKS = cfg
			.comment("Lock eligible naturally generated barrels. This does not lock every barrel: the chance, the loot table",
				"requirement, loot-value thresholds, exclusions and existing locks all still apply, and barrels players place",
				"are never locked automatically.")
			.define("Generate Barrel Locks", defaults.barrels());
		BARREL_GENERATION_CHANCE = cfg
			.comment("Chance that an eligible barrel receives a lock. -1 uses 'Lock Generation Chance'; otherwise 0.0 to 1.0.")
			.defineInRange("Barrel Generation Chance", defaults.barrelChanceOverride(), -1.0d, 1.0d);
		BARREL_REQUIRES_LOOT_TABLE = cfg
			.comment("Only lock barrels that still have an unresolved loot table, exactly like chests. false also locks other",
				"barrels found during world generation and structure respawns (never player-placed ones); those have no loot",
				"to value, so their tier comes from 'Generated Locks' / 'Generated Lock Chances'.")
			.define("Barrel Requires Loot Table", defaults.barrelRequiresLootTable());
		cfg.pop();
		cfg.comment("Door generation is OFF by default. Turning it on locks doors inside generated structures, which can shut",
				"players without lock picks out of village houses and similar buildings and changes how those structures play.",
				"Each door leaf (both halves) gets at most one lock record, so a pair of doors is two separate locks. A locked",
				"door keeps out villagers, redstone and door-breaking zombies; it stays pickable from both sides.").push("Doors");
		GENERATE_DOOR_LOCKS = cfg
			.comment("Lock doors in naturally generated structures.")
			.define("Generate Door Locks", defaults.doors());
		DOOR_GENERATION_CHANCE = cfg
			.comment("Chance per door leaf, rolled once when the leaf is generated.")
			.defineInRange("Door Generation Chance", defaults.doorChance(), 0.0d, 1.0d);
		DOOR_STRUCTURE_ONLY = cfg
			.comment("Only lock doors inside the pieces of generated structures (villages, igloos, mansions and the like).",
				"false also locks doors placed by other world-generation features.")
			.define("Door Structure Only", defaults.doorStructureOnly());
		DOOR_GENERATED_LOCKS = cfg
			.comment("Lock items used for generated door locks. Doors have no loot to value, so they use this separate pool.")
			.defineList("Door Generated Locks", Lists.newArrayList(LockGenerationPolicy.DEFAULT_DOOR_LOCKS), e -> e instanceof String);
		DOOR_GENERATED_LOCK_WEIGHTS = cfg
			.comment("Relative weights for 'Door Generated Locks', in the same order. 0 removes an entry.")
			.defineList("Door Generated Lock Weights", Lists.newArrayList(LockGenerationPolicy.DEFAULT_DOOR_LOCK_WEIGHTS), e -> e instanceof Integer);
		DOOR_STRUCTURE_ALLOWLIST = cfg
			.comment("Structures whose doors may be locked. Empty allows every structure. Exact ids ('minecraft:village_plains'),",
				"prefixes ending in '*' ('minecraft:village_*') or structure tags ('#minecraft:village').")
			.defineList("Door Structure Allowlist", Lists.newArrayList(), e -> e instanceof String);
		DOOR_STRUCTURE_DENYLIST = cfg
			.comment("Structures whose doors are never locked, in the same formats. Deny entries win over the allowlist.")
			.defineList("Door Structure Denylist", Lists.newArrayList(), e -> e instanceof String);
		cfg.pop(); // Doors
		cfg.pop(); // Generation Targets

		ContainerSettings containers = ContainerSettings.DEFAULTS;
		cfg.comment("How generated chests and barrels are found and valued, by every automatic pass: the world-generation feature,",
				"a one-time check of each newly generated chunk once it is complete (which also catches loot containers that features",
				"in neighbouring chunks place after the feature ran, or whose block-entity data was still pending), Respawning Structures",
				"respawns, and mods that report placed structures through the Locks Reforged generation API.",
				"Category switches, chances and the loot-table lists stay in [Generation Targets].",
				"Only newly generated chunks are affected. Chunks that already existed, including every chunk of a world created with",
				"an earlier version, are never scanned or relocked automatically, so chests players placed or opened there stay as",
				"they are. '/locks generation inspect', 'stats' and 'explain-loot' show what the passes decide and why.").push("Generated Containers");
		ENABLE_GENERATED_CONTAINER_LOCKS = cfg
			.comment("Master switch for automatically generated chest and barrel locks. false turns off every pass above.",
				"Manual locks, existing locks, '/locks ensure' and door generation are unaffected.")
			.define("Enable Generated Container Locks", containers.enabled());
		INCLUDE_PREFILLED_CONTAINERS = cfg
			.comment("Also lock generated containers that hold items but have no loot table, for structures that ship filled chests.",
				"Their tier comes from the value of the items they hold. Only trusted in freshly generated chunks, never in respawns or",
				"other existing chunks. Empty containers without a loot table stay unlocked.")
			.define("Include Prefilled Containers", containers.prefilled());
		ENABLE_MODDED_CONTAINER_ADAPTERS = cfg
			.comment("Let containers from other mods take part: chests that use the vanilla chest properties with a loot-container",
				"block entity, barrels that extend the vanilla barrel or are in #locks:barrel_targets (vanilla blocks listed there are",
				"not affected by this switch), and adapters other mods register. Machines and other inventories are never locked just",
				"because they store items.")
			.define("Enable Modded Container Adapters", containers.moddedAdapters());
		INCLUDE_LOOTR_CONTAINERS = cfg
			.comment("Opt in to locking Lootr containers that generation finds. A lock is shared world state, one lock for every",
				"player, and unlocking never rolls anyone's per-player loot. Lootr converts vanilla loot chests some time after",
				"their chunk loads; a vanilla chest that was locked before it was converted keeps its lock either way, and a locked",
				"double chest gets one lock per chest once Lootr has made its halves independent.")
			.define("Include Lootr Containers", containers.lootr());
		GENERATED_CONTAINER_BLOCK_ALLOWLIST = cfg
			.comment("If not empty, only these container blocks receive generated locks. Exact ids ('minecraft:barrel'), prefixes",
				"ending in '*' ('somemod:*') or block tags ('#forge:chests'). Never affects which blocks players can lock by hand",
				"('Lockable Blocks' and 'Lockable Tags' in the server config), although a generated lock also needs those to allow the block.")
			.defineList("Generated Container Block Allowlist", Lists.newArrayList(), e -> e instanceof String);
		GENERATED_CONTAINER_BLOCK_DENYLIST = cfg
			.comment("Container blocks that never receive generated locks, in the same formats. Wins over the allowlist.")
			.defineList("Generated Container Block Denylist", Lists.newArrayList(), e -> e instanceof String);
		UNKNOWN_LOOT_TABLE_POLICY = cfg
			.comment("What a generated container gets when its loot cannot be fully valued, such as a modded loot table with entry types",
				"Locks Reforged cannot price. Fully understood tables always follow 'Loot Value Tiers', including 'no lock below the",
				"lowest threshold'.",
				"  WEIGHTED_RANDOM_LOCK - default. A lock from 'Generated Locks' / 'Generated Lock Chances'.",
				"  SKIP_UNKNOWN         - no lock.",
				"  USE_CONFIGURED_TIER  - the lock item in 'Unknown Loot Default Tier'.",
				"When only part of a table is unpriced, the lock is never weaker than the tier the priced part already reaches, and",
				"SKIP_UNKNOWN still uses that tier. 'Lock Generation Chance' applies first, as for every container.")
			.defineEnum("Unknown Loot Table Policy", containers.unknownPolicy());
		UNKNOWN_LOOT_DEFAULT_TIER = cfg
			.comment("The lock item USE_CONFIGURED_TIER uses. Must be a registered lock item.")
			.define("Unknown Loot Default Tier", "locks:iron_lock");
		GENERATION_DIAGNOSTICS = cfg
			.comment("How much the generated-container passes write to the log. OFF writes nothing per chunk or container; the counters",
				"behind '/locks generation stats' are kept either way. SUMMARY logs one line per dimension every five minutes while",
				"generation runs, and at shutdown. DEBUG also logs every container decision and its reason; use it briefly.")
			.defineEnum("Generation Diagnostics", containers.diagnostics());
		cfg.pop(); // Generated Containers

		// Lock Stats section
		cfg.comment("Override built-in lock stats without datapacks. Set any value to -1 to use the JSON default.",
				"'Pick Wear' is how much durability this lock takes off a lock pick on every wrong pin. It is the",
				"main difficulty knob alongside 'Length', since a pick breaks only when its durability runs out.").push("Lock Stats");

		cfg.push("Wood Lock");
		WOOD_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 5. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		WOOD_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 15.").defineInRange("Enchantment Value", -1, -1, 50);
		WOOD_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 4.").defineInRange("Resistance", -1, -1, 1000);
		WOOD_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 1.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Copper Lock");
		COPPER_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 6. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		COPPER_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 16.").defineInRange("Enchantment Value", -1, -1, 50);
		COPPER_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 8.").defineInRange("Resistance", -1, -1, 1000);
		COPPER_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 2.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Iron Lock");
		IRON_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 7. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		IRON_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 14.").defineInRange("Enchantment Value", -1, -1, 50);
		IRON_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 12.").defineInRange("Resistance", -1, -1, 1000);
		IRON_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 3.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Steel Lock");
		STEEL_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 9. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		STEEL_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 12.").defineInRange("Enchantment Value", -1, -1, 50);
		STEEL_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 20.").defineInRange("Resistance", -1, -1, 1000);
		STEEL_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 6.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Gold Lock");
		GOLD_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 6. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		GOLD_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 22.").defineInRange("Enchantment Value", -1, -1, 50);
		GOLD_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 6.").defineInRange("Resistance", -1, -1, 1000);
		GOLD_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 2.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Diamond Lock");
		DIAMOND_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 11. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		DIAMOND_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 10.").defineInRange("Enchantment Value", -1, -1, 50);
		DIAMOND_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 100.").defineInRange("Resistance", -1, -1, 1000);
		DIAMOND_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 12.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.push("Netherite Lock");
		NETHERITE_LOCK_LENGTH = cfg.comment("Number of pins (1-20). JSON default: 14. Set to -1 to use default.").defineInRange("Length", -1, -1, 20);
		NETHERITE_LOCK_ENCHANT = cfg.comment("Enchantability (1-50). JSON default: 8.").defineInRange("Enchantment Value", -1, -1, 50);
		NETHERITE_LOCK_RESISTANCE = cfg.comment("Explosion resistance (0-1000). JSON default: 200.").defineInRange("Resistance", -1, -1, 1000);
		NETHERITE_LOCK_PICK_WEAR = cfg.comment("Lock pick durability a wrong pin costs on this lock (1-1000). JSON default: 24.").defineInRange("Pick Wear", -1, -1, 1000);
		cfg.pop();

		cfg.pop(); // Lock Stats

		// Lockpick Stats section
		cfg.comment("Override built-in lockpick stats without datapacks. Set any value to -1.0 to use the JSON default.",
				"Strength decides which locks a pick may attempt at all (the Complexity gate). Since 1.7.3 it no",
				"longer affects how fast a pick wears out - that is the lock's 'Pick Wear' above.",
				"Durability cannot be set here: it is fixed when the item is registered, before this file is read.",
				"Set it in config/locks/lockpick_types/<pick>.json instead.").push("Lockpick Stats");
		WOOD_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.2. Set to -1.0 to use default.").defineInRange("Wood Lockpick Strength", -1.0, -1.0, 10.0);
		COPPER_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.28.").defineInRange("Copper Lockpick Strength", -1.0, -1.0, 10.0);
		IRON_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.35.").defineInRange("Iron Lockpick Strength", -1.0, -1.0, 10.0);
		STEEL_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.7.").defineInRange("Steel Lockpick Strength", -1.0, -1.0, 10.0);
		GOLD_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.25.").defineInRange("Gold Lockpick Strength", -1.0, -1.0, 10.0);
		DIAMOND_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.85.").defineInRange("Diamond Lockpick Strength", -1.0, -1.0, 10.0);
		NETHERITE_PICK_STRENGTH = cfg.comment("Strength (0.01-10.0). JSON default: 0.95.").defineInRange("Netherite Lockpick Strength", -1.0, -1.0, 10.0);
		cfg.pop(); // Lockpick Stats

		// Loot-Scaled Locks section
		cfg.comment("When enabled, lock tier is determined by the value of a chest's loot table contents instead of random weighted selection. Chests below the minimum value threshold get no lock at all.",
				"Values are estimates of one fill at a luck of 0, read from the loot table files; no loot is ever rolled to price a container.",
				"Loot that cannot be fully priced follows [Generated Containers] 'Unknown Loot Table Policy' instead of counting as worthless.").push("Loot-Scaled Locks");
		LOOT_SCALED_LOCKS = cfg
			.comment("Enable loot-value-based lock tier selection. When disabled, the random weighted system (Generation Chance + Generated Lock Chances) is used instead")
			.define("Enable Loot-Scaled Locks", true);
		DEFAULT_ITEM_VALUE = cfg
			.comment("Base value assigned to each item before multipliers")
			.defineInRange("Default Item Value", 1.0d, 0.01d, 1000d);
		ENCHANT_VALUE_BONUS = cfg
			.comment("Value multiplier added per enchantment level on an item (e.g. 0.25 means Sharpness V adds 1.25x)")
			.defineInRange("Enchantment Value Bonus", 0.25d, 0d, 10d);
		RARITY_COMMON_MULT = cfg
			.comment("Value multiplier for COMMON rarity items")
			.defineInRange("Common Rarity Multiplier", 1.0d, 0.01d, 100d);
		RARITY_UNCOMMON_MULT = cfg
			.comment("Value multiplier for UNCOMMON rarity items")
			.defineInRange("Uncommon Rarity Multiplier", 1.5d, 0.01d, 100d);
		RARITY_RARE_MULT = cfg
			.comment("Value multiplier for RARE rarity items")
			.defineInRange("Rare Rarity Multiplier", 2.5d, 0.01d, 100d);
		RARITY_EPIC_MULT = cfg
			.comment("Value multiplier for EPIC rarity items")
			.defineInRange("Epic Rarity Multiplier", 5.0d, 0.01d, 100d);
		LOOT_VALUE_TIERS = cfg
			.comment("Minimum loot value thresholds for each lock in the 'Generated Locks' list (same order).",
				"WARNING: THE AMOUNT OF NUMBERS SHOULD BE EQUAL TO THE AMOUNT OF GENERATED LOCK ITEMS!!!",
				"A chest's total loot value is compared against these thresholds and it receives the highest tier it qualifies for.",
				"If the value is below the lowest threshold, NO lock is generated for that chest.",
				"Defaults: wood=3, copper=6, iron=10, steel=16, gold=24, diamond=40, netherite=60.",
				"Example - make diamond (or better) locks exclusive to high-value chests: raise the diamond/netherite",
				"thresholds (e.g. 80 and 140) so only the richest loot tables reach them, and raise the lowest threshold",
				"to skip locks on poor chests. With [10, 20, 35, 50, 65, 80, 140] a chest worth 90 gets diamond and one",
				"worth 150 gets netherite, while a chest worth 8 gets no lock at all.")
			.defineList("Loot Value Tiers", Lists.newArrayList(3.0, 6.0, 10.0, 16.0, 24.0, 40.0, 60.0), e -> e instanceof Double);
		ITEM_VALUE_OVERRIDES = cfg
			.comment("Override the base value for specific items. Format: 'modid:item_name=value'.",
				"Items not listed here use the Default Item Value.",
				"Useful for materials like diamonds or emeralds that have COMMON rarity but are inherently valuable.")
			.defineList("Item Value Overrides", Lists.newArrayList(
				"minecraft:diamond=5.0",
				"minecraft:emerald=4.0",
				"minecraft:netherite_ingot=10.0",
				"minecraft:netherite_scrap=6.0",
				"minecraft:enchanted_golden_apple=15.0",
				"minecraft:totem_of_undying=12.0",
				"minecraft:elytra=20.0",
				"minecraft:heart_of_the_sea=8.0",
				"minecraft:golden_apple=3.0",
				"minecraft:ender_pearl=2.0",
				"minecraft:experience_bottle=2.0",
				"minecraft:saddle=3.0",
				"minecraft:name_tag=3.0",
				"minecraft:iron_ingot=2.0",
				"minecraft:gold_ingot=3.0"
			), e -> e instanceof String && ((String) e).contains("="));
		LOOT_TABLE_VALUE_OVERRIDES = cfg
			.comment("Set the value of specific loot tables directly, replacing the estimate. Format 'namespace:path=value', exact ids",
				"only, e.g. 'apotheosis:chests/tome_tower=45.0'. A value below the lowest 'Loot Value Tiers' threshold means no lock.",
				"Also applies where another table includes this one through a loot_table entry.")
			.defineList("Loot Table Value Overrides", Lists.newArrayList(), e -> e instanceof String);
		LOOT_ENTRY_TYPE_VALUES = cfg
			.comment("The value of one draw of a loot entry type Locks Reforged cannot price itself. Format 'namespace:type=value',",
				"e.g. 'apotheosis:random_gem=6.0' or 'apotheosis:random_affix_item=8.0'. Priced without a value here: vanilla item,",
				"tag, loot_table, empty, group, sequence and alternatives entries, and Placebo's 'placebo:stack_entry'. Every other",
				"type is unpriced unless listed, and unpriced loot follows 'Unknown Loot Table Policy'. 'Loot Table Value Overrides'",
				"win over this list.")
			.defineList("Loot Entry Type Values", Lists.newArrayList(), e -> e instanceof String);
		cfg.pop(); // Loot-Scaled Locks

		SPEC = cfg.build();
	}

	private LocksConfig() {}

	public static void init()
	{
		GenerationConfig compiled = compileGeneration(generation);
		publishGeneration(compiled);

		// Kept for callers predating LootValueSettings; valuation reads the compiled settings.
		Map<ResourceLocation, Double> overrides = new HashMap<>();
		compiled.lootValues().itemValues().forEach((id, value) -> overrides.put(new ResourceLocation(id), value));
		itemValueOverrides = overrides;
	}

	/** The compiled generation policy currently in force. Safe to read from any thread. */
	public static GenerationConfig generation()
	{
		return generation;
	}

	private static void publishGeneration(GenerationConfig next)
	{
		generation = next;
	}

	/**
	 * Validates the generation lists and builds an immutable policy. Every rejected value is logged once per load,
	 * naming its key. If a pool that is configured with entries comes out completely empty (every entry invalid), the
	 * previous valid pool is kept instead, so a typo in a reload cannot silently switch generation off.
	 */
	static GenerationConfig compileGeneration(GenerationConfig previous)
	{
		List<String> diagnostics = new ArrayList<>();
		LockGenerationPolicy.Settings settings = new LockGenerationPolicy.Settings(
			GENERATE_CHEST_LOCKS.get(), GENERATE_BARREL_LOCKS.get(), GENERATE_DOOR_LOCKS.get(),
			GENERATION_CHANCE.get(), BARREL_GENERATION_CHANCE.get(), BARREL_REQUIRES_LOOT_TABLE.get(),
			DOOR_GENERATION_CHANCE.get(), DOOR_STRUCTURE_ONLY.get(), GENERATION_ENCHANT_CHANCE.get());
		double barrel = settings.barrelChanceOverride();
		if(barrel < 0d && barrel != -1d)
			diagnostics.add("'Barrel Generation Chance' = " + barrel + " is negative but not -1; treating it as -1 (inherit 'Lock Generation Chance')");

		List<? extends String> locks = GENERATED_LOCKS.get();
		LockPool<Item> randomPool = LockPool.parse("Generated Locks", locks, "Generated Lock Chances", GENERATED_LOCK_WEIGHTS.get(),
			lockItemResolver("Generated Locks", diagnostics), diagnostics);
		LootTierTable<Item> tiers = LootTierTable.parse("Generated Locks", locks, "Loot Value Tiers", LOOT_VALUE_TIERS.get(),
			lockItemResolver("Generated Locks", new ArrayList<>()), diagnostics);
		LockPool<Item> doorPool = LockPool.parse("Door Generated Locks", DOOR_GENERATED_LOCKS.get(), "Door Generated Lock Weights", DOOR_GENERATED_LOCK_WEIGHTS.get(),
			lockItemResolver("Door Generated Locks", diagnostics), diagnostics);

		if(randomPool.isEmpty() && hasPositiveWeight(GENERATED_LOCK_WEIGHTS.get()) && !previous.randomPool().isEmpty())
		{
			diagnostics.add("'Generated Locks' produced no valid entry; keeping the previous valid pool");
			randomPool = previous.randomPool();
		}
		if(tiers.isEmpty() && !locks.isEmpty() && !LOOT_VALUE_TIERS.get().isEmpty() && !previous.tiers().isEmpty())
		{
			diagnostics.add("'Loot Value Tiers' produced no valid tier; keeping the previous valid tiers");
			tiers = previous.tiers();
		}
		if(doorPool.isEmpty() && hasPositiveWeight(DOOR_GENERATED_LOCK_WEIGHTS.get()) && !previous.doorPool().isEmpty())
		{
			diagnostics.add("'Door Generated Locks' produced no valid entry; keeping the previous valid pool");
			doorPool = previous.doorPool();
		}

		ContainerSettings containers = new ContainerSettings(ENABLE_GENERATED_CONTAINER_LOCKS.get(), GENERATE_TRAPPED_CHEST_LOCKS.get(),
			INCLUDE_PREFILLED_CONTAINERS.get(), ENABLE_MODDED_CONTAINER_ADAPTERS.get(), INCLUDE_LOOTR_CONTAINERS.get(),
			UNKNOWN_LOOT_TABLE_POLICY.get(), GENERATION_DIAGNOSTICS.get());
		Item unknownTier = lockItemResolver("Unknown Loot Default Tier", containers.unknownPolicy() == UnknownLootPolicy.USE_CONFIGURED_TIER ? diagnostics : new ArrayList<>())
			.apply(UNKNOWN_LOOT_DEFAULT_TIER.get());
		LootValueSettings lootValues = new LootValueSettings(DEFAULT_ITEM_VALUE.get(), ENCHANT_VALUE_BONUS.get(), RARITY_COMMON_MULT.get(),
			RARITY_UNCOMMON_MULT.get(), RARITY_RARE_MULT.get(), RARITY_EPIC_MULT.get(),
			LootValueSettings.parseValues("Item Value Overrides", ITEM_VALUE_OVERRIDES.get(), diagnostics),
			LootValueSettings.parseValues("Loot Table Value Overrides", LOOT_TABLE_VALUE_OVERRIDES.get(), diagnostics),
			LootValueSettings.parseValues("Loot Entry Type Values", LOOT_ENTRY_TYPE_VALUES.get(), diagnostics));

		GenerationConfig compiled = new GenerationConfig(settings, containers, LOOT_SCALED_LOCKS.get(), lootValues, randomPool, tiers, unknownTier, doorPool,
			IdMatcher.parse("Generation Dimension Denylist", GENERATION_DIMENSION_DENYLIST.get(), false, diagnostics),
			IdMatcher.parse("Container Loot Table Denylist", CONTAINER_LOOT_TABLE_DENYLIST.get(), false, diagnostics),
			IdMatcher.parse("Container Loot Table Allowlist", CONTAINER_LOOT_TABLE_ALLOWLIST.get(), false, diagnostics),
			BlockMatcher.of(IdMatcher.parse("Generated Container Block Allowlist", GENERATED_CONTAINER_BLOCK_ALLOWLIST.get(), true, diagnostics)),
			BlockMatcher.of(IdMatcher.parse("Generated Container Block Denylist", GENERATED_CONTAINER_BLOCK_DENYLIST.get(), true, diagnostics)),
			IdMatcher.parse("Door Structure Allowlist", DOOR_STRUCTURE_ALLOWLIST.get(), true, diagnostics),
			IdMatcher.parse("Door Structure Denylist", DOOR_STRUCTURE_DENYLIST.get(), true, diagnostics));
		for(String diagnostic : diagnostics)
			Locks.LOGGER.warn("locks-common.toml: {}", diagnostic);
		return compiled;
	}

	private static boolean hasPositiveWeight(List<? extends Integer> weights)
	{
		for(Integer w : weights)
			if(w != null && w > 0)
				return true;
		return false;
	}

	// Resolves one configured id to a registered LockItem, or explains in the diagnostics why it cannot.
	private static Function<String, Item> lockItemResolver(String key, List<String> diagnostics)
	{
		return id ->
		{
			ResourceLocation location = ResourceLocation.tryParse(id == null ? "" : id);
			if(location == null)
			{
				diagnostics.add("'" + key + "' entry '" + id + "' is not a valid item id; ignored");
				return null;
			}
			if(!ForgeRegistries.ITEMS.containsKey(location))
			{
				diagnostics.add("'" + key + "' entry '" + id + "' is not a registered item; ignored");
				return null;
			}
			Item item = ForgeRegistries.ITEMS.getValue(location);
			if(!(item instanceof LockItem))
			{
				diagnostics.add("'" + key + "' entry '" + id + "' is not a lock item; ignored");
				return null;
			}
			return item;
		};
	}

	/**
	 * A loot-scaled lock for a container whose loot was valued at {@code lootValue}, or {@link ItemStack#EMPTY} if the
	 * value is below every tier (no lock for this container). Enchanted through the shared generation helper.
	 */
	public static ItemStack getLockForLootValue(double lootValue, RandomSource rng)
	{
		Item item = generation.tiers().tierFor(lootValue);
		return item == null ? ItemStack.EMPTY : GeneratedLocks.enchant(new ItemStack(item), rng);
	}

	/** A lock from the weighted 'Generated Locks' pool, or {@link ItemStack#EMPTY} if the pool is empty. */
	public static ItemStack getRandomLock(RandomSource rng)
	{
		return GeneratedLocks.pickAndEnchant(generation.randomPool(), rng);
	}

	public static void applyConfigStatOverrides()
	{
		if (!SPEC.isLoaded())
			return;

		applyLockConfigOverride("wood_lock", WOOD_LOCK_LENGTH, WOOD_LOCK_ENCHANT, WOOD_LOCK_RESISTANCE, WOOD_LOCK_PICK_WEAR);
		applyLockConfigOverride("copper_lock", COPPER_LOCK_LENGTH, COPPER_LOCK_ENCHANT, COPPER_LOCK_RESISTANCE, COPPER_LOCK_PICK_WEAR);
		applyLockConfigOverride("iron_lock", IRON_LOCK_LENGTH, IRON_LOCK_ENCHANT, IRON_LOCK_RESISTANCE, IRON_LOCK_PICK_WEAR);
		applyLockConfigOverride("steel_lock", STEEL_LOCK_LENGTH, STEEL_LOCK_ENCHANT, STEEL_LOCK_RESISTANCE, STEEL_LOCK_PICK_WEAR);
		applyLockConfigOverride("gold_lock", GOLD_LOCK_LENGTH, GOLD_LOCK_ENCHANT, GOLD_LOCK_RESISTANCE, GOLD_LOCK_PICK_WEAR);
		applyLockConfigOverride("diamond_lock", DIAMOND_LOCK_LENGTH, DIAMOND_LOCK_ENCHANT, DIAMOND_LOCK_RESISTANCE, DIAMOND_LOCK_PICK_WEAR);
		applyLockConfigOverride("netherite_lock", NETHERITE_LOCK_LENGTH, NETHERITE_LOCK_ENCHANT, NETHERITE_LOCK_RESISTANCE, NETHERITE_LOCK_PICK_WEAR);

		applyPickConfigOverride("wood_lock_pick", WOOD_PICK_STRENGTH);
		applyPickConfigOverride("copper_lock_pick", COPPER_PICK_STRENGTH);
		applyPickConfigOverride("iron_lock_pick", IRON_PICK_STRENGTH);
		applyPickConfigOverride("steel_lock_pick", STEEL_PICK_STRENGTH);
		applyPickConfigOverride("gold_lock_pick", GOLD_PICK_STRENGTH);
		applyPickConfigOverride("diamond_lock_pick", DIAMOND_PICK_STRENGTH);
		applyPickConfigOverride("netherite_lock_pick", NETHERITE_PICK_STRENGTH);
	}

	private static void applyLockConfigOverride(String name, ForgeConfigSpec.IntValue length, ForgeConfigSpec.IntValue enchant, ForgeConfigSpec.IntValue resistance, ForgeConfigSpec.IntValue pickWear)
	{
		int l = length.get();
		int e = enchant.get();
		int r = resistance.get();
		int w = pickWear.get();
		if (l >= 0 || e >= 0 || r >= 0 || w >= 0)
		{
			ResourceLocation id = new ResourceLocation(Locks.ID, name);
			LockTypeRegistry.applyConfigLockOverride(id, l, e, r, w);
		}
	}

	private static void applyPickConfigOverride(String name, ForgeConfigSpec.DoubleValue strength)
	{
		double s = strength.get();
		if (s >= 0)
		{
			ResourceLocation id = new ResourceLocation(Locks.ID, name);
			LockTypeRegistry.applyConfigPickOverride(id, (float) s);
		}
	}
}
