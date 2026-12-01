package melonslise.locks.common.config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.google.common.collect.Lists;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.door.DoorLimits;
import melonslise.locks.common.enchantment.AcquisitionSource;
import melonslise.locks.common.enchantment.EnchantmentPolicy;
import melonslise.locks.common.enchantment.LocksEnchantmentKind;
import melonslise.locks.common.init.LocksBlockTags;
import melonslise.locks.common.steel.SteelMaterialMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.registries.ForgeRegistries;

public class LocksServerConfig
{
	public static final ForgeConfigSpec SPEC;

	public static final ForgeConfigSpec.IntValue MAX_LOCKABLE_VOLUME;
	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> LOCKABLE_BLOCKS;
	public static final ForgeConfigSpec.BooleanValue ALLOW_REMOVING_LOCKS;
	public static final ForgeConfigSpec.BooleanValue PROTECT_LOCKABLES;
	public static final ForgeConfigSpec.BooleanValue EASY_LOCK;

	public static final ForgeConfigSpec.EnumValue<SteelMaterialMode> STEEL_MATERIAL_MODE;

	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> LOCKABLE_TAGS;

	public static final ForgeConfigSpec.BooleanValue HIDE_LOCK_ID;
	public static final ForgeConfigSpec.BooleanValue HIDE_HUD_ENCHANTMENTS;
	public static final ForgeConfigSpec.BooleanValue HIDE_HUD_TOOLTIP;

	public static final ForgeConfigSpec.BooleanValue ENABLE_LOCKS_ENCHANTMENTS;
	public static final ForgeConfigSpec.BooleanValue ENABLE_SHOCKING;
	public static final ForgeConfigSpec.BooleanValue ENABLE_STURDY;
	public static final ForgeConfigSpec.BooleanValue ENABLE_COMPLEXITY;
	public static final ForgeConfigSpec.BooleanValue ENABLE_SILENT;
	public static final ForgeConfigSpec.BooleanValue ENABLE_AUTO_PICK;
	public static final ForgeConfigSpec.BooleanValue ENABLE_REINFORCED;
	public static final ForgeConfigSpec.BooleanValue ENABLE_AWARENESS;

	// Lock pick enchantments
	public static final ForgeConfigSpec.BooleanValue ENABLE_FINESSE;
	public static final ForgeConfigSpec.BooleanValue ENABLE_ATTUNEMENT;
	public static final ForgeConfigSpec.BooleanValue ENABLE_GROUNDED;
	public static final ForgeConfigSpec.BooleanValue ENABLE_QUIET_HAND;
	public static final ForgeConfigSpec.BooleanValue ENABLE_LAST_CATCH;

	// Lock pick enchantment tuning
	public static final ForgeConfigSpec.DoubleValue FINESSE_WEAR_REDUCTION_PER_LEVEL;
	public static final ForgeConfigSpec.DoubleValue ATTUNEMENT_STRENGTH_PER_LEVEL;
	public static final ForgeConfigSpec.DoubleValue GROUNDED_REDUCTION_PER_LEVEL;
	public static final ForgeConfigSpec.DoubleValue LAST_CATCH_SAVE_CHANCE;
	public static final ForgeConfigSpec.DoubleValue QUIET_HAND_VOLUME;
	public static final ForgeConfigSpec.DoubleValue STURDY_WEAR_PER_LEVEL;
	public static final ForgeConfigSpec.DoubleValue NEAR_MISS_WEAR_MULTIPLIER;

	// Shocking enchantment tuning
	public static final ForgeConfigSpec.DoubleValue SHOCKING_DAMAGE_BASE;
	public static final ForgeConfigSpec.DoubleValue SHOCKING_DAMAGE_PER_LEVEL;
	public static final ForgeConfigSpec.DoubleValue SHOCKING_MAX_DAMAGE;
	public static final ForgeConfigSpec.BooleanValue SHOCKING_REQUIRES_ENCHANTMENT;
	public static final ForgeConfigSpec.IntValue SHOCKING_COOLDOWN_TICKS;
	public static final ForgeConfigSpec.BooleanValue SHOCKING_ON_PICK_BREAK;
	public static final ForgeConfigSpec.BooleanValue SHOCKING_ON_WRONG_PIN;
	public static final ForgeConfigSpec.BooleanValue SHOCKING_ON_UNAUTHORIZED_INTERACTION;
	public static final ForgeConfigSpec.BooleanValue SHOCKING_ON_BLOCK_BREAK_ATTEMPT;

	// Enchantment acquisition (frequency, not strength). Indexed by AcquisitionSource / LocksEnchantmentKind ordinal.
	private static final ForgeConfigSpec.BooleanValue[] SOURCE_ENABLED = new ForgeConfigSpec.BooleanValue[AcquisitionSource.values().length];
	private static final ForgeConfigSpec.DoubleValue[] SOURCE_APPEARANCE_MULTIPLIER = new ForgeConfigSpec.DoubleValue[AcquisitionSource.values().length];
	private static final ForgeConfigSpec.DoubleValue[] ACQUISITION_WEIGHT_MULTIPLIER = new ForgeConfigSpec.DoubleValue[LocksEnchantmentKind.values().length];
	public static final ForgeConfigSpec.DoubleValue TRADER_LOCK_ENCHANT_CHANCE;

