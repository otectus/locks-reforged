# Locks Reforged

**An unofficial port of the Locks mod by [Melonslise](https://github.com/Melonslise) to Minecraft 1.21.1 on NeoForge.**

Locks is a small but unique mod that lets you attach flexible, universal locks to any block in the game — including blocks from other mods. Protect your doors, chests, furnaces, and more with a dynamic locking system and an interactive lock picking minigame.

---

## Features

### Lock Any Block
Attach locks to **any block** — not just chests. Doors, trapdoors, furnaces, dispensers, hoppers, and modded blocks all work. Locks are spatial, so a single lock can cover multiple blocks at once (up to a configurable volume, 6 blocks by default).

### Seven Tiers of Locks (+ Custom!)

| Lock | Pins | Enchantability | Resistance | Pick Wear |
|------|------|----------------|------------|-----------|
| Wood | 5 | 15 | 4 | 1 |
| Copper | 6 | 16 | 8 | 2 |
| Gold Plated | 6 | 22 | 6 | 2 |
| Iron | 7 | 14 | 12 | 3 |
| Steel | 9 | 12 | 20 | 6 |
| Diamond Plated | 11 | 10 | 100 | 12 |
| Netherite | 14 | 8 | 200 | 24 |

- **Pins** — Number of pins in the lock picking minigame. More pins = harder to pick.
- **Enchantability** — How likely the lock is to receive powerful enchantments.
- **Resistance** — Explosion resistance. Diamond and Netherite locks are virtually indestructible.
- **Pick Wear** — Durability this lock takes off a lock pick on every wrong pin. Higher = eats picks faster.

### Seven Tiers of Lock Picks (+ Custom!)

| Lock Pick | Strength | Enchantability | Durability | Wrong pins vs. its own tier |
|-----------|----------|----------------|------------|------------------------------|
| Wood | 0.20 | 5 | 32 | 32 |
| Bobby Pin (copper) | 0.28 | 7 | 48 | 24 |
| Gold | 0.25 | 22 | 40 | 20 |
| Iron | 0.35 | 10 | 96 | 32 |
| Steel | 0.70 | 12 | 192 | 32 |
| Diamond | 0.85 | 10 | 384 | 32 |
| Netherite | 0.95 | 15 | 768 | 32 |

- **Strength** — Which locks the pick may attempt at all (the Complexity gate). It does **not** affect how fast the pick wears out.
- **Enchantability** — How well the pick takes enchantments at the enchanting table. The gold pick is the mod's "enchant me" tier, exactly like vanilla gold gear.
- **Durability** — Durability points before the pick breaks.

Netherite locks and picks are **fire-resistant** and survive in lava, just like vanilla netherite gear. Both are crafted at a smithing table from their diamond equivalent using a Netherite Upgrade Template.

All locks and lock picks are **fully data-driven** — add your own custom tiers via simple JSON files, or tweak existing stats through config files, TOML overrides, or datapacks. No code changes needed!

### Lock Picking Minigame
Pick locks with an interactive pin-matching minigame. Match each pin to crack the combination.

**Lock picks use durability.** A wrong pin does not roll the dice on destroying your pick — it costs a fixed amount of durability, set by the **lock** you are picking, and the pick breaks only when that durability hits zero. You can watch the bar and know exactly how many mistakes you have left. The shipped values give a pick roughly **32 mistakes against a lock of its own tier**; bring a wood pick to a netherite lock and one wrong pin ends it. A guess that is off by exactly one pin costs about a third as much (never less than 1). Picks are proper tools, so Mending and Unbreaking work on them, and every tier can be repaired at an anvil.

**Picks still stack to 64.** Minecraft normally makes a durable item unstackable, but Locks restores the full stack size — and only ever wears down *one* pick at a time. The first wrong pin that actually costs durability splits the stack for you: the single pick in your hand takes the damage while the untouched remainder returns to your inventory. Break it, and only that one item is consumed; the next pristine pick is already in hand and the attempt continues. A worn pick will not merge back into a fresh stack until it is repaired, which is what keeps the damage on the one pick that earned it. An anvil also refuses to apply an enchanted book to a stack of more than one pick, so a single book cannot enchant 64 picks at once.

*Optional:* turn on **Allow Itemless Lock Picking** and players can play the same minigame with an empty hand, no lock pick required. Itemless attempts never consume or damage anything and are never blocked by Complexity, but a wrong pin drops every solved pin. Off by default; physical picks work exactly as before either way.

### Keys & Key Rings

A Key Blank is uncut — it opens nothing until you pair it with a lock, and **you pair it before placing the lock**:

1. Craft a **Key Blank**.
2. Before placing the lock, put one Key Blank and the lock together in any crafting grid — your 2×2 inventory grid works, and so does a crafting table.
3. The recipe gives back the lock and produces a **Key** matching it.
4. Place the lock. That Key now unlocks and re-locks it.
5. Craft the paired Key with another Key Blank to make a spare.

The recipe is shapeless, and one blank makes one key. The lock or key you copy from comes back unchanged, exactly once. A Create mechanical crafter can pair keys too.

**A blank key cannot copy a lock that is already placed** — otherwise any visitor could cut themselves a matching key and your lock would protect nothing. Right-clicking a placed lock with a blank just reminds you of the workflow. If you placed a lock before pairing it, sneak with an empty hand to take the unlocked lock back, pair it, and place it again.

Carry a **Key Ring** to hold up to nine keys — it opens any lock whose key is inside and accepts only paired keys. With Curios installed you can wear it: look at a lock to use it, and sneak + right-click the air with an empty hand to open it. A **Master Key** opens everything.

One click with a key acts on every lock on that chest, door or vault that the key opens, all together: if any is locked they all unlock, otherwise they all lock. A lock your key does not open keeps the block shut. New locks get 128-bit credentials; your existing locks and keys keep working.

### Enchantments

**Lock enchantments** — go on the lock:

| Enchantment | Max Level | Effect |
|-------------|-----------|--------|
| **Shocking** | V | Electrocutes players who fail a pick attempt (bypasses armor) |
| **Sturdy** | III | Makes every wrong pin cost the pick more durability (+50% per level by default) |
| **Complexity** | III | Blocks lower-tier picks from attempting the lock at all |
| **Silent** | I | Suppresses the rattle sound when access is denied. Incompatible with Shocking |
| **Auto-Pick** | III | 10%/20%/30% chance to instantly open the lock, bypassing the minigame. Incompatible with Complexity |
| **Reinforced** | III | Increases explosion resistance by 50%/100%/150% |
| **Awareness** | I | The lock does not apply to whoever placed it — the block opens for them normally while staying locked to everyone else. Sneak + right-click with an empty hand to act on the lock itself |

**Lock pick enchantments** — go on the pick, and provide counterplay:

| Enchantment | Max Level | Effect |
|-------------|-----------|--------|
| **Finesse** | III | Reduces the durability a wrong pin costs, 15% per level (counters Sturdy). Incompatible with Last Catch |
| **Attunement** | II | Boosts effective pick strength against complex locks (counters Complexity) |
| **Grounded** | III | Reduces damage from Shocking locks while holding the pick, in either hand (counters Shocking) |
| **Quiet Hand** | I | Reduces the sound of failed pin attempts |
| **Last Catch** | I | ~20% chance that a wrong pin costs no durability at all. Incompatible with Finesse |

A wrong pin always costs at least 1 durability, so no combination of enchantments and config values makes picking free. Lock picks are enchantable at the enchanting table. Each of the 12 enchantments can be individually disabled — and the lock pick enchantments' effects tuned — in the server config, and one master switch turns them all off. A disabled enchantment does nothing anywhere and is never randomly found or applied at an anvil, but it stays on existing items and comes back if you re-enable it.

**Tune how often they appear**, separately from how strong they are: per source (enchanting table, random loot, librarian books, wandering-trader locks, generated locks) and per enchantment. A weight of 0 keeps an enchantment out of random acquisition without touching its effect on items that already have it.

### Full Protection
Locked doors cannot be opened by villagers or any other door-opening AI — including modded NPCs that drive a vanilla or subclassed door. Closing a locked door is still allowed; only opening is refused. Re-locking an open door closes it, so a door can never stand open while its lock reports locked.

**Whole doors, any door.** A lock on a door covers the whole door — both halves, every third of a tall door, every panel of a garage door or portcullis, every block of a big door, and its double-door partner — and keeps working while the door opens, closes or (Macaw's garage doors) retracts its panels. Clicks on any part, redstone, AI and other mods' double-door features are all checked. A door is closed and verified before a lock is placed or relocked; if it cannot close, you keep the lock item and are told why.

Locked blocks are also protected from:
- Redstone activation (an unlocked door reacts to its redstone normally again)
- Hopper extraction, and mods that cached the container's item handler before it was locked
- Piston movement
- Explosions
- Breaking (configurable), including zombies breaking locked doors

Locking a chest or barrel closes the screens of anyone who has it open (their cursor item is returned), so a lock always takes effect immediately.

### Arena Resets & Admin Commands
Operators, the console, command blocks and datapack functions can manage locks by coordinates with **`/locks`**: relock a lock (keeping its combination or rolling a new one, keys keep working either way), unlock it, count or inspect the locks at a target or in an area, relock everything touching an arena box, and make sure a lock of a given type is there with `ensure` — optionally **fixed in place**, so players can pick it but never take it home. Commands work on loaded chunks only, check everything before changing anything, and return counts for `execute store` — so an adventure map or dungeon can relock its loot after its own reset with no player present. A reset also ends lock-picking attempts in progress, closes open container screens and stops automation that held the container's inventory. An example datapack is included in the source repository. Read-only **`/locks generation inspect`**, **`stats`** and **`explain-loot`** show what automatic lock generation decided at a block, how often, and how a loot table was valued.

### Loot-Scaled Lock Generation
Lock tier is determined by the **value of a chest's or barrel's loot table contents**. Village chests get wood or copper locks, while end city chests get gold or diamond locks.

- **Deterministic estimate, cached per loot table** — the value is computed by reading the loot table's own JSON (pools, rolls, weights, nested table references and tag entries) rather than by rolling loot, so the same table always scores the same across restarts and the cost is paid once.
- **Sub-linear stack count** — item value scales with the square root of stack size, so 64 cobblestone doesn't outrank a diamond sword.
- **Rarity and enchantment weighting** — an item's rarity tier multiplies its value, and loot-table enchantment functions push an item up a rarity band.
- **Item value overrides** — configurable per-item base values for materials like diamonds, emeralds, and netherite that are valuable but have common rarity. 15 vanilla items have sensible defaults.
- **A chest whose loot value falls below the lowest configured threshold gets no lock at all.** Raise the thresholds to reserve the best locks for the best chests and leave ordinary chests unlocked.
- **Modded loot tables count too.** Entry types are matched on their full namespaced id, and Placebo's stack entries (used by Apotheosis) are priced. Loot that cannot be priced, like Apotheosis's random gems and affix items, is **never treated as worthless**: it follows the `Unknown Loot Table Policy` (by default, a lock from the weighted pool), and a partly priced table never gets a weaker lock than its priced part earns. `Loot Table Value Overrides` and `Loot Entry Type Values` let you set values yourself.
- Can be switched off in favour of random weighted selection, and a separate **Lock Generation Chance** (default 1.0 — every eligible chest) skips chests outright.

### World Integration
- Locked chests spawn naturally in structures with loot-value-scaled tiers, including modded structures
- Loot barrels and trapped chests in generated structures get locks too (on by default), and so do structure chests that ship pre-filled with items
- A one-time check of every newly generated chunk catches loot containers placed after the main pass, such as dungeon chests that land in a neighbouring chunk, with one lock per double chest even across chunk borders
- Optionally, doors in generated structures can be locked (off by default — it can lock players out of village houses). Each door leaf gets one lock covering both halves
- Generation can be limited by dimension, loot table, container block, structure and a block tag, and only ever affects newly generated chunks: existing worlds are never rescanned
- Lock picks, keys and mechanisms are injected into chest loot tables (configurable by pattern, `minecraft:chests/` by default)
- Villagers of a configurable profession (toolsmith by default) sell lock picks and lock mechanisms — and, as an opt-in, early-game wood/copper/iron locks
- Wandering traders offer gold and steel picks, steel locks, and rare diamond and netherite locks (enchanted by default; configurable)
- Every trade category can be toggled independently, so you can stop selling picks while still selling locks

### Native Steel — self-sufficient, but defers to your modpack
Locks Reforged ships its own steel so the steel tier is fully craftable with no other mod: **Steel Ingot**, **Steel Nugget**, and **Steel Ore** / **Deepslate Steel Ore** (uncommon Overworld generation; smelt or blast into ingots). Everything lives in the standard `c:ingots/steel`, `c:nuggets/steel`, and `c:ores/steel` tags, so steel from Create, Immersive Engineering, Mekanism, Thermal, etc. works in every Locks recipe.

When your pack already has a steel economy, Locks **detects it and steps aside** — it stops generating its ore and offering redundant steel-production recipes (its own tag entries are ignored during detection, so its ingot never masks a real provider). Each form is independent: a mod with steel ingots but no nuggets still gets Locks' nugget as a fallback. The native blocks/items always stay registered (existing worlds and stacks stay valid; disabled steel is still `/give`-able) — only *acquisition* is toggled. A server-config **`Steel Material Mode`** (`AUTO` / `FORCE_NATIVE` / `EXTERNAL_ONLY`) overrides the automatic behavior.

### Mod Compatibility
- **Curios** *(optional)* — the Key Ring works from a curio slot without occupying your hand.
- **Carry On** *(optional)* — locks travel with a block you pick up and carry. Configurable: whether locked blocks may be carried at all, whether carrying one requires authorization, and whether picking up part of a multi-block lock is refused.
- **Respawning Structures** *(optional)* — respawned structures get their chests, barrels and (if enabled) doors relocked with the world-generation rules; player-placed locks are left alone.
- **Door mods** *(optional, NeoForge 1.21.1 releases)* — **Macaw's Doors** 1.1.2 and 1.1.5 (garage doors, portcullises, Japanese, stable and plain doors), **Dramatic Doors** 1.21.1-3.3.x, **Quark** 4.1 and **Double Doors** 7.x double-door opening, **ManyIdeas Doors** (Core 3.0.x–3.1.x, big doors included) and **Create** 6.0 stationary sliding doors. Contraptions never move a locked door. Untested versions are reported in the server log and new locks on their doors are refused.
- **Apotheosis and other structure mods** *(optional)* — their loot chests are valued from their real loot tables, Placebo stack entries included, and locked like any other structure chest; loot still rolls only when a chest is opened. Tested with Apotheosis on Forge 1.20.1; not yet run with its 1.21.1 releases.
- **Lootr** *(optional)* — locking containers that are already Lootr containers when generation finds them is opt-in (`Include Lootr Containers`); they are independent single locks, and ordinary double chests in the same pack keep one joined lock. A locked double chest that Lootr converts later gets one lock per chest.
- **Create** *(optional, 6.0.x)* — a lock on any block of an **item vault** protects the whole vault: no hopper, chute, funnel, arm or packager can move items in or out while it is locked, and they resume the moment it is unlocked. A vault carrying a lock cannot be extended, split with a wrench or carried off by a contraption until the lock is removed. Mechanical crafters pair keys and give the source back.
- **C2ME and other async-chunk mods** — chunk lockable data is parsed off-thread safely and handed to the world on the main thread, so async chunk loading does not deadlock or drop locks.

---

## Adding Custom Locks & Lock Picks

Locks Reforged has a fully data-driven item system. You can add entirely new lock and lock pick tiers — or tweak existing ones — using three different methods depending on your needs.

### Method 1: Config Folder (New Custom Items)

Drop a JSON file into the config folder to register a brand new lock or lock pick item. The mod auto-discovers these at startup.

**To add a custom lock**, create `config/locks/lock_types/<name>.json`:
```json
{
  "length": 7,
  "enchantment_value": 14,
  "resistance": 12,
  "pick_wear": 3,
  "fire_resistant": false
}
```
- `length` — Number of pins (1–20)
- `enchantment_value` — Enchantability (1–50)
- `resistance` — Explosion resistance (0–1000)
- `pick_wear` — Lock pick durability a wrong pin costs on this lock (1–1000, optional, default 1)
- `fire_resistant` — Whether the item survives fire and lava (optional, default false)

**To add a custom lock pick**, create `config/locks/lockpick_types/<name>.json`:
```json
{
  "strength": 0.5,
  "enchantment_value": 10,
  "durability": 96,
  "fire_resistant": false
}
```
- `strength` — Which locks the pick may attempt, the Complexity gate (0.01–10.0). Does not affect wear
- `enchantment_value` — Enchantability at the enchanting table (0–50, optional, default 0 = not table-enchantable)
- `durability` — Durability points before the pick breaks (0–10000, optional, default 64). **0 makes it unbreakable** — the escape hatch for packs that want the old "picks never break" feel
- `fire_resistant` — Whether the item survives fire and lava (optional, default false)

The filename becomes the item's registry name under the `locks:` namespace (e.g., `netherite_lock.json` registers as `locks:netherite_lock`). Config-folder items override JAR-bundled items of the same name, so you can also use this to replace built-in stats.

**Important:** Custom items registered this way will appear in-game automatically, but they will be invisible and uncraftable without:
- A **resource pack** providing a model and texture (`assets/locks/models/item/<name>.json`, `assets/locks/textures/item/<name>.png`), and optionally a lock picking screen texture (`assets/locks/textures/gui/<name>.png`, which falls back to the iron lock's)
- A **datapack** providing a crafting recipe (`data/locks/recipe/<name>.json`) and adding the item to the appropriate tag (`data/locks/tags/item/locks.json` or `lock_picks.json`)

The mod creates example files at `config/locks/lock_types/_example.json.disabled` and `config/locks/lockpick_types/_example.json.disabled` on first launch for reference.

### Method 2: Datapack Stat Overrides (Tweak Existing Items Per-World)

Datapacks can override the stats of any existing lock or lock pick on a per-world basis. Overrides are applied on world load and whenever `/reload` is run, making them ideal for modpack authors or adventure maps.

**To override lock stats**, place a JSON file at `data/<namespace>/locks/lock_stat_overrides/<name>.json`:
```json
{
  "item": "locks:iron_lock",
  "length": 3,
  "resistance": 50
}
```

**To override lock pick stats**, place a JSON file at `data/<namespace>/locks/lockpick_stat_overrides/<name>.json`:
```json
{
  "item": "locks:iron_lock_pick",
  "strength": 1.5
}
```

Only the fields you list are changed — omitted fields keep their current values. Multiple datapacks can provide overrides; they stack in datapack load order.

A lock's `pick_wear` **can** be overridden here, because it is read fresh on every wrong pin. A lock pick's `durability` **cannot** — it is baked into the item when it is registered at startup, long before any datapack loads, and a `durability` key here is ignored with a warning in the log.

### Method 3: TOML Config (Override Stats Without Datapacks)

Every built-in lock and lock pick has TOML config entries in `locks-common.toml` that let you override individual stats without needing a datapack. Set any value to `-1` (or `-1.0` for pick strength) to use the JSON default. Each lock also has a `Pick Wear` entry. Pick **durability** is the one stat that cannot be set here or by datapack — set it in `config/locks/lockpick_types/<name>.json`.

```toml
# Example: make the copper lock have 8 pins instead of 6
["Lock Stats"."Copper Lock"]
    Length = 8
    "Enchantment Value" = -1
    Resistance = -1
    "Pick Wear" = -1

# Example: double the copper pick strength
["Lockpick Stats"]
    "Copper Lockpick Strength" = 0.56
```

TOML overrides are applied before datapack overrides, so datapacks take final precedence.

### Override Priority

When multiple systems provide values for the same stat, the order of precedence is:

1. **Datapack stat overrides** (highest priority, applied on `/reload`)
2. **TOML config overrides** (applied on config load)
3. **Config folder JSON** (overrides JAR defaults at startup)
4. **JAR-bundled JSON** (lowest priority, built into the mod)

### A Note on Mechanisms

Lock mechanisms (Wood, Copper, Iron, Steel) are basic crafting components — they are not data-driven and cannot be added via config or datapack. Each lock recipe requires its corresponding mechanism as the center ingredient.

---

## Configuration

All settings are customizable via config files in `config/`. A copy of `locks-server.toml` placed in `saves/<world>/serverconfig/` overrides it for that world:

**`config/locks-common.toml`** — World generation and item stats
- **Lock Generation Chance** — Chance (0.0–1.0) that an eligible generated chest receives a lock (default: 1.0, every chest); barrels use it too unless overridden
- **Generation Targets** — Chest, trapped chest, barrel (default: on) and door (default: off) generation switches, barrel chance and loot-table rule, door chance, structure-only rule, door lock pool, structure allow/deny lists, a dimension denylist, and a loot-table denylist and allowlist
- **Generated Containers** — Master switch for generated chest and barrel locks, prefilled structure containers (default: on), modded container adapters (default: on), Lootr containers (default: off), container block allow/deny lists, `Unknown Loot Table Policy` (default: `WEIGHTED_RANDOM_LOCK`) and `Unknown Loot Default Tier`, and `Generation Diagnostics` (default: `OFF`)
- **Generation Enchant Chance** — How often generated locks are enchanted (default: 40%)
- **Generated Locks / Generated Lock Chances** — Which lock tiers appear in worldgen and their relative weights (used when loot-scaling is off; also the tier order for `Loot Value Tiers`)
- **Randomize Loaded Locks** — Whether structure placement randomizes the lock tier and key credential (default: false); each placement always gets an independent combination
- **Loot-Scaled Locks** — Lock tier based on chest loot value (enabled by default), with `Default Item Value`, rarity multipliers, `Enchantment Value Bonus`, `Item Value Overrides`, `Loot Table Value Overrides`, `Loot Entry Type Values`, and the per-tier `Loot Value Tiers` thresholds (default `[3.0, 6.0, 10.0, 16.0, 24.0, 40.0, 60.0]`)
- **Lock Stats / Lockpick Stats** — Per-tier stat overrides (see above)

**`config/locks-server.toml`** — Server-side gameplay rules (a per-world copy in `saves/<world>/serverconfig/` overrides it)
- **Lockable Blocks** — Regex patterns for which blocks can be locked (default: chests, barrels, hoppers, doors, trapdoors, fence gates, shulker boxes)
- **Lockable Tags** — Block tags whose members can be locked (default: `locks:lockable`)
- **Max Lockable Volume** — Maximum blocks a single lock can cover (default: 6)
- **Allow Removing Locks** — Whether unlocked locks can be removed by sneaking (default: true)
- **Protect Lockables** — Whether locked blocks are break-proof in survival (default: true)
- **Easy Lock** — One-click lock placement (default: true)
- **Steel Material Mode** — `AUTO` / `FORCE_NATIVE` / `EXTERNAL_ONLY` (default: `AUTO`)
- **Display** — Hide Lock ID, Hide HUD Enchantments, Hide HUD Tooltip (all default: false)
- **Enchantments** — A master switch plus individual switches for each of the 12 enchantments (7 lock-side + 5 lock-pick-side). The **Acquisition** subsection sets, per source, whether Locks enchantments appear and how often (`Enabled`, `Appearance Multiplier`), a weight multiplier per enchantment, and the wandering-trader `Lock Enchant Chance`. The **Lock Pick** subsection tunes `Finesse Wear Reduction Per Level` (0.15), `Attunement Strength Per Level` (0.10), `Sturdy Wear Per Level` (0.5), `Near Miss Wear Multiplier` (0.33), `Grounded Reduction Per Level` (0.20), `Last Catch Save Chance` (0.20), and `Quiet Hand Volume` (0.25)
- **Enchantments.Shocking** — Damage formula (`Base` 0.0 + level × `Per Level` 1.5, clamped to `Max Damage` 1024.0), a cooldown, whether the enchantment is required at all, and four independent triggers: on pick break (default: true), on wrong pin, on unauthorized interaction, and on block break attempt (default: false). Creative players are exempt
- **Netherite Lockpick Unbreakable** — When enabled, netherite lock picks never break (default: false)
- **Allow Itemless Lock Picking** — Let an empty main hand play the lock picking minigame with no lock pick (default: false)
- **Loot Table Injection Patterns** — Which loot tables receive lock pick / key injection (default: `minecraft:chests/`)
- **Trades** — Master and per-category switches for villager and wandering trader sales, plus `Villager Profession` (default: `minecraft:toolsmith`). Villager *lock* sales are opt-in (default: false); every other category defaults to on
- **Commands** — Budgets for `/locks area`: `Max Region Volume` (1,048,576), `Max Region Chunks` (64), `Max Affected Records` (1,024)
- **Compatibility.CarryOn** — Whether Carry On integration is active, whether locked blocks may be carried, whether carrying one requires authorization, whether partial multi-block pickups are denied, and transfer logging

**`config/locks-client.toml`** — Client-side settings
- **Deaf Mode** — Visual feedback for lock picking accessibility (default: true)

**Stale config files:** When the mod is updated with new tiers (e.g. Copper was added after the initial release), existing TOML files keep their old defaults. For example, the "Generated Locks" list won't include `locks:copper_lock` unless you manually add it or delete `locks-common.toml` to let it regenerate with the new defaults.

---

## Version and Upgrades

**Locks Reforged 1.8.2**, aligned with the Forge 1.20.1 release: whole-vault locks for Create item vaults, arena-ready `/locks` command results (fixed locks, whole-target selection, area queries), and a key-system overhaul (128-bit credentials, validated key rings, one decision per key click). It includes 1.8.1's locks that protect whole doors, with compatibility for the door mods listed above, and 1.8.0's `/locks` administration commands, enchantment controls, generated barrel and door locks, and locks for modded structures' loot containers. It also includes the 1.7.5 changes: secret combinations, safe picking-session sequencing, independent structure locks and retained failed Carry On transfers. Existing keys and ownership are preserved; combinations derived from public IDs by 1.7.4 and older reroll once. Back up worlds before upgrading Minecraft. See the project README and validation notes for the legacy-world QA checklist.

## Requirements

- Minecraft **1.21.1**
- NeoForge **21.1.248** or later in the 21.1 series
- Java **21**

Optional: **Curios for NeoForge** (9.x; built against 9.5.1), **Carry On for NeoForge 1.21.1** (built against 2.2.6.13), **Create** (6.0.x; checked against 6.0.10), and the door mods listed under Mod Compatibility. None is required.

**Multiplayer note:** client and server need the same Locks Reforged network protocol (currently `7` on NeoForge, since 1.8.2). It is checked at the handshake, and a mismatched connection is refused cleanly rather than misbehaving later. Running the same release on both sides is recommended.

---

## Credits

- **Original Author:** [Melonslise](https://github.com/Melonslise)
- **Original Mod:** [Locks on CurseForge](https://minecraft.curseforge.com/projects/locks)
- **Textures:** Hoonts, Artsy (ydgy)
- **Sounds:** [freesound.org](https://freesound.org)

This is an unofficial port that preserves all original gameplay. Licensed under **CC BY-NC 3.0**, consistent with the original mod.
