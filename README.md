# Locks Reforged

An unofficial port of the **Locks** mod by [Melonslise](https://github.com/Melonslise) to **Minecraft 1.21.1 on NeoForge**.

> Locks is a small, but unique Minecraft mod that introduces flexible and universal locks which can be dynamically attached to multiple blocks of any kind, including other mods, a fun lock picking mechanic as well as lots of other little, but useful tools and utilities.

## Credits

- **Original Author:** [Melonslise](https://github.com/Melonslise) (MercurialPony)
- **Original Repository:** [github.com/Melonslise/Locks](https://github.com/Melonslise/Locks)
- **CurseForge:** [curseforge.com/projects/locks](https://minecraft.curseforge.com/projects/locks)
- **Textures:** Hoonts, Artsy (ydgy) from the RLCraft community
- **Sounds:** [freesound.org](https://freesound.org)
- **Coding help:** Diesieben07, Choonster, Gigaherz, Tterrag, McJty, and many others from the MMD community (see `META-INF/neoforge.mods.toml` for full credits)

This port preserves the original mod's license: **Attribution-NonCommercial 3.0 Unported (CC BY-NC 3.0)**.

## About This Port

This NeoForge port follows Locks Reforged **1.8.3 for Forge 1.20.1**, including its per-chest locks for converted Lootr chests, Create vault locks, datapack command semantics and key-system fixes, the 1.8.1 door compatibility and the 1.8.0 generated-container work. It preserves the gameplay, content IDs and configuration while adapting storage, networking and enchantments to Minecraft 1.21.1. The loaders and network protocols are not interchangeable.

**Version:** `mod_version` in [`gradle.properties`](gradle.properties) | **Minecraft:** 1.21.1 | **NeoForge:** 21.1.248+ (21.1 series) | **Java:** 21

## Features

### Universal Lock System
Locks can be dynamically attached to **any** block in the game -- not just chests. This includes doors, trapdoors, furnaces, dispensers, hoppers, and blocks from other mods. Locks are spatial, meaning a single lock can cover multiple blocks at once.

### Lock Administration Commands
Operators, the server console, command blocks and datapack functions can manage locks by coordinates with `/locks` (permission level 2): relock a lock with its old combination or a fresh one, unlock it, count or inspect locks at a target or in an area, relock every lock touching an arena box, and make sure a lock of a given type is there with `ensure` (optionally fixed in place, so players cannot take it off). A position selects its whole target: both halves of a double chest, a whole door, a whole Create vault. Commands work on loaded chunks only, check everything before changing anything, and return counts for `execute store result` (a repeated reset returns the same number). A relock also ends any lock-picking attempt on that lock, closes open container screens and stops cached automation handlers. Read-only `/locks generation inspect`, `stats` and `explain-loot` show what automatic lock generation decided and why. See the [command reference](docs/commands.md), the [administration guide](docs/ADMINISTRATION.md) and the runnable [arena reset example datapack](examples/arena_reset_datapack/README.md).

### Data-Driven Locks & Lock Picks
All lock and lock pick types are defined via JSON files, making it easy to add custom items or tweak stats without touching code. The mod ships with seven default tiers of each (Wood through Netherite), but you can add your own through the config folder or override stats via datapacks.

### Items

| Category | Items |
|----------|-------|
| **Locks** | Wood, Copper, Iron, Steel, Gold, Diamond, Netherite (+ custom) |
| **Keys** | Key Blank, Key, Master Key, Key Ring |
| **Lock Picks** | Wood, Bobby Pin (copper), Iron, Steel, Gold, Diamond, Netherite (+ custom) |
| **Components** | Spring, Wood/Copper/Iron/Steel Lock Mechanisms |
| **Materials** | Steel Ingot, Steel Nugget, Steel Ore, Deepslate Steel Ore (native fallback; populate `c:ingots/steel` / `c:nuggets/steel` / `c:ores/steel`) |

> **Steel — native fallback that defers to your modpack.** Locks Reforged ships its own steel material so the steel tier is fully craftable in a locks-only install: blast an iron ingot or smelt steel ore into a Steel Ingot, plus ingot↔nugget conversions. Native Steel Ore generates uncommonly underground in ordinary Overworld biomes.
>
> Because the material lives in the standard **`c:ingots/steel`, `c:nuggets/steel`, `c:ores/steel`** tags, steel from other mods (Create, Immersive Engineering, Mekanism, Thermal, …) works interchangeably in every Locks recipe. When your pack already has a steel economy, Locks **detects it and steps aside** — it stops generating its ore and stops offering redundant steel-production recipes, letting the other mod (or a unification mod) own steel. Detection inspects the *members* of the steel tags and ignores Locks' own entries, so its ingot never masks a real external provider. Each form is handled independently: a mod that adds steel ingots but no nuggets still gets Locks' nugget as a missing-form fallback.
>
> **The native blocks and items stay registered under stable IDs in every mode** — existing worlds and stacks always remain valid; only *acquisition* (ore generation, production recipes, creative-tab presentation) is toggled. Disabled native steel is still obtainable via `/give` for recovery.
>
> **`Steel Material Mode`** (server config) overrides the automatic behavior:
> - `AUTO` *(default)* — provide each native form only when no other mod supplies it; generate native ore only when no foreign steel ore exists.
> - `FORCE_NATIVE` — keep Locks' native steel recipes and ore generation on even alongside an external provider.
> - `EXTERNAL_ONLY` — never enable native acquisition or generation, even if the steel tags are empty (a warning names any missing form).
>
> Changing the mode may need a `/reload` (recipes) and a world reload (ore generation). Locks never hardcodes a specific mod's item — everything keys off the common tags. **Modpack authors:** if your chosen steel mod does *not* register its steel into `c:ingots/steel` / `c:nuggets/steel` / `c:ores/steel`, add a small datapack tag entry so Locks can see it (or set `FORCE_NATIVE` / `EXTERNAL_ONLY` to decide explicitly).

### Keys and Key Pairing

A Key Blank is uncut — it opens nothing until you pair it with a lock. Pairing copies the lock's credential (its ID) onto the key, and it happens **before the lock is placed**:

1. Craft a **Key Blank**.
2. Before placing the lock, put one Key Blank and the lock together in any crafting grid — the 2×2 inventory grid works, and so does a crafting table.
3. The recipe returns the lock and gives you a **Key** carrying the same lock ID.
4. Place the lock. That Key now unlocks and re-locks it.
5. To make a spare, craft the paired Key together with another Key Blank.

The recipe is shapeless, and only one blank is consumed per key, so shift-crafting a stack of blanks gives you one key each. The lock or key you copy from goes back to the grid unchanged, exactly once. A Create mechanical crafter can pair keys too. Locks made from 1.8.2 on carry 128-bit credentials; older locks and keys keep their IDs and keep working. Details: [keys, key rings and credentials](docs/key-system.md).

> **A blank key cannot copy a lock that is already placed.** That is deliberate, not a limitation: if holding a blank against a placed lock cut a matching key, any visitor could manufacture one and the lock would protect nothing. Right-clicking a placed lock with a blank shows a reminder and changes nothing. If you placed a lock without pairing it first, remove it (sneak + empty hand on an unlocked lock), pair it, then place it again.

Beyond a single key:

- A **Key Ring** holds up to nine keys; holding it opens any lock whose key is inside. It accepts only paired keys. With Curios installed it also works from a curio slot when you look straight at the lock, and sneak + right-clicking the air with an empty hand opens the worn ring.
- A **Master Key** opens any lock, regardless of ID.
- One click with a key acts on every lock on the target that the key opens, together: if any of them is locked they all unlock, otherwise they all lock. Locks the key does not open keep the block shut.
- The **Awareness** enchantment binds a lock to whoever placed it. That lock then does not apply to them at all: an ordinary right-click opens the chest or door and leaves the lock untouched, so it stays shut to everyone else and is never left open behind you. Sneak + right-click with an empty hand opens the lock itself; sneak again on the open lock to take it off.

### Lock Picking Minigame
An interactive lock picking mechanic with a pin-matching system. Each lock has a unique combination based on its complexity. Higher-tier lock picks are more effective against tougher locks.

**Lock picks use durability (new in 1.7.3).** Every wrong pin costs the held pick a fixed amount of durability, and the pick breaks only when that durability reaches zero — there is no random break chance any more. How much a mistake costs is decided by the **lock** you are picking (its `pick_wear`), so a wrong pin on a netherite lock chews through a pick far faster than one on a wood lock. A pick's own `durability` decides how many of those mistakes it can absorb. The shipped values give a pick roughly **32 mistakes against a lock of its own tier**; take a wood pick to a netherite lock and a single wrong pin ends it.

| Tier | Pick durability | Lock `pick_wear` | Wrong pins, same tier |
|------|-----------------|------------------|-----------------------|
| Wood | 32 | 1 | 32 |
| Gold | 40 | 2 | 20 |
| Copper | 48 | 2 | 24 |
| Iron | 96 | 3 | 32 |
| Steel | 192 | 6 | 32 |
| Diamond | 384 | 12 | 32 |
| Netherite | 768 | 24 | 32 |

A guess that is off by exactly one pin costs about a third as much (never less than 1). Pristine picks stack to 64. The first durability loss splits off one active pick and returns the pristine remainder to your inventory (or drops it if full). Only that pick wears down or breaks. A worn pick stacks again after repair. Mending and anvil-applied Unbreaking work on every tier; an enchanted book cannot enchant a stack of multiple picks. `strength` no longer affects breakage at all — it decides only which locks a pick may attempt in the first place (the Complexity gate).

**Itemless lock picking** is available as an opt-in server option. With `Allow Itemless Lock Picking = true`, right-clicking a locked block with an empty main hand plays the same pin minigame with no lock pick at all. Itemless attempts never consume or damage an item and are never blocked by Complexity, but a wrong pin drops every solved pin, so the minigame keeps a real failure cost. Physical lock picks are unchanged and always take precedence — as do a matching key, key ring, Curios ring, or Awareness ownership, so an empty hand never forces you into the minigame when you could simply open the lock.

### Enchantments

Locks define resistance; lock picks define technique. **Lock enchantments** go on the lock and make it harder to defeat; **lock pick enchantments** go on the pick and provide counterplay.

**Lock enchantments** (applied to locks):

| Enchantment | Max Level | Effect |
|-------------|-----------|--------|
| **Shocking** | V | Electrocutes players who fail to pick the lock (bypasses armor) |
| **Sturdy** | III | Makes every wrong pin cost the lock pick more durability |
| **Complexity** | III | Makes the lock impossible to pick with lower-tier lock picks |
| **Silent** | I | Suppresses the rattle sound when access is denied. Incompatible with Shocking |
| **Auto-Pick** | III | 10%/20%/30% chance to instantly open the lock, bypassing the minigame. Incompatible with Complexity |
| **Reinforced** | III | Increases explosion resistance by 50%/100%/150%. Protects against TNT and creepers |
| **Awareness** | I | The lock does not apply to whoever placed it — the block opens for them while staying locked to everyone else. Sneak + right-click with an empty hand to unlock it |

**Lock pick enchantments** (applied to lock picks — counterplay to the lock enchantments; new in 1.7.0):

| Enchantment | Max Level | Effect |
|-------------|-----------|--------|
| **Finesse** | III | Reduces the durability a wrong pin costs (counters Sturdy). Never affects Complexity. Incompatible with Last Catch |
| **Attunement** | II | Increases effective pick strength against complex locks (counters Complexity), letting a lower-tier pick cross a threshold |
| **Grounded** | III | Reduces damage taken from Shocking locks while holding the pick, in either hand (counters Shocking) |
| **Quiet Hand** | I | Reduces the sound of failed pin attempts |
| **Last Catch** | I | ~20% chance that a wrong pin costs no durability at all. Incompatible with Finesse |

Lock picks are enchantable at the enchanting table (see the `enchantment_value` field below). Each enchantment can be individually enabled — and its effect tuned — in the server config, and `Enable Locks Enchantments` switches all twelve off at once. A disabled enchantment does nothing anywhere and is never randomly acquired, but stays on existing items and works again once re-enabled. How often each enchantment appears can be tuned per source (enchanting table, random loot, librarian books, wandering-trader locks, generated locks) without changing any effect; see [Enchantment controls](docs/ADMINISTRATION.md#enchantment-controls).

### World Generation
Generated chests can spawn with a lock whose tier is chosen by **loot value** — the richer a chest's loot table, the stronger its lock. Chests whose loot value falls **below the lowest configured threshold receive no lock at all**, while very valuable chests can receive diamond or netherite locks. The estimator weighs item rarity, enchantments, and stack counts (with sub-linear scaling so bulk common items don't inflate value) and supports per-item value overrides for materials like diamonds and netherite that are valuable despite a common rarity. The whole system can be switched to random weighted selection in the common config.

**Modded structures.** Loot tables from other mods are valued too, including Placebo's stack entries used by Apotheosis. Loot the estimator cannot price, such as Apotheosis's random gems and affix items, is never treated as worthless: it follows the `Unknown Loot Table Policy` (by default, a lock from the weighted pool), and a partly priced table never gets a weaker lock than its priced part earns. Override lists can set a value for a loot table or an entry type. Besides the world-generation feature, a one-time pass over every newly generated chunk catches loot containers placed after the feature ran, such as dungeon chests another feature adds to a neighbouring chunk. See [Generated locks](docs/ADMINISTRATION.md#generated-locks-chests-barrels-and-doors).

> **Can I make diamond/netherite locks appear only on high-value chests?** Yes — raise the upper **Loot Value Tiers** so only the richest loot reaches them, and raise the lowest threshold so poor chests get no lock. See [Configuration](#high-value-chest-locks-diamondnetherite) for a worked example.

**Barrels and doors.** Naturally generated loot barrels and trapped chests receive locks by default, valued the same way as chests. Doors inside generated structures can receive locks too, but that is **off by default**, because it can shut players without lock picks out of village houses; when enabled, each door leaf gets at most one lock covering both halves. Generation can be limited by dimension, loot table, container block, structure and the `locks:generation_blacklist` block tag. These settings only affect newly generated chunks: existing worlds are never rescanned. See [Generated locks](docs/ADMINISTRATION.md#generated-locks-chests-barrels-and-doors).

### Villager & Wandering Trader Integration
A configurable villager profession (default toolsmith) sells lock picks and lock mechanisms, and the wandering trader offers lock picks and enchanted locks. Every category — lock picks, locks, and mechanisms — can be toggled independently in the server config, so you can disable easy lock picks while still selling locks. Villager lock sales (early-game wood/copper/iron locks) are available as an opt-in.

### Loot Table Integration
Lock picks and lock mechanisms can be found in dungeon, temple, and other structure chests.

### Door Compatibility
A lock on a door protects the whole door: both halves, all three thirds of a tall door, every panel and column of a garage door or portcullis, every block of a big door, and a validated double-door partner. Clicks on any part, redstone, mob AI, scheduled ticks and other mods' double-door features are all checked before the door moves, and a garage door retracting its panels keeps its lock. Placing or relocking closes the door first and only succeeds once it is verified closed. Supported (their NeoForge 1.21.1 releases): vanilla-style doors, Macaw's Doors 1.1.2 and 1.1.5, Dramatic Doors 1.21.1-3.3.x, Quark 4.1 and Double Doors 7.x double doors, ManyIdeas Doors (Core 3.0.x to 3.1.x) and Create 6.0 stationary doors; contraptions never move a locked door. Other versions are reported in the log and new locks on their doors are refused. See [KNOWN_ISSUES.md](KNOWN_ISSUES.md#door-compatibility-181-parity-with-forge-1201) for the verified scenarios and limits.

### Create Item Vaults
With Create 6.0.x installed (the line released for NeoForge 1.21.1), a lock on any block of an item vault protects the **whole vault** (up to 3×3×9). While it is locked, hoppers, chutes, funnels, arms, packagers and other automation can neither insert nor extract, including any that fetched the vault's inventory earlier; they resume as soon as it is unlocked. A vault carrying a lock cannot be extended, split with a wrench or moved by a contraption until the lock is removed. Mechanical crafters pair keys and return the source lock or key. See [Create compatibility](docs/create-compatibility.md).

### Protection Features
- Locked doors cannot be opened by villagers or other door-opening AI — including on a lock's own owner's door, which stays shut to them
- Locked doors cannot be broken by zombies while `Protect Lockables` is on
- Locked blocks resist redstone activation; unlocking a door lets it react to its redstone normally again
- Locked containers block hopper extraction, and item handlers other mods fetched while a container was unlocked stop working the moment it is locked
- Locking a container closes the screens of anyone who has it open (their cursor item is returned), and stale clicks from those screens are refused
- Lock records spanning several chunks keep their latest state whatever order the chunks load in after a restart
- Locked blocks resist piston movement
- Locked blocks resist explosion damage
- Configurable break protection for locked blocks

## Custom Locks & Lock Picks

Locks Reforged uses a two-tier data-driven system for defining lock and lock pick items.

### Tier 1: Item Definitions (loaded at startup)

JSON files that define new items. These are read during mod initialization, before the game starts.

**Mod defaults** are shipped in the JAR under `data/locks/lock_types/` and `data/locks/lockpick_types/`.

**Custom items** go in the game's config folder:
- `config/locks/lock_types/<name>.json` — registers a new lock item as `locks:<name>`
- `config/locks/lockpick_types/<name>.json` — registers a new lock pick item as `locks:<name>`

On first launch, the mod creates these directories with a `_example.json.disabled` template in each.

**Lock definition schema:**
```json
{
  "length": 7,
  "enchantment_value": 14,
  "resistance": 12,
  "pick_wear": 3,
  "fire_resistant": false
}
```

| Field | Description |
|-------|-------------|
| `length` | Number of pins in the lock picking minigame |
| `enchantment_value` | Enchantability (higher = better enchantments) |
| `resistance` | Damage resistance of the lock |
| `pick_wear` | Lock pick durability a wrong pin costs on this lock, 1–1000 (optional, default 1) |
| `fire_resistant` | Whether the item survives in lava/fire (optional, default false) |

**Lock pick definition schema:**
```json
{
  "strength": 0.35,
  "enchantment_value": 10,
  "durability": 96,
  "fire_resistant": false
}
```

| Field | Description |
|-------|-------------|
| `strength` | Which locks the pick may attempt — the Complexity gate (0.0–10.0, higher = stronger). Does **not** affect how fast it wears out |
| `enchantment_value` | Enchantability at the enchanting table (higher = better enchantments; optional, default 0 = not table-enchantable) |
| `durability` | How many durability points the pick has before it breaks, 0–10000 (optional, default 64). **0 registers an unbreakable pick** that never wears down |
| `fire_resistant` | Whether the item survives in lava/fire (optional, default false) |

**Important:** Custom items added via config also need:
- A model JSON in a resource pack (`assets/locks/models/item/<name>.json`)
- A texture (`assets/locks/textures/item/<name>.png`)
- A GUI texture for the lock picking screen (`assets/locks/textures/gui/<name>.png`) — falls back to the iron lock texture if missing
- A recipe (via datapack)
- Tag entries in `locks:locks` or `locks:lock_picks` (via datapack) for the mod to recognize them

### Tier 2: Stat Overrides (loaded per-world via datapacks)

Datapacks can override the stats of already-registered items without restarting the game. Overrides are applied on world load and on `/reload`.

Place override files at:
- `data/<namespace>/locks/lock_stat_overrides/<name>.json`
- `data/<namespace>/locks/lockpick_stat_overrides/<name>.json`

**Lock stat override schema:**
```json
{
  "item": "locks:iron_lock",
  "length": 3,
  "resistance": 50
}
```

Only fields present in the override are changed; omitted fields keep their default values. The `item` field is required and specifies which registered item to modify.

**Lock pick stat override schema:**
```json
{
  "item": "locks:iron_lock_pick",
  "strength": 0.5
}
```

A lock's `pick_wear` **can** be overridden this way, because it is read fresh on every wrong pin. A lock pick's `durability` **cannot** — it is baked into the item when it is registered at startup, long before any datapack loads, so a `durability` key here is ignored with a warning in the log. Set pick durability in `config/locks/lockpick_types/<name>.json` instead, which is read before registration.

> **Note:** Stat overrides cannot create new items — they can only modify items that were already registered at startup. Existing items in the world that have already had their stats baked into data components (e.g., a lock whose length was written on first placement) will retain their original values.

## Configuration

### Common Config (`locks-common.toml`)
- **Lock Generation Chance** -- Chance (0.0–1.0) that an eligible generated chest (and, unless overridden, barrel) receives a lock. Default 1.0; lower it to skip some
- **Generation Enchant Chance** -- Probability of a generated lock attempting enchantment (default: 40%); which enchantments appear is set in the server config
- **Generation Targets** -- Chest, trapped chest, barrel and door generation switches, barrel chance and loot-table rule, door chance, structure rules and lock pool, plus a dimension denylist and a loot-table denylist and allowlist. Barrels default on, doors off. See [Generated locks](docs/ADMINISTRATION.md#generated-locks-chests-barrels-and-doors)
- **Generated Containers** -- Master switch for generated chest and barrel locks, prefilled structure containers, modded container adapters, Lootr containers (opt-in, off by default), container block allow/deny lists, the `Unknown Loot Table Policy` (default `WEIGHTED_RANDOM_LOCK`) with its `Unknown Loot Default Tier`, and `Generation Diagnostics` logging (default `OFF`)
- **Generated Locks & Generated Lock Chances** -- Which locks generate and their relative weights (used when Loot-Scaled Locks is disabled)
- **Randomize Loaded Locks** -- Whether structure placement also randomizes the lock tier and key credential; each placement always gets an independent combination
- **Loot-Scaled Locks** -- When enabled (default), lock tier is chosen from a chest's loot value instead of random weights. Configurable item value formula with rarity multipliers, enchantment bonuses, per-tier value thresholds (**Loot Value Tiers**), sub-linear stack count scaling, and per-item value overrides, plus **Loot Table Value Overrides** and **Loot Entry Type Values** for modded loot. Chests whose fully understood loot falls below the lowest tier threshold receive **no lock**
- **Lock Stats & Lockpick Stats** -- Override built-in lock and lock pick stats without datapacks (set any value to -1 to keep the JSON default). Includes each lock's **Pick Wear**, the durability a wrong pin costs a lock pick. Pick durability is not here — it is fixed at registration; set it in `config/locks/lockpick_types/`

### Client Config (`locks-client.toml`)
- **Deaf Mode** -- Enables visual feedback for the lock picking mechanic

### Server Config (`locks-server.toml`)
- **Allow Removing Locks** -- Whether players can remove unlocked locks by shift-right-clicking. A lock fixed with `/locks ensure ... removable false` is never removable by hand
- **Protect Lockables** -- Whether locked blocks are protected from being broken
- **Max Lockable Volume / Lockable Blocks / Lockable Tags** -- What can be locked and how large a single lock may be
- **Display** (Hide Lock ID / Hide HUD Enchantments / Hide HUD Tooltip) -- Tooltip and HUD visibility toggles
- **Enchantment Toggles** -- `Enable Locks Enchantments` (master) and each of the 12 enchantments — 7 lock-side (Shocking, Sturdy, Complexity, Silent, Auto-Pick, Reinforced, Awareness) and 5 lock-pick-side (Finesse, Attunement, Grounded, Quiet Hand, Last Catch) — can be enabled or disabled, and the lock-pick enchantments' effects tuned, under the **Enchantments** section
- **Enchantment acquisition** (`[Enchantments.Acquisition]`) -- Per-source `Enabled` and `Appearance Multiplier`, per-enchantment `Acquisition Weight Multipliers`, and the wandering-trader `Lock Enchant Chance`. These change how often enchantments appear, never their effects
- **Commands** (`[Commands]`) -- Budgets for `/locks area`: `Max Region Volume`, `Max Region Chunks`, `Max Affected Records`
- **Doors** (`[Compatibility.Doors]`) -- `Enable Door Compatibility`, per-mod switches for new door locks, and the door limits `Max Door Members` (1024), `Max Door Operation Blocks` (2048) and `Max Door Span` (64). Existing door locks stay enforced whatever these say
- **Create** (`[Compatibility.Create]`) -- `Enable Create Vaults`, `Max Vault Lock Volume` (81) and `Enable Mechanical Crafter Key Pairing`. Existing vault locks stay enforced whatever these say
- **Shocking** subsection -- Tune Shocking damage and theft punishments (see below)
- **Netherite Lockpick Unbreakable** -- When enabled, netherite lock picks never break during lock picking (default: false)
- **Allow Itemless Lock Picking** -- When enabled, an empty main hand can play the lock picking minigame without a lock pick (default: false). Itemless attempts consume nothing, ignore Complexity, and reset progress on a wrong pin. Lock pick items, recipes, loot, trades and enchantments are untouched either way
- **Loot Table Injection Patterns** -- Which loot tables receive lock pick / key injection (default: `minecraft:chests/`)
- **Trades** subsection -- Configure villager and wandering trader sales (see below)

#### Shocking & Theft Punishment (`[Enchantments.Shocking]`)

The Shocking enchantment punishes thieves. **By default, Shocking deals 1.5 damage per enchantment level when a lock pick breaks** — exactly as in previous versions. The formula and what triggers it are now configurable:

| Option | Default | Description |
|--------|---------|-------------|
| `Shocking Damage Base` | 0.0 | Flat damage regardless of level (2.0 = 1 heart) |
| `Shocking Damage Per Level` | 1.5 | Damage per enchantment level. Final damage = Base + level × Per Level, clamped to Max |
| `Shocking Max Damage` | 1024.0 | Upper clamp (effectively uncapped) |
| `Shocking Requires Enchantment` | true | If false, *every* lock shocks (as level 1 when unenchanted) |
| `Shocking Cooldown Ticks` | 0 | Min ticks between shocks to the same player (0 = none). Raise to ~20 when enabling the triggers below |
| `Shocking Triggers On Pick Break` | true | The original behavior: shock when a lock pick breaks. Since 1.7.3 a pick breaks only when its durability runs out, so this fires far less often |
| `Shocking Triggers On Wrong Pin` | false | Shock on each wrong pin during picking |
| `Shocking Triggers On Unauthorized Interaction` | false | Shock when interacting with a locked block without a key |
| `Shocking Triggers On Block Break Attempt` | false | Shock when trying to break a protected locked block |

Creative players are exempt. To make locks aggressively punish theft, enable the extra triggers (and optionally set `Shocking Requires Enchantment = false` so even plain locks bite). To make Shocking hurt more, raise `Shocking Damage Per Level` or `Shocking Damage Base`.

#### Trades (`[Trades]`)

| Option | Default | Description |
|--------|---------|-------------|
| `Villager.Enable Villager Trades` | true | Master switch for villager lock trades |
| `Villager.Enable Villager Lockpick Trades` | true | Sell lock picks (set false to remove the powerful early lock picks) |
| `Villager.Enable Villager Lock Trades` | false | **Opt-in:** sell wood/copper/iron locks at levels 1–3 |
| `Villager.Enable Villager Lock Mechanism Trades` | true | Sell lock mechanisms |
| `Villager.Villager Profession` | `minecraft:toolsmith` | Which profession offers lock trades |
| `Wandering Trader.Enable Wandering Trader Trades` | true | Master switch for wanderer lock trades |
| `Wandering Trader.Enable Wandering Trader Lockpick Trades` | true | Sell lock picks |
| `Wandering Trader.Enable Wandering Trader Lock Trades` | true | Sell steel/diamond/netherite locks (enchanted per `Lock Enchant Chance` under `[Enchantments.Acquisition.wandering_trader_locks]`) |
| `Wandering Trader.Enable Wandering Trader Lock Mechanism Trades` | true | Sell lock mechanisms |

**To disable lock pick sales while keeping locks purchasable** (lock picks are powerful; locks help early-game chest protection): set `Enable Villager Lockpick Trades = false` and `Enable Villager Lock Trades = true` (and similarly `Enable Wandering Trader Lockpick Trades = false` while keeping `Enable Wandering Trader Lock Trades = true`). All default trades are unchanged when the config is left at defaults.

#### High-Value Chest Locks (diamond/netherite)

Loot-scaled lock generation reserves the best locks for the best chests. The **Loot Value Tiers** list (in `locks-common.toml`) holds one minimum value per entry in **Generated Locks** (same order). A chest receives the highest tier whose threshold its loot value meets; below the lowest threshold it gets no lock.

To make **diamond or better appear only on high-value chests**, raise the upper thresholds and the floor. With the default seven locks (`wood, copper, iron, steel, gold, diamond, netherite`):

```toml
[Loot-Scaled Locks]
    Enable Loot-Scaled Locks = true
    #                   wood  copper iron  steel gold  diamond netherite
    Loot Value Tiers = [10.0, 20.0,  35.0, 50.0, 65.0, 90.0,   150.0]
```

Now a chest worth ~95 gets a **diamond** lock, one worth ~160 gets **netherite**, ordinary chests get wood→gold, and chests worth under 10 get **no lock**. Tune `Default Item Value`, the rarity multipliers, and `Item Value Overrides` to change how loot value is scored.

## Building from Source

**Requirements:** JDK 21

```bash
# Clone the repository
git clone <repo-url>
cd "Locks Reforged"

# Run the regression suite and build the mod JAR
JAVA_HOME="/path/to/jdk-21" ./gradlew clean test build

# Output: build/libs/locks_reforged-neoforge-1.21.1-<mod_version>.jar (mod_version is set in gradle.properties)

# Run the development client
JAVA_HOME="/path/to/jdk-21" ./gradlew runClient
```

For a release including Carry On support, place exactly one `carryon-neoforge-1.21.1-*.jar` in `libs/` and build with `-PrequireCarryOn=true`. Without the jar, development builds omit the optional adapter. Use `./gradlew runData` to check data-generation bootstrap and `./gradlew runServer` for a dedicated-server smoke test.

## Installation

1. Install [NeoForge for Minecraft 1.21.1](https://neoforged.net/) (21.1.248 or later in the 21.1 series)
2. Download the `locks_reforged-neoforge-1.21.1-<version>.jar` for your version from the releases
3. Place the JAR in your `.minecraft/mods/` folder
4. Launch Minecraft with the NeoForge 1.21.1 profile

## Technical Details

- Java 21 and ModDevGradle build the NeoForge artifact.
- Item data uses typed data components; chunk lock data uses attachments; the loaded index remains a per-level service with SavedData for the ID counter and combination migration salt.
- Eight directional payloads synchronize public state. NeoForge protocol **5** added menu identity, sequence numbers and authoritative picking progress; protocol **6** (1.8.1) adds door bindings to lock records and the geometry update that follows retracting panels; protocol **7** (1.8.2) adds typed credentials (integer or 128-bit), each record's removal policy, slot-bound key ring screens and the request to open a worn key ring. Combinations never travel to clients or derive from public IDs.
- Twelve data-driven enchantments preserve their levels, costs, incompatibilities and server configuration toggles.
- Nineteen common mixins (two of them accessors) cover protection, the block-state door guard, structures and enchantment/trade integration; twelve optional door-mod hooks in `locks_doors.mixins.json` are applied only for their verified mod versions; three optional Carry On mixins ship when its jar is vendored.
- Global loot modifiers replace Forge's loot injection event. Data pack directories use `recipe`, `loot_table`, and `tags/item` or `tags/block`; shared material tags use `c:`.

See [PORTING_NOTES.md](PORTING_NOTES.md) for platform details and [KNOWN_ISSUES.md](KNOWN_ISSUES.md) for validation limits.

## Upgrading from Forge 1.20.1

Back up the world before a Minecraft version upgrade. Legacy lock items, nested key-ring inventories, chunk `ForgeCaps`, structure locks, saved IDs and the Forge 1.7.5 combination salt are imported. Public-ID-derived combinations from 1.7.4 and earlier are rerolled once; keys, ownership and open state remain intact. Previously reshuffled combinations and combinations already saved by 1.7.5 are preserved. Downgrading to the older implementation is unsupported.

An actual representative Forge world still needs the upgrade/save/restart acceptance checks listed in [KNOWN_ISSUES.md](KNOWN_ISSUES.md). Fixture tests do not establish that every modpack upgrade is safe.

## License

This project is distributed under the **Attribution-NonCommercial 3.0 Unported (CC BY-NC 3.0)** license, consistent with the original Locks mod.