	// /locks command budgets
	public static final ForgeConfigSpec.IntValue MAX_REGION_VOLUME;
	public static final ForgeConfigSpec.IntValue MAX_REGION_CHUNKS;
	public static final ForgeConfigSpec.IntValue MAX_AFFECTED_RECORDS;
	// Hard ceilings for the budgets above. A config value can never raise a command past these.
	public static final int HARD_MAX_REGION_VOLUME = 16_777_216, HARD_MAX_REGION_CHUNKS = 1024, HARD_MAX_AFFECTED_RECORDS = 16_384;

	public static final ForgeConfigSpec.BooleanValue NETHERITE_PICK_UNBREAKABLE;
	public static final ForgeConfigSpec.BooleanValue ALLOW_ITEMLESS_LOCK_PICKING;

	public static final ForgeConfigSpec.ConfigValue<List<? extends String>> LOOT_TABLE_PATTERNS;

	// Trades
	public static final ForgeConfigSpec.BooleanValue ENABLE_VILLAGER_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_VILLAGER_LOCKPICK_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_VILLAGER_LOCK_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_VILLAGER_MECHANISM_TRADES;
	public static final ForgeConfigSpec.ConfigValue<String> VILLAGER_PROFESSION;
	public static final ForgeConfigSpec.BooleanValue ENABLE_WANDERER_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_WANDERER_LOCKPICK_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_WANDERER_LOCK_TRADES;
	public static final ForgeConfigSpec.BooleanValue ENABLE_WANDERER_MECHANISM_TRADES;

	// Compatibility — Carry On
	public static final ForgeConfigSpec.BooleanValue CARRYON_ENABLE;
	public static final ForgeConfigSpec.BooleanValue CARRYON_ALLOW_LOCKED;
	public static final ForgeConfigSpec.BooleanValue CARRYON_REQUIRE_AUTH;
	public static final ForgeConfigSpec.BooleanValue CARRYON_DENY_PARTIAL_MULTIBLOCK;
	public static final ForgeConfigSpec.BooleanValue CARRYON_LOG_TRANSFERS;

	// Compatibility — doors
	public static final ForgeConfigSpec.BooleanValue DOOR_COMPAT_ENABLE;
	public static final ForgeConfigSpec.BooleanValue DOOR_DISCOVER_MACAW;
	public static final ForgeConfigSpec.BooleanValue DOOR_DISCOVER_DRAMATIC;
	public static final ForgeConfigSpec.BooleanValue DOOR_DISCOVER_MANYIDEAS;
	public static final ForgeConfigSpec.BooleanValue DOOR_DISCOVER_CREATE;
	public static final ForgeConfigSpec.IntValue MAX_DOOR_MEMBERS;
	public static final ForgeConfigSpec.IntValue MAX_DOOR_OPERATION_BLOCKS;
	public static final ForgeConfigSpec.IntValue MAX_DOOR_SPAN;
	public static final ForgeConfigSpec.BooleanValue LOG_DOOR_DIAGNOSTICS;

	// Create item vaults and the mechanical crafter
	public static final ForgeConfigSpec.BooleanValue CREATE_ENABLE_VAULTS;
	public static final ForgeConfigSpec.IntValue CREATE_MAX_VAULT_LOCK_VOLUME;
	public static final ForgeConfigSpec.BooleanValue CREATE_CRAFTER_PAIRING;

	// Rebuilt whole on every server-config load and published through volatile fields, because world generation reads
	// them from worker threads (generated locks must be lockable blocks, see canLock(BlockState)).
	public static volatile Pattern[] lockableBlocks;
	public static volatile List<TagKey<Block>> lockableTags;
	public static String[][] lootTablePatterns;

	static
	{
		ForgeConfigSpec.Builder cfg = new ForgeConfigSpec.Builder();

		MAX_LOCKABLE_VOLUME = cfg
			.comment("Maximum amount of blocks that can be locked at once")
			.defineInRange("Max Lockable Volume", 6, 1, Integer.MAX_VALUE);
		LOCKABLE_BLOCKS = cfg
			.comment("Blocks that can be locked. Each entry is the mod domain followed by the block's registry name. Can include regular expressions")
			.defineList("Lockable Blocks", Lists.newArrayList(".*chest", ".*barrel", ".*hopper", ".*door", ".*trapdoor", ".*fence_gate", ".*shulker_box"), e -> e instanceof String);
		LOCKABLE_TAGS = cfg
			.comment("Block tags whose members can be locked. Each entry is a tag resource location (e.g. 'locks:lockable'). The 'locks:lockable' tag is always included")
			.defineList("Lockable Tags", Lists.newArrayList("locks:lockable"), e -> e instanceof String);
		ALLOW_REMOVING_LOCKS = cfg
			.comment("Open locks can be removed with an empty hand while sneaking. A lock fixed in place by an administrator",
				"('/locks ensure <pos> <lock_item> removable false') is never removable this way, whatever this is set to.")
			.define("Allow Removing Locks", true);
		PROTECT_LOCKABLES = cfg
			.comment("Locked blocks cannot be destroyed in survival mode")
			.define("Protect Lockables", true);
		EASY_LOCK = cfg
			.comment("Lock blocks with just one click! It's magic! (Will probably fail spectacularly with custom doors, custom double chests, etc)")
			.define("Easy Lock", true);

		STEEL_MATERIAL_MODE = cfg
			.comment("Controls whether Locks provides (and generates) its own native steel material.",
				"Locks ships steel_ingot, steel_nugget, steel_ore and deepslate_steel_ore so its steel locks are",
				"always craftable, and merges them into the standard Forge steel tags (forge:ingots/steel,",
				"forge:nuggets/steel, forge:ores/steel). The native blocks/items are ALWAYS registered so old worlds",
				"and existing stacks stay valid — this setting only controls acquisition (recipes, ore generation,",
				"creative-tab presentation).",
				"  AUTO          - default. For each form (ingot/nugget/ore), provide Locks' native version only when",
				"                  no OTHER mod already supplies it via the Forge steel tags (Locks' own entries are",
				"                  ignored when detecting external steel). Native ore only generates when no foreign",
				"                  steel ore exists and the native ingot is active.",
				"  FORCE_NATIVE  - always enable Locks' native steel recipes and ore generation, even alongside an",
				"                  external steel economy.",
				"  EXTERNAL_ONLY - never enable native steel acquisition or generation, even if the steel tags are",
				"                  empty (a warning is logged for any missing form).",
				"Changing this may require a datapack reload (/reload) for recipes and a world reload for ore generation.")
			.defineEnum("Steel Material Mode", SteelMaterialMode.AUTO);

		cfg.push("Display");
		HIDE_LOCK_ID = cfg
			.comment("Hide the lock ID line from tooltips (both inventory and HUD)")
			.define("Hide Lock ID", false);
		HIDE_HUD_ENCHANTMENTS = cfg
			.comment("Hide enchantment lines from the HUD floating tooltip (inventory tooltips are unaffected)")
			.define("Hide HUD Enchantments", false);
		HIDE_HUD_TOOLTIP = cfg
			.comment("Hide the floating HUD tooltip entirely when looking at a lock in the world (hides item name, enchantments, and all other info)")
			.define("Hide HUD Tooltip", false);
		cfg.pop();

		cfg.comment("Enable or disable lock enchantments. An enchantment is effectively enabled only when 'Enable Locks Enchantments'",
				"AND its own 'Enable ...' switch are both true. A disabled enchantment enters no random acquisition pool, has no",
				"effect on existing locks, lock picks or books (including ones created by commands or other mods), and cannot be",
				"newly added or raised at an anvil. Its registry entry and every item's NBT are kept, so re-enabling it restores the",
				"saved enchantment; repairing or renaming an item that carries it still works.",
				"Changes apply when the config reloads; any open lock-picking screen is closed so it cannot run on the old rules.").push("Enchantments");
		ENABLE_LOCKS_ENCHANTMENTS = cfg
			.comment("Master switch for all twelve Locks Reforged enchantments. false disables every one of them as described above.")
			.define("Enable Locks Enchantments", true);
		ENABLE_SHOCKING = cfg
			.comment("Damages the player when a lock pick breaks")
			.define("Enable Shocking", true);
		ENABLE_STURDY = cfg
			.comment("Makes locks harder to pick by wearing lock picks down faster")
			.define("Enable Sturdy", true);
		ENABLE_COMPLEXITY = cfg
			.comment("Restricts which lock picks can open the lock")
			.define("Enable Complexity", true);
		ENABLE_SILENT = cfg
			.comment("Suppresses the rattle sound when accessing a locked block without a key")
			.define("Enable Silent", true);
		ENABLE_AUTO_PICK = cfg
			.comment("Chance to instantly unlock without the lock picking minigame")
			.define("Enable Auto Pick", true);
		ENABLE_REINFORCED = cfg
			.comment("Increases explosion resistance of locked blocks")
			.define("Enable Reinforced", true);
		ENABLE_AWARENESS = cfg
			.comment("Remembers who placed the lock; that player can open it without a key")
			.define("Enable Awareness", true);

		ENABLE_FINESSE = cfg
			.comment("Finesse: reduces the durability a wrong pin costs the lock pick.")
			.define("Enable Finesse", true);
		ENABLE_ATTUNEMENT = cfg
			.comment("Attunement: increases effective lock pick strength against complex locks.")
			.define("Enable Attunement", true);
		ENABLE_GROUNDED = cfg
			.comment("Grounded: reduces damage taken from Shocking locks while holding the pick.")
			.define("Enable Grounded", true);
		ENABLE_QUIET_HAND = cfg
			.comment("Quiet Hand: reduces the sound of failed pin attempts.")
			.define("Enable Quiet Hand", true);
		ENABLE_LAST_CATCH = cfg
			.comment("Last Catch: occasionally spares a lock pick the durability cost of a wrong pin.")
			.define("Enable Last Catch", true);

		cfg.comment("Tuning for the lock picking durability model and the enchantments that bend it.",
				"A wrong pin costs the held pick a fixed amount of durability decided by the LOCK being picked",
				"(its 'Pick Wear' in the common config, or 'pick_wear' in its JSON definition). The pick breaks",
				"only when its own durability pool runs out - there is no random break chance.",
				"Setting an enchantment's Enable toggle above to false disables it entirely regardless of these.").push("Lock Pick");
		FINESSE_WEAR_REDUCTION_PER_LEVEL = cfg
			.comment("Fraction of the durability cost removed per Finesse level. Default 0.15 = -15%/level.",
				"A wrong pin always costs at least 1 durability, so Finesse can never make picking free.")
			.defineInRange("Finesse Wear Reduction Per Level", 0.15d, 0.0d, 1.0d);
		ATTUNEMENT_STRENGTH_PER_LEVEL = cfg
			.comment("Effective pick-strength bonus per Attunement level, applied only when checking whether a pick can open a Complex lock. Default 0.10/level.")
			.defineInRange("Attunement Strength Per Level", 0.10d, 0.0d, 5.0d);
		STURDY_WEAR_PER_LEVEL = cfg
			.comment("Extra durability cost per Sturdy level on the lock being picked. Default 0.5 = +50%/level.")
			.defineInRange("Sturdy Wear Per Level", 0.5d, 0.0d, 10.0d);
		NEAR_MISS_WEAR_MULTIPLIER = cfg
			.comment("Durability cost multiplier when the guessed pin is off by exactly one, never rounding below 1.",
				"Default 0.33 = a near miss costs about a third of a far miss.")
			.defineInRange("Near Miss Wear Multiplier", 0.33d, 0.0d, 1.0d);
		GROUNDED_REDUCTION_PER_LEVEL = cfg
			.comment("Fraction of Shocking damage removed per Grounded level while holding the pick. Default 0.20 = -20%/level (level 3 = -60%).")
			.defineInRange("Grounded Reduction Per Level", 0.20d, 0.0d, 1.0d);
		LAST_CATCH_SAVE_CHANCE = cfg
			.comment("Chance for Last Catch to cancel the durability cost of a wrong pin entirely. Default 0.20 = 20%.")
			.defineInRange("Last Catch Save Chance", 0.20d, 0.0d, 1.0d);
		QUIET_HAND_VOLUME = cfg
			.comment("Volume of the wrong-pin sound while holding a Quiet Hand pick (normal is 1.0). Default 0.25.")
			.defineInRange("Quiet Hand Volume", 0.25d, 0.0d, 1.0d);
		cfg.pop(); // Lock Pick

		cfg.comment("Tuning for the Shocking enchantment and the theft punishments it enables.",
				"By default, Shocking deals 1.5 damage per enchantment level when a lock pick breaks.",
				"Final damage = Damage Base + level * Damage Per Level, clamped to Max Damage.").push("Shocking");
		SHOCKING_DAMAGE_BASE = cfg
			.comment("Flat shock damage dealt regardless of enchantment level (2.0 = 1 heart).")
			.defineInRange("Shocking Damage Base", 0.0d, 0.0d, 1024.0d);
		SHOCKING_DAMAGE_PER_LEVEL = cfg
			.comment("Shock damage added per level of the Shocking enchantment. Default 1.5 reproduces the original behavior (level * 1.5).")
			.defineInRange("Shocking Damage Per Level", 1.5d, 0.0d, 1024.0d);
		SHOCKING_MAX_DAMAGE = cfg
			.comment("Upper clamp on shock damage after Base + level * Per Level. The default is effectively uncapped.")
			.defineInRange("Shocking Max Damage", 1024.0d, 0.0d, 1024.0d);
		SHOCKING_REQUIRES_ENCHANTMENT = cfg
			.comment("If true, only locks that actually carry the Shocking enchantment can shock players.",
				"If false, every lock shocks (treated as level 1 when unenchanted) — useful for punishing all theft attempts.")
			.define("Shocking Requires Enchantment", true);
		SHOCKING_COOLDOWN_TICKS = cfg
			.comment("Minimum ticks between shocks dealt to the same player (20 ticks = 1 second). 0 = no cooldown (original behavior).",
				"Raise this (e.g. to 20) when enabling the interaction or wrong-pin triggers below to avoid shock spam.")
			.defineInRange("Shocking Cooldown Ticks", 0, 0, 72000);
		SHOCKING_ON_PICK_BREAK = cfg
			.comment("Shock the player when their lock pick breaks while picking. This is the original Shocking behavior.",
				"Since 1.7.3 a pick only breaks when its durability runs out, so this fires far less often than it",
				"used to. Enable the wrong-pin trigger below to punish every failed attempt instead.")
			.define("Shocking Triggers On Pick Break", true);
		SHOCKING_ON_WRONG_PIN = cfg
			.comment("Shock the player each time they set a wrong pin while picking, even if the pick does not break.")
			.define("Shocking Triggers On Wrong Pin", false);
		SHOCKING_ON_UNAUTHORIZED_INTERACTION = cfg
			.comment("Shock the player when they interact with a locked block without the correct key, lock pick or key ring (the 'rattle').")
			.define("Shocking Triggers On Unauthorized Interaction", false);
		SHOCKING_ON_BLOCK_BREAK_ATTEMPT = cfg
			.comment("Shock the player when they attempt to break a protected locked block. Requires 'Protect Lockables' to be enabled.")
			.define("Shocking Triggers On Block Break Attempt", false);
		cfg.pop(); // Shocking

		cfg.comment("How OFTEN enabled Locks Reforged enchantments appear through random acquisition. These settings never change",
				"effect strength (that is [Enchantments.Lock Pick] and [Enchantments.Shocking]) and never disable an effect.",
				"  effective weight = source baseline weight x source 'Appearance Multiplier' x the enchantment's entry in",
				"                     [Enchantments.Acquisition.\"Acquisition Weight Multipliers\"]",
				"Multipliers are weights, not percentages: a candidate's chance is its weight divided by the total weight of every",
				"candidate in that pool. With weights 1 and 3 the two are picked about 25% and 75% of the time, and multiplying",
				"every candidate by the same factor changes nothing. 0 excludes the enchantment (or the whole source) from random",
				"acquisition while its effect keeps working on items that already carry it.",
				"Weighted sources (enchanting_table, enchant_with_levels loot, wandering_trader_locks, generated_locks) start from",
				"each enchantment's rarity weight; uniform sources (villager_books, enchant_randomly loot) start from an equal",
				"weight for every candidate. Vanilla and other mods' enchantments keep their odds relative to each other.",
				"At the defaults every source behaves exactly as before. Settings apply to future rolls only: explored loot, placed",
				"locks and saved villager trades are never rerolled. Valid multipliers are finite values from 0.0 to 100.0.").push("Acquisition");
		pushSource(cfg, AcquisitionSource.ENCHANTING_TABLE, "Enchanting table offers for locks, lock picks and books.");
		cfg.pop();
		pushSource(cfg, AcquisitionSource.RANDOM_LOOT, "Loot-table functions enchant_with_levels and enchant_randomly, including random enchanted books",
			"(dungeon books, fishing and similar). A fixed enchant_randomly list in a datapack is reweighted too, and a disabled",
			"enchantment is removed from it; items with set NBT or set_enchantments are administrator-authored and untouched.");
		cfg.pop();
		pushSource(cfg, AcquisitionSource.VILLAGER_BOOKS, "Newly generated librarian enchanted-book offers. Existing offers are never changed. If no candidate",
			"remains the librarian simply offers no book trade in that slot.");
		cfg.pop();
		pushSource(cfg, AcquisitionSource.WANDERING_TRADER_LOCKS, "Enchantments on newly generated wandering-trader lock offers. Whether locks are sold at all is",
			"[Trades.\"Wandering Trader\"] 'Enable Wandering Trader Lock Trades', not this switch.");
		TRADER_LOCK_ENCHANT_CHANCE = cfg
			.comment("Chance that a newly created wandering-trader lock offer tries to enchant its lock. 1.0 keeps the previous",
				"always-enchanted offers. A lock that ends up without enchantments is sold at its plain base price, without",
				"the enchantment surcharge.")
			.defineInRange("Lock Enchant Chance", 1.0d, 0.0d, 1.0d);
		cfg.pop();
		pushSource(cfg, AcquisitionSource.GENERATED_LOCKS, "Enchantments on locks placed by world generation (chests, barrels and doors). How often a",
			"generated lock attempts enchantment at all is 'Generation Enchant Chance' in locks-common.toml.");
		cfg.pop();
		cfg.comment("Per-enchantment acquisition weight inside every eligible random pool. 0 means never randomly acquired;",
			"the effect still works on items that already have it. Disable an enchantment entirely with its 'Enable' switch.").push("Acquisition Weight Multipliers");
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
			ACQUISITION_WEIGHT_MULTIPLIER[kind.ordinal()] = cfg.defineInRange(kind.label, 1.0d, 0.0d, 100.0d);
		cfg.pop(); // Acquisition Weight Multipliers
		cfg.pop(); // Acquisition

		cfg.pop();

		NETHERITE_PICK_UNBREAKABLE = cfg
			.comment("When enabled, netherite lock picks never lose durability or break during lock picking")
			.define("Netherite Lockpick Unbreakable", false);

		ALLOW_ITEMLESS_LOCK_PICKING = cfg
			.comment("Allow players to pick locked blocks with an empty main hand.",
				"Itemless attempts use the normal pin minigame but never consume an item,",
				"bypass lock-pick strength/Complexity requirements, and reset progress on a wrong pin.",
				"This does not remove lock-pick items, recipes, loot, trades, or enchantments.")
			.define("Allow Itemless Lock Picking", false);

		LOOT_TABLE_PATTERNS = cfg
			.comment("Loot tables matching these patterns will receive lock pick / key loot injection.",
				"Each entry is 'namespace:path_prefix' (e.g. 'minecraft:chests/' matches all vanilla chest loot tables).",
				"Add entries for modded namespaces to inject lock picks into modded dungeon chests.")
			.defineList("Loot Table Injection Patterns", Lists.newArrayList("minecraft:chests/"), e -> e instanceof String);

		cfg.comment("Configure which lock-related items villagers and wandering traders sell.",
				"Existing default trades are unchanged. Lock picks can be disabled independently of locks and mechanisms,",
				"so you can remove easy lock picks while still letting players buy locks for early-game chest protection.").push("Trades");
		cfg.push("Villager");
		ENABLE_VILLAGER_TRADES = cfg
			.comment("Master switch for all lock-related trades offered by the lock villager profession.")
			.define("Enable Villager Trades", true);
		ENABLE_VILLAGER_LOCKPICK_TRADES = cfg
			.comment("Allow the lock villager to sell lock picks. Set this to false to remove lock pick sales (they can be considered overpowered) while keeping lock and mechanism sales.")
			.define("Enable Villager Lockpick Trades", true);
		ENABLE_VILLAGER_LOCK_TRADES = cfg
			.comment("Allow the lock villager to sell finished locks (wood/copper/iron at trade levels 1-3).",
				"Disabled by default — enable it to make early-game chest protection purchasable from villagers.")
			.define("Enable Villager Lock Trades", false);
		ENABLE_VILLAGER_MECHANISM_TRADES = cfg
			.comment("Allow the lock villager to sell lock mechanisms (crafting components).")
			.define("Enable Villager Lock Mechanism Trades", true);
		VILLAGER_PROFESSION = cfg
			.comment("Which villager profession offers lock trades. Format 'namespace:profession' (e.g. 'minecraft:toolsmith', 'minecraft:librarian').")
			.define("Villager Profession", "minecraft:toolsmith");
		cfg.pop(); // Villager
		cfg.push("Wandering Trader");
		ENABLE_WANDERER_TRADES = cfg
			.comment("Master switch for all lock-related trades offered by the wandering trader.")
			.define("Enable Wandering Trader Trades", true);
		ENABLE_WANDERER_LOCKPICK_TRADES = cfg
			.comment("Allow the wandering trader to sell lock picks (gold and steel).")
			.define("Enable Wandering Trader Lockpick Trades", true);
		ENABLE_WANDERER_LOCK_TRADES = cfg
			.comment("Allow the wandering trader to sell finished, enchanted locks (steel/diamond/netherite).")
			.define("Enable Wandering Trader Lock Trades", true);
		ENABLE_WANDERER_MECHANISM_TRADES = cfg
			.comment("Allow the wandering trader to sell lock mechanisms (steel).")
			.define("Enable Wandering Trader Lock Mechanism Trades", true);
		cfg.pop(); // Wandering Trader
		cfg.pop(); // Trades

		cfg.comment("Limits for the /locks administrative commands (permission level 2: operators, the console, command blocks",
				"and datapack functions). Commands only act on chunks that are already loaded, and they check every limit and",
				"every chunk before changing anything, so a refused command leaves every lock exactly as it was.").push("Commands");
		MAX_REGION_VOLUME = cfg
			.comment("Largest region, in blocks, that '/locks area ...' may select (endpoints inclusive). Hard maximum " + HARD_MAX_REGION_VOLUME + ".")
			.defineInRange("Max Region Volume", 1_048_576, 1, HARD_MAX_REGION_VOLUME);
		MAX_REGION_CHUNKS = cfg
			.comment("Most chunk columns '/locks area ...' may touch. Hard maximum " + HARD_MAX_REGION_CHUNKS + ".")
			.defineInRange("Max Region Chunks", 64, 1, HARD_MAX_REGION_CHUNKS);
		MAX_AFFECTED_RECORDS = cfg
			.comment("Most lock records one command may change. Hard maximum " + HARD_MAX_AFFECTED_RECORDS + ".")
			.defineInRange("Max Affected Records", 1024, 1, HARD_MAX_AFFECTED_RECORDS);
		cfg.pop(); // Commands

		cfg.comment("Integration with other mods. These sections only take effect when the relevant mod is installed.").push("Compatibility");
		cfg.comment("Carry On lets players pick up and carry blocks (including containers). These options control how locks are moved with a carried block.").push("CarryOn");
		CARRYON_ENABLE = cfg
			.comment("Master switch for Carry On compatibility. When enabled, locks are moved together with the block they protect instead of being left behind.")
			.define("Enable Carry On Compatibility", true);
		CARRYON_ALLOW_LOCKED = cfg
			.comment("Allow locked blocks to be picked up at all. When false, Carry On cannot pick up any locked block (the lock stays put). Unlocked locks are always allowed to move.")
			.define("Allow Carrying Locked Blocks", true);
		CARRYON_REQUIRE_AUTH = cfg
			.comment("Require the player to be authorized to carry a locked block: holding (anywhere in their inventory) a matching key, key ring, or master key, being the Awareness owner, or being in creative.",
				"When false (default), anyone can carry a locked block and the lock simply travels with it.",
				"When true, Carry On cannot be used to bypass lock protection.")
			.define("Require Authorization To Carry Locked Blocks", false);
		CARRYON_DENY_PARTIAL_MULTIBLOCK = cfg
			.comment("Deny picking up a block that is part of a multi-block lock (e.g. one half of a locked double chest) when only a single block is being moved.",
				"This prevents corrupting a lock that spans more blocks than Carry On is moving. Recommended to leave enabled.")
			.define("Deny Partial Multi Block Lock Pickup", true);
		CARRYON_LOG_TRANSFERS = cfg
			.comment("Log every Carry On lock capture/restore to the server log. Useful for debugging.")
			.define("Log Carry On Lock Transfers", false);
		cfg.pop(); // CarryOn
		cfg.comment("Door-aware locking. A lock on a recognised door covers the whole door (both halves, every third, a garage door's",
				"connected panels, a big door's blocks, a paired leaf), survives the door opening and closing, and is checked on every",
				"path that can open it: clicks, redstone, mob AI, scheduled ticks and other mods' double-door features.",
				"Supported: vanilla-style doors and their subclasses; Macaw's Doors 1.1.2 and 1.1.5 (garage doors, portcullises,",
				"Japanese, sliding-glass and stable doors); Dramatic Doors 1.20.1-3.3.x; Quark 4.0 and Double Doors 7.x double-door",
				"opening; ManyIdeas Core 1.4.2 to 1.6.x doors; Create 6.0 stationary sliding doors (a contraption never moves a locked",
				"door). An installed version outside these is reported in the log, and new locks on its doors are refused.",
				"These switches only control NEW door locks. Locks already placed keep being enforced whatever they are set to;",
				"lowering a limit never unlocks or removes an existing lock.").push("Doors");
		DOOR_COMPAT_ENABLE = cfg
			.comment("Master switch for new door-aware locks on modded doors. Vanilla-style doors always lock whole.")
			.define("Enable Door Compatibility", true);
		DOOR_DISCOVER_MACAW = cfg
			.comment("Allow new locks on Macaw's Doors garage doors, portcullises and Japanese/stable doors.")
			.define("Enable Macaw's Doors", true);
		DOOR_DISCOVER_DRAMATIC = cfg
			.comment("Allow new locks on Dramatic Doors tall and short doors.")
			.define("Enable Dramatic Doors", true);
		DOOR_DISCOVER_MANYIDEAS = cfg
			.comment("Allow new locks on ManyIdeas big doors and double doors.")
			.define("Enable ManyIdeas Doors", true);
		DOOR_DISCOVER_CREATE = cfg
			.comment("Allow new locks on Create's stationary sliding and folding doors.")
			.define("Enable Create Doors", true);
		MAX_DOOR_MEMBERS = cfg
			.comment("Most blocks one recognised door may consist of, counting every panel of a closed garage door, not just its top row.",
				"Separate from 'Max Lockable Volume', which still limits manual selections. Hard maximum " + DoorLimits.HARD_MAX_MEMBERS + ".")
			.defineInRange("Max Door Members", DoorLimits.DEFAULTS.maxMembers(), 1, DoorLimits.HARD_MAX_MEMBERS);
		MAX_DOOR_OPERATION_BLOCKS = cfg
			.comment("Most blocks one opening, closing or redstone update of a door may generate, remove or change. A request over this",
				"is refused while a lock is involved. Hard maximum " + DoorLimits.HARD_MAX_OPERATION_BLOCKS + ".")
			.defineInRange("Max Door Operation Blocks", DoorLimits.DEFAULTS.maxOperationBlocks(), 1, DoorLimits.HARD_MAX_OPERATION_BLOCKS);
		MAX_DOOR_SPAN = cfg
			.comment("Largest extent of one door along any axis, in blocks. Also bounds how far a garage panel column may reach down.",
				"Hard maximum " + DoorLimits.HARD_MAX_SPAN + ".")
			.defineInRange("Max Door Span", DoorLimits.DEFAULTS.maxSpan(), 2, DoorLimits.HARD_MAX_SPAN);
		LOG_DOOR_DIAGNOSTICS = cfg
			.comment("Log technical details of refused or adjusted door operations (rate-limited). Players are never spammed either way.")
			.define("Log Door Compatibility Diagnostics", false);
		cfg.pop(); // Doors
		cfg.comment("Create item vaults and mechanical crafters. Supported: Create 0.5.1.x and 6.0.x (verified against 0.5.1.j and 6.0.8);",
				"any other version is reported in the log, new vault locks are refused and crafters do not pair keys.",
				"A lock on any block of an item vault protects the whole vault: automation can neither insert nor extract while it is",
				"locked, and a vault carrying any lock (locked or not) cannot be extended, split with a wrench or moved by a",
				"contraption until the lock is removed. Locks already placed keep being enforced whatever these are set to.").push("Create");
		CREATE_ENABLE_VAULTS = cfg
			.comment("Allow new locks on Create item vaults. Each lock covers one whole, complete vault.")
			.define("Enable Create Vaults", true);
		CREATE_MAX_VAULT_LOCK_VOLUME = cfg
			.comment("Largest vault, in blocks, a new lock may cover. Applies to verified vaults only, instead of 'Max Lockable Volume',",
				"which still limits manual selections. Create's largest vault is 3 x 3 x 9 = 81 blocks.")
			.defineInRange("Max Vault Lock Volume", 81, 1, 81);
		CREATE_CRAFTER_PAIRING = cfg
			.comment("Let mechanical crafters pair keys (a key blank plus a lock or key): the crafter outputs the new key and returns the",
				"source. When false, or on an unsupported Create version, such a craft is ejected and nothing is consumed.",
				"Create's own 'allowRegularCraftingInCrafter' setting and recipe automation exclusions still apply.")
			.define("Enable Mechanical Crafter Key Pairing", true);
		cfg.pop(); // Create
		cfg.pop(); // Compatibility

		SPEC = cfg.build();
	}

	private LocksServerConfig() {}

	public static void init()
	{
		lockableBlocks = LOCKABLE_BLOCKS.get().stream().map(s -> Pattern.compile(s)).toArray(Pattern[]::new);

		List<TagKey<Block>> tags = new ArrayList<>();
		tags.add(LocksBlockTags.LOCKABLE);
		for(String s : LOCKABLE_TAGS.get())
		{
			ResourceLocation loc = ResourceLocation.tryParse(s);
			if(loc == null)
			{
				Locks.LOGGER.warn("Invalid lockable tag entry '{}' — not a valid resource location, skipping", s);
				continue;
			}
			TagKey<Block> tag = TagKey.create(Registries.BLOCK, loc);
			if(!tags.contains(tag))
				tags.add(tag);
		}
		lockableTags = List.copyOf(tags);

		lootTablePatterns = LOOT_TABLE_PATTERNS.get().stream()
			.map(s -> {
				int colon = s.indexOf(':');
				if(colon < 0)
					return new String[] { "", s };
				return new String[] { s.substring(0, colon), s.substring(colon + 1) };
			}).toArray(String[][]::new);
	}

	// The section is left open so a source can define extra keys beside its two shared ones; the caller pops it.
	private static void pushSource(ForgeConfigSpec.Builder cfg, AcquisitionSource source, String... comment)
	{
		cfg.comment(comment).push(source.id);
		SOURCE_ENABLED[source.ordinal()] = cfg
			.comment("false removes every Locks Reforged enchantment from this source's random pool. Effects are unaffected.")
			.define("Enabled", true);
		SOURCE_APPEARANCE_MULTIPLIER[source.ordinal()] = cfg
			.comment("Multiplies the weight of every Locks Reforged enchantment in this source relative to the other candidates.")
			.defineInRange("Appearance Multiplier", 1.0d, 0.0d, 100.0d);
	}

	/** The existing individual 'Enable ...' switch for one enchantment. */
	public static ForgeConfigSpec.BooleanValue enableSwitch(LocksEnchantmentKind kind)
	{
		return switch(kind)
		{
			case SHOCKING -> ENABLE_SHOCKING;
			case STURDY -> ENABLE_STURDY;
			case COMPLEXITY -> ENABLE_COMPLEXITY;
			case SILENT -> ENABLE_SILENT;
			case AUTO_PICK -> ENABLE_AUTO_PICK;
			case REINFORCED -> ENABLE_REINFORCED;
			case AWARENESS -> ENABLE_AWARENESS;
			case FINESSE -> ENABLE_FINESSE;
			case ATTUNEMENT -> ENABLE_ATTUNEMENT;
			case GROUNDED -> ENABLE_GROUNDED;
			case QUIET_HAND -> ENABLE_QUIET_HAND;
			case LAST_CATCH -> ENABLE_LAST_CATCH;
		};
	}

	public static ForgeConfigSpec.DoubleValue acquisitionWeightMultiplier(LocksEnchantmentKind kind)
	{
		return ACQUISITION_WEIGHT_MULTIPLIER[kind.ordinal()];
	}

	public static ForgeConfigSpec.BooleanValue sourceEnabled(AcquisitionSource source)
	{
		return SOURCE_ENABLED[source.ordinal()];
	}

	public static ForgeConfigSpec.DoubleValue sourceAppearanceMultiplier(AcquisitionSource source)
	{
		return SOURCE_APPEARANCE_MULTIPLIER[source.ordinal()];
	}

	/** Effective enablement (master AND individual switch). Kept for callers predating {@link EnchantmentPolicy}. */
	public static boolean isEnchantmentEnabled(Enchantment enchantment)
	{
		return EnchantmentPolicy.isEnabled(enchantment);
	}

	public static boolean matchesLootTablePattern(ResourceLocation name)
	{
		if(lootTablePatterns == null)
			return false;
		for(String[] pattern : lootTablePatterns)
			if(name.getNamespace().equals(pattern[0]) && name.getPath().startsWith(pattern[1]))
				return true;
		return false;
	}

	public static boolean canLock(Level world, BlockPos pos)
	{
		return canLock(world.getBlockState(pos));
	}

	/**
	 * Whether 'Lockable Blocks' or 'Lockable Tags' allow locking this block. Reads only the state, so world generation
	 * can ask without a level. False until the server config has loaded.
	 */
	public static boolean canLock(BlockState state)
	{
		List<TagKey<Block>> tags = lockableTags;
		Pattern[] patterns = lockableBlocks;
		if(tags == null || patterns == null)
			return false;
		for(TagKey<Block> tag : tags)
			if(state.is(tag))
				return true;
		String name = ForgeRegistries.BLOCKS.getKey(state.getBlock()).toString();
		for(Pattern p : patterns)
			if(p.matcher(name).matches())
				return true;
		return false;
	}
}
