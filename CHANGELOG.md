# Locks Reforged Changelog

## 1.8.3 — Forge 1.20.1

### Fixes

- **Two Lootr chests side by side each get their own lock.** A vanilla double chest locked by world generation (or by hand) became two independent Lootr chests when Lootr converted it, but kept one lock spanning both, drawn on only one of them (`/locks info` listed it as a custom lock). Such a lock is now replaced by one lock per chest, with the same keys, combination, locked state, item and removal policy. Locks left this way by earlier versions are split the next time their chunk loads. Ordinary double chests in a Lootr pack still keep one joined lock.
- **Lock picks and mechanisms now appear in structure loot.** The loot added to vanilla chest tables (dungeons, temples, shipwrecks, strongholds and the rest) never took effect in the 1.20.1 port: it was skipped on world load and failed with an error for every table on `/reload`. It is now a Forge global loot modifier (`locks:injected_chest_loot`) that rolls `locks:inject/<path>` into every table matching `Loot Table Injection Patterns`, so config changes apply at once and datapacks can override the extra loot like any loot table.

## 1.8.2 — Forge 1.20.1

### Key system fixes

- **Key pairing no longer loses or duplicates the source.** The source lock or key went back to the grid as its whole stack, so a stackable source (an item a pack added to `locks:keys` or `locks:locks`) came back multiplied; now exactly one goes back and the grid keeps the rest. Pairing no longer writes into the grid while a result is previewed: result and returned source are built from one plan, so previews, shift-crafting and executors that ask in any order always agree. A brand-new lock in the grid gets its credential on the server before the result is shown, so keys cut from fresh locks still match.
- **Key rings are a real inventory.** Only paired keys with a valid credential go in, through the ring's screen or another mod's automation alike; blanks, unpaired or damaged keys, other rings, lock picks, the Master Key and unrelated items are refused. Simulation never writes, bad slots and amounts change nothing, contents are decoded with slot and count checks, and every credential check reads the validated contents instead of raw NBT. Shift-clicking stackable keys in or out no longer loses or duplicates any.
- **The ring screen belongs to one ring.** It is bound to the exact slot it was opened from (hand, inventory or Curios slot, chosen by the server); moving, dropping, swapping or losing that ring closes it, and while it is open the ring cannot be picked up, number-key or off-hand swapped, thrown or double-click collected. Held-ring use no longer falls through to the other hand.
- **Worn (Curios) rings open with the gesture that was always documented.** Sneak + right-click the air with an empty main hand now sends a small request; the server checks everything again, opens your first worn ring in a fixed order, and rate-limits requests. It never fired before, because it listened to the wrong event. A worn ring now only acts on the lock model you are looking at, unobstructed, instead of scanning every loaded lock with the same credential.
- **One key click, one decision.** A key, key ring, worn ring or the Master Key now acts on every lock on the target it opens, together: if any of them is locked they all unlock, otherwise they all lock. Previously the first locked record had to match, records were toggled one by one, and overlapping locks in mixed states could flip in opposite directions. Locks the key does not open keep the block shut. One sound per click.
- **Reading never creates a credential.** Tooltips, ring scans, Curios and Carry On checks no longer write a random credential into what they look at. Unpaired keys stay unpaired ("Unpaired" in the tooltip) instead of turning into keys for nothing. A credential is only created by the server, for a lock.
- **One credential policy everywhere**: held keys, rings, Curios, Carry On, recipes, commands and saved data use the same validated rules. The Master Key, rings, blanks and picks never count as ordinary keys, even when a datapack adds them to `locks:keys`. A damaged credential is reported ("Damaged credential") and never silently replaced.
- **New 128-bit credentials.** Every lock that gets a credential from now on gets a random 128-bit one. Existing integer credentials keep working exactly as before; the two formats never match each other. Two old locks that happen to share a number stay equivalent, since old saves cannot tell which key was meant for which.
- **Placement keeps the lock and its item in step.** The stored lock item gets its credential and pin count before the lock is built from it. Records saved by older builds whose stored item lacked a credential or pin count get the record's back on load, so removing such a lock returns an item that matches its keys.
- **Diamond-to-netherite upgrades** keep the credential, name, enchantments and owner (keys still fit) and take the netherite tier's pin count instead of keeping the diamond count baked into a lock that had been placed before. The recipe type is now `locks:lock_smithing_transform`.
- **Structure templates** give every placement its own lock item as well as its own lock, so placements no longer share item data.

### Persistence

- **A lock spanning several chunks keeps its newest state.** Each dimension now keeps the authoritative copy of such records, with a revision that only grows, in `data/locks_records.dat`. After a restart, an older copy saved in one of its chunks never replaces newer state, whatever order the chunks load in, and a deleted or moved record never comes back from a chunk that still held a copy. Disagreeing copies from older saves are logged; nothing is re-rolled.
- **Removing a lock no longer loads its other chunks.** Deletion is remembered until every chunk it touched has been saved without it.
- **Unreadable lock records are kept, not deleted.** A saved record with a damaged credential, a missing item or impossible bounds stays in its chunk unchanged but unenforced, is named in the log, and is reported by `/locks info`.

### Commands

The syntax of every 1.8.0/1.8.1 command is unchanged. New and changed:

- **New `area query <from> <to> [locked|unlocked|present]`**, and **`query <pos> [predicate]`** with `locked` as the default and a new `present` predicate. Queries return counts of distinct records; 0 is an ordinary answer. (`exists` and `count` are kept.)
- **New `ensure <pos> <lock_item> removable <true|false>`**: fixes an arena lock in place (players can still pick and unlock it, but cannot take it off by hand or carry it away with Carry On, and contraptions cannot move it) or releases it. The policy is saved with the record.
- **Results**: `relock`, `unlock`, `ensure` and the `area` mutations return the records in the requested state, counting ones that already were, so a repeated reset returns the same number; the feedback says how many changed or were created. A relock or unlock with nothing to act on now fails instead of returning 0.
- **Whole targets**: a position selects both halves of a double chest, a whole door, or a whole Create vault, and finds every record on it, including an older lock covering only part of it. A target that is only partly loaded fails with an availability error instead of answering 0.
- **Areas act on records that intersect the region**, whole, after checking their entire footprint (including chunks outside the region); `area preview` lists the ones reaching outside and marks unloaded ones.
- **`ensure` never replaces a lock**: a lock of a different type on the target is reported as a conflict and nothing changes. It now also locks a complete Create vault.
- **`info`** shows the resolved target, availability problems, whether each record covers the whole target, its credential format and removal policy, and quarantined records. **New `inspect create`** shows the Create integration's state.
- New error messages name the target and what to do about it.

### Containers and automation

- **Item handlers re-check the lock on every operation.** Handlers that other mods fetched from a chest, barrel, hopper, dispenser, dropper, shulker box, furnace or brewing stand while it was unlocked stop moving items the moment it is locked, simulation included; only new lookups were refused before. Brewing stands' side handlers are now protected at all.
- **Hoppers** can no longer reach the items of a locked half of a double chest through its open half.
- **Open screens**: hopper, dispenser, dropper and shulker box screens now become invalid when their inventory is locked against the viewer, like chest screens, and a reset closes them.

### Create (0.5.1.x and 6.0.x)

- **Item vaults lock whole.** A lock on any block of a vault covers the complete, verified vault (up to 3x3x9 = 81 blocks, within the new `Max Vault Lock Volume`), from a click, a manual selection naming one whole vault, or `/locks ensure`. A partly unloaded or incomplete vault is refused, never narrowed to one block. Locks attached anywhere on a vault (older partial ones included) protect its whole shared inventory, for keys, picks, break and explosion protection and commands.
- **Locked vaults refuse automation**: hoppers, chutes, funnels, arms, packagers and other mods' pipes can neither insert nor extract, including any that cached the vault's inventory earlier; the guard sits inside Create's own versioned inventory, and every lock change tells Create's waiting consumers to look again, so transfer resumes as soon as the vault is unlocked.
- **A vault carrying any lock keeps its footprint** until the lock is removed: vaults placed against it stay separate instead of merging, wrench rotation, splitting and dismantling are refused, and contraptions refuse to take any of its blocks, before anything is captured.
- **Contraptions**: Locks' movement check now runs before any other mod's on both release lines and cannot be overridden by them. It also refuses blocks under fixed locks, besides locked blocks and doors with locks.
- **Mechanical crafters pair keys** and return the source exactly once, for Locks' pairing recipe only, respecting `allowRegularCraftingInCrafter` and recipe automation exclusions. Where the crafter hook is not active, the pairing does not match in a crafter, so nothing is consumed.
- New `[Compatibility.Create]` section in `locks-server.toml`: `Enable Create Vaults`, `Max Vault Lock Volume` (81), `Enable Mechanical Crafter Key Pairing`. `create:item_vault` joins `locks:lockable` as an optional entry.
- Every Create hook is version-gated and checked against the installed jar's bytecode before it is applied (new `locks_create.mixins.json`); unsupported versions are reported and get no vault locks. Nothing about Create is needed to build or run Locks.

### Example datapack and documentation

- The example datapack in `examples/arena_reset_datapack/` was rewritten as a complete arena loop (namespace `arena`): load tag, start/stop, a cycle that locks before refilling, a demo refill and boss respawn that never accumulates, exactly one scheduled next cycle, and a failure stop. The 1.8.0 `locks_demo` functions are gone.
- New references: `docs/commands.md`, `docs/create-compatibility.md`, `docs/key-system.md`.

### Upgrading

- **Network protocol bumped to `6`**: client and server must both run 1.8.2.
- Saves gain optional data (`Rev`, `Removable` and 128-bit `Credential` tags, and `data/locks_records.dat`). Older builds ignore it, but they would give 128-bit locks and keys new random integer credentials: keep a backup before downgrading.
- Datapacks that read `relock`/`unlock` results as "records that changed", `query ... locked` as 1/0 with several records on one block, or relied on area commands skipping records crossing the region's edge, should be checked (see `docs/commands.md`, "Changes from 1.8.0 and 1.8.1").

### Other

- The steel ore, deepslate steel ore, steel ingot and steel nugget textures were redrawn.

### Build and validation

- 349 unit tests (55 new) cover the credential codec (legacy 0/negative values, UUIDs, missing and malformed data, no cross-format match), the pairing plan (one source and one blank, repeated evaluation, missing or damaged credentials), the key decision (mixed states, duplicates, unmatched locks, the Master Key), ring slot decoding, vault geometry (both axes, widths 1-3, every valid length, the 81-block boundary, negative coordinates, neighbouring vaults, incomplete membership), record authority (revision ordering, stale copies, tombstones), command counting and `ensure` conflicts, regions crossing their edge, and lock upgrades.
- The release build now checks the built jar: every mixin config the manifest names, every mixin class and plugin they name, refmap entries for the remapped core hooks, the Create and door adapter classes, and the version in `mods.toml`.
- Runtime, development dedicated server driven by RCON and the dev-only `/locksdev` fake players: point and area commands and their results, `execute store`, conflicts and failures; cached chest handlers and hoppers refused once locked; held key rings, ring validation, keys from either half of a double chest, fixed and removable locks; a stale chunk copy (older revision, opposite state) losing to the authority after a restart that loaded that chunk first; a deletion tombstone created and cleared by chunk saves; and the example datapack through `/function`, `/reload`, `schedule`, a repeating command block and a failed reset.
- Runtime, production jar on Forge 47.2.0 with Create 6.0.8 and with Create 0.5.1.j: all hooks applied; whole-vault locks (2x2x4, 3x3x6) from any block; hoppers and chutes (cached handler included) refused while locked and resumed on unlock; a full layer of vault blocks against a locked vault formed its own vault while the same layer merged with an unlocked one; bearing assembly refused for a vault with an unlocked lock and for a locked chest, allowed for a vault without a lock; state kept across a restart. The same jar without Create loads cleanly.
- Not run yet (need a player client or setups not built for this release), listed in `KNOWN_ISSUES.md`: ring and chest screens with real clients, the Curios gesture, picking sessions during a reset with a real client, wrench actions by a player, mechanical-crafter pairing, packagers and trains, Carry On with Create, and multiplayer key QA.

## 1.8.1 — Forge 1.20.1

### Door-aware locking

A lock on a door now protects the whole door, on every path that can open it, and survives the door working normally. This answers the long-standing "locks don't work with Macaw's garage doors" report: a garage door could be any size, only the clicked panel was locked, other panels and redstone still opened it, and Macaw's Doors 1.1.5 retracting its panels made the cleanup drop the lock.

- **One lock covers the whole door.** Easy Lock resolves the complete door from the block you click: both halves of a door, all three thirds of a tall door, every panel and column of a garage door or portcullis, every block of a big door, and a double door's partner leaf when the pair really is one (same block and facing, opposite hinges, same height; adjacent doors facing different ways are no longer paired). A door Locks recognises but cannot resolve safely is refused with a reason; it never falls back to a one-panel lock. Manual selections (`Easy Lock = false`) on a garage or big door must name that door alone; plain doors keep their manual cuboids.
- **Every opening path is checked**, before the door's own code plays a sound or writes anything: clicks on any part from either side, redstone (including the extra power probes of Macaw's garages), mob AI and other mods calling a door's setter, scheduled ticks, and other mods' double-door features. Each request is planned with the door's own rules, and every lock it would touch is checked: one unlocked or owner-authorized lock never hides another locked one. Closing stays free.
- **Awareness is unchanged**: the owner opens their own Awareness door without unlocking it; redstone, sensors and mobs never get the owner's rights.
- **Locks follow moving geometry.** A garage door retracting and regenerating its panels keeps the same lock record, key, combination, item and enchantments. Locks with a door binding are reconciled once per record per tick however many panels moved; the lock drops, exactly once, only when no durable control of the door is left.
- **Placing and relocking report success honestly.** A lock is placed as one transaction: the door is closed and verified first, and only then is the record created and the item consumed. Relocking closes the door before the lock flips; if the door cannot close (obstructed, partly unloaded, over a limit, unsupported) the lock stays open and the player is told why. `/locks relock` reports such doors as a failure instead of claiming success. Doors with irregular geometry get no optimistic success sound.
- **Unlocking under sustained power** opens the door through its own redstone logic straight away; no lever toggling needed.
- **Changing a locked door's structure is refused**: placing a garage or big-door block against a locked door, or switching a ManyIdeas door's redstone-key mode, says "Unlock this door before changing its structure." An unlocked door may grow; relocking it adopts the new columns.
- **Protection follows the door**: break protection, explosions, pistons, hoppers and redstone suppression use the door's exact blocks, and the block a locked door stands on can no longer be broken out from under it while `Protect Lockables` is on. Zombies cannot break any recognised locked door.

### Supported door mods

Optional at runtime; nothing is bundled. Each hook is applied only to the verified release line and only after checking the target's real method signatures, so an untested version gets a clear log error and refused new locks rather than silent partial protection.

- **Macaw's Doors 1.1.5** (garage doors in four colours, wooden and iron portcullises with retracting panels; Japanese, shoji, sliding-glass and stable doors, whose setter override is now guarded) and **1.1.2** (persistent-panel garage doors with diagonal propagation). Other Macaw's versions are reported unsupported. Garage doors and both portcullises are lockable with the default config, through the optional `#mcwdoors:garage_doors` and `#mcwdoors:portcullis` entries in `locks:lockable`.
- **Dramatic Doors 1.20.1-3.3.x**: tall and short doors, their Create-style sliding variants, their own double-door helper (checked per target, including its upper-third offset) and the tooth door's scheduled re-toggle.
- **Quark 4.0**: while a level has locks, double-door requests from clients are validated (same level, loaded, within reach) before anything is read, and the neighbouring leaf's lock is checked.
- **Double Doors 7.x**: version 7.4 writes coupled door, trapdoor and fence-gate states directly; each write is now checked on its own target, so an unlocked leaf still opens while a locked one stays shut.
- **ManyIdeas Core 1.4.2 to 1.6.x** (ManyIdeas Doors 1.2.4): big doors are bound by the mod's own origin, dimensions and occupancy mask, with their active pair; small double doors plan both leaves together. Their door tags and big-door ids join `locks:lockable`.
- **Create 6.0** stationary sliding and folding doors, pair included, train stations and elevators included. **Contraptions never move a locked block, a bound door or a door carrying a lock**: Create's own movement check refuses the block before anything leaves the world, and the lock stays put. Doors moving on contraptions are not supported.
- **Carry On**: a bound door is never carried, even when only one of its blocks is visible. **Structure templates** capture a bound door only whole, and move its blocks with the template's rotation and mirroring.

### Configuration, commands and data

- New `[Compatibility.Doors]` section in `locks-server.toml`: `Enable Door Compatibility`, per-mod switches (`Enable Macaw's Doors`, `Enable Dramatic Doors`, `Enable ManyIdeas Doors`, `Enable Create Doors`), `Max Door Members` (1024), `Max Door Operation Blocks` (2048), `Max Door Span` (64) and `Log Door Compatibility Diagnostics` (off, rate-limited). These only govern new door locks: existing ones stay enforced whatever they are set to. `Max Lockable Volume` still limits manual selections.
- New `/locks inspect door <pos>` (permission level 2): adapter, mod version and support, how the door resolves, every lock record touching it and its binding state, and whether redstone would be refused. It never prints combinations, key ids or owners.
- `/locks ensure` now also locks a recognised modded door whole, with the same close-then-commit transaction.
- Lock records carry an optional, versioned door binding. Older saves load unchanged, and a binding from a door mod or version this build does not know is kept as it is. A plain lock that predates 1.8.1 on a garage door is kept through panel retraction and adopted into a binding when that is unambiguous. **Network protocol bumped to `5`**: client and server must both run 1.8.1. A world saved by 1.8.1 opened with an older build sees bound door locks as plain locks over their bounding box; keep a backup before downgrading.
- Fixed: placing a lock on an open door counted the door's closing as blocks placed by the player, so a protection mod cancelling that placement could revert the close after the lock existed.

### Build and validation

- 294 unit tests (53 new) cover the binding codecs and limits, the authorization rule (including an Awareness owner beside a foreign lock, and automation), the retracting and persistent garage planners replayed against hand-built worlds (stepped and diagonal doors, mixed states, the stale write after redstone, void fills, limits, unloaded parts, the 1.1.2-to-1.1.5 upgrade), leaf and pair validation, Dramatic's coupling offset, and dispatch for all 245 blocks of Macaw's Doors 1.1.5 and 1.1.2.
- Runtime, dev dedicated server with fake-player interactions (the new dev-only `/locksdev` harness): Macaw's 1.1.5 (27 checks plus a restart), 1.1.2 (8), Dramatic Doors with Double Doors 7.4 (12). Production jar on Forge 47.2.0 with every supported door mod installed together (15 command and redstone checks) and with none (4). Scenarios still needing a player client, AI or other setups are listed in `KNOWN_ISSUES.md`.

## 1.8.0 — Forge 1.20.1

### Coordinate commands for arenas, datapacks and the console

- **New `/locks` command tree** (permission level 2; operators, the console, command blocks and datapack functions; no player needed): `relock <pos> [keep|reroll]`, `unlock <pos>`, `query <pos> <exists|locked|unlocked|count>`, `info <pos>`, `area relock|unlock|preview <from> <to>`, and `ensure <pos> <lock_item>`. Positions accept absolute, `~` and `^` coordinates in the source's dimension, so `execute in <dimension> run locks ...` works.
- **Integer results for `execute store result`**: records changed, processed, counted or described. A zero is an ordinary result; errors such as unloaded chunks, positions outside the world, exceeded budgets or bad arguments fail the command, which `execute store success` records as 0. Records are counted by placed-record identity, never by key credential.
- **Loaded chunks only, checked before anything changes.** Commands never load or generate chunks. Every chunk of a region, and every chunk a selected lock occupies, including the far half of a cross-chunk double chest, must be loaded, or the command names the missing chunk and changes nothing. Area commands only touch locks lying wholly inside the inclusive, order-independent region; `area preview` lists the ones crossing the edge. New `[Commands]` budgets: `Max Region Volume` (1,048,576), `Max Region Chunks` (64), `Max Affected Records` (1,024), each with a hard ceiling.
- **`relock` keeps everything but the state**: the record, key credential, tier, pin count, owner and enchantments. `reroll` also gives the lock a new server-side combination from server entropy, never derived from public ids; one-pin locks keep their only combination. A redundant relock makes no sound and dirties no chunk.
- **`ensure`** relocks an existing lock (which always wins), or creates one plain lock of a validated lock item on a single chest, a verified double chest, a barrel or a door leaf. It refuses partial overlaps, unloaded footprints and non-lockable blocks. A created lock has a new key credential: no command can restore a deleted lock's identity.
- **Resets take effect on players mid-use.** Every explicit relock or unlock ends all picking sessions on that lock for every player, through a per-record session revision checked before every pin and before the final unlock, so a late packet cannot finish an old session, charge pick wear or reopen the lock. Newly locking a chest, double chest or barrel closes the screens of everyone viewing it, returning their cursor stack through the normal close.
- **Example datapack** in `examples/arena_reset_datapack/` (pack format 15) with setup, reset, `ensure` recovery, one-shot and recurring scheduling, and a chunk-ticket helper. Full guide: `docs/ADMINISTRATION.md`.

### Enchantment controls

- **`Enable Locks Enchantments`** master switch. An enchantment is enabled only when the master and its own existing `Enable ...` switch are both on. A disabled enchantment enters no random pool, has no effect on any existing item (including the "every lock shocks" option for Shocking), and cannot be added or raised at an anvil, including in creative mode and book-on-book merges. Repairing and renaming still work, NBT and registry entries are kept, and re-enabling restores everything. Items show a short "Disabled on this server" tooltip line, hidden from the HUD with `Hide HUD Enchantments`.
- **Every effect now reads one policy** (`EnchantmentPolicy`). No code path reads an `Enable ...` switch directly any more.
- **Acquisition frequency, separate from strength**, under `[Enchantments.Acquisition]`: per source (`enchanting_table`, `random_loot`, `villager_books`, `wandering_trader_locks`, `generated_locks`) an `Enabled` switch and an `Appearance Multiplier`, plus an `Acquisition Weight Multipliers` entry per enchantment (0 to 100; 0 excludes it from random acquisition only). Weighted sources keep vanilla's rarity weights as the baseline and uniform sources an equal baseline. Excluded candidates are removed before selection instead of being stripped afterwards, and other enchantments keep their relative odds. At the defaults every source behaves as before.
- **Wandering-trader lock offers** have a new `Lock Enchant Chance` (default 1.0). A lock that ends up unenchanted is sold at its base price instead of carrying the enchantment surcharge; currency, uses and XP are unchanged.
- **Generated locks** apply the existing `Generation Enchant Chance` once through one shared helper. The duplicated enchant-then-strip blocks are gone.
- The policy is rebuilt atomically on server-config load and reload, reaches clients through Forge's normal server-config sync (presentation only), ends picking sessions when an enchantment is switched on or off, and resets to defaults when the world closes.

### Generated barrels and doors

- **Barrels** in newly generated structures receive locks by default (`Generate Barrel Locks = true`), with the same loot-value tiers as chests, their own optional chance override and a loot-table requirement (on by default). Supported: `BarrelBlock` in all six facings, plus the new `#locks:barrel_targets` tag for modded barrels with a loot-container block entity.
- **Doors** in generated structures can receive locks; **off by default** (`Generate Door Locks = false`), at 10% per leaf with a wood/copper/iron pool when enabled. Each leaf gets one record covering both halves, open or powered doors are closed and unpowered as they are locked, and discovery reads only chunks touched by qualifying structure pieces, using the pieces' real bounding boxes. Allow/deny lists accept ids, `*` prefixes and `#structure_tags`.
- **New exclusions:** a dimension denylist, a container loot-table denylist and the `#locks:generation_blacklist` block tag. All of these affect future generation only; existing worlds are never rescanned or relocked.
- Generation is shared by world generation and structure respawns, and every skipped candidate has a recorded reason (see `Generation Diagnostics` below). List parsing is hardened: item ids, lock types, weights, aligned lists, thresholds and weight overflow are validated with one diagnostic per bad value, and a reload that would empty a configured pool keeps the last valid one. Locks still queued on a chunk that is not finished generating are saved with it and restored on load.
- The `locks:lock_chests` feature and `locks:chest` placement ids are unchanged; doors use a new `locks:lock_doors` feature at the same late step.

### Modded structure locks

- **Fixed: Apotheosis and other modded loot tables were valued at zero, so their chests never got a lock.** The loot estimator matched entry types with their namespace stripped and counted every entry it did not recognise as worth nothing, and with loot-scaled tiers (the default) a value of zero means no lock. Placebo's `placebo:stack_entry`, which every Apotheosis chest table uses, is now priced (its own `min`/`max` set the count), and entry types that still have no price, such as `apotheosis:random_gem`, count as *unpriced*, never as empty. With Apotheosis 7.4.8 the five chest tables now value 17.7 to 29.2, so their chests get at least a steel lock, and at least gold for the two partly priced tables.
- **Unknown loot follows a policy instead of vanishing.** The new `Unknown Loot Table Policy` defaults to `WEIGHTED_RANDOM_LOCK`, a lock from the weighted `Generated Locks` pool; `SKIP_UNKNOWN` and `USE_CONFIGURED_TIER` (with `Unknown Loot Default Tier`) are the alternatives. A partly priced table never gets a weaker lock than the tier its priced part already reaches. Fully understood tables keep the "below the lowest threshold, no lock" rule.
- **Estimates follow vanilla's draw rules.** Entry types are matched on their full id (a missing namespace means `minecraft`, so `othermod:item` is not a vanilla item entry). Group and sequence children join the weighted draw, alternatives take the first child that applies, number providers without a type are uniform, and random-chance conditions scale their entries. `quality` and `bonus_rolls` scale with luck and do not count, since an unopened chest is valued at a luck of 0. Values are bounded; cycles, missing references and malformed entries are reported, never fatal.
- **Override lists** in `[Loot-Scaled Locks]`: `Loot Table Value Overrides` (`apotheosis:chests/tome_tower=45.0`) replaces a table's estimate, and `Loot Entry Type Values` (`apotheosis:random_gem=6.0`) prices an entry type. Both reload with the config file.
- **Loot files are read once per data load**, by a reload listener, into immutable snapshots. Valuation no longer opens resources on world-generation threads (including C2ME's) or while `/reload` swaps the resource manager. With loot scaling on, a container whose loot table is not loaded on the server, so it would open empty, gets no lock.
- **A one-time pass over every newly generated chunk** catches containers the world-generation feature cannot see: loot chests a feature places into a neighbouring chunk after that chunk's own pass (vanilla dungeons and Apotheosis's do this), and block entities still stored as pending data. In test worlds it locked 3 of 26 generated locks without Apotheosis and 11 of 90 with it. It runs on the server thread after the chunk loads, applies the same rules, and only ever looks at chunks generated now; chunks read back from disk are never scanned. A chunk that unloads before its pass runs resumes it on its next load.
- **A double chest across a chunk border still gets exactly one lock.** When the far half's chunk is not loaded yet, the decision is saved on the chunk and committed once both are loaded, after checking that the chest is unchanged and still unopened.
- **Chance and tier are deterministic per container**, from the world seed, dimension and position, so the world-generation feature and the new-chunk pass always reach the same decision and nothing is rerolled. Lock combinations and key credentials still come from server entropy.
- **New `[Generated Containers]` section** in `locks-common.toml`: `Enable Generated Container Locks` (master switch), `Include Prefilled Containers` (structure chests that ship with items but no loot table; trusted only in freshly generated chunks, tier from the stored items), `Enable Modded Container Adapters`, `Include Lootr Containers` (**off**: Lootr containers are now opt-in), `Generated Container Block Allowlist` / `Denylist`, `Unknown Loot Table Policy`, `Unknown Loot Default Tier` and `Generation Diagnostics` (`OFF` by default, `SUMMARY`, `DEBUG`). Also new: `Generate Trapped Chest Locks` under `[Generation Targets.Chests]`, and `Container Loot Table Allowlist` beside the existing denylist. A generated lock now also needs `Lockable Blocks` / `Lockable Tags` to allow the block and stays within `Max Lockable Volume`.
- **New read-only commands:** `/locks generation inspect <pos>` (what generation sees at a block and what the new-chunk pass would decide), `/locks generation stats [dimension]` (decision counts by reason since the server started) and `/locks generation explain-loot <loot_table>` (how a table is valued, including entry types without a price).
- **Integration API** for other mods, as optional soft hooks: `LocksGeneratedContainers.registerPlacedRegion(level, box, reason)` for structures placed into chunks that already exist, and `registerAdapter(...)` for their own container types. Respawning Structures respawns now go through the same service.
- Existing worlds are unchanged: only chunks generated from now on are affected.

### Records, doors and compatibility

- Lock records carry an optional **origin** (`player`, `worldgen`, `command`, `structure_template`, or none for older saves, shown as `legacy_unknown`). It is kept through saving and Carry On moves, and locks placed from a structure template are marked `structure_template`.
- **Respawning Structures:** the respawn hook no longer deletes every lock in the structure's bounds. Generated and template locks on unchanged targets are relocked with fresh combinations, replaced targets lose only their generated record (no item drop) and are regenerated by the normal rules, unknown-origin locks are only relocked, and player, command and boundary-crossing locks are left alone. Checked against the mod's forge1.20.1 source (4.4).
- **Lootr:** double-chest handling now depends on the actual block (Lootr containers are single targets) instead of whether Lootr is installed.
- **Doors and redstone:** locking clears a door's POWERED flag along with closing it, and unlocking lets doors, trapdoors and fence gates react to their current redstone. A powered door no longer stays stuck shut after unlocking.
- **Zombies can no longer break locked doors** while `Protect Lockables` is on. Unprotected doors are unaffected.
- **Container protection:** chest-style screens become invalid the moment their inventory is locked against the viewer, so in-flight slot clicks are refused. Locking a container revokes item handlers other mods cached while it was unlocked.
- **Fixed: the Carry On integration was always off.** Since 1.7.5 the adapter check loaded a mixin class, which the mixin system refuses, so it always reported the adapter missing. It now looks the class file up instead.
- Fixed: a lock's stack open/closed flag is now updated before observers persist and sync the state change.
- Network protocol unchanged (`4`). New save data is optional and ignored by older builds.

### Build and validation

- The release build with `-PrequireCarryOn=true` passes with **241 tests** (96 from 1.7.5, 145 new), covering region math, result counting, session revisions, rerolls, enchantment enablement and weighting, anvil rules, generation eligibility, list validation and origin serialization, plus loot valuation against trimmed copies of the five Apotheosis 1.20 chest tables, Placebo stack entries, tier selection for unpriced loot, deterministic rolls, chest geometry and the saved data for decisions that wait on a neighbouring chunk.
- The generated-container work was also exercised on a development dedicated server, without and with Apotheosis 7.4.8 (Placebo 8.6.3, Apothic Attributes 1.3.7, Patchouli 85): new-chunk locking with the world-generation feature on and switched off, vanilla structures, all five Apotheosis tables, loot left unrolled until a lock is opened, untouched chunks read back from disk, live config reloads, and a restart. Scenarios that still need a player client, Lootr, Respawning Structures or C2ME are listed as not yet run in `KNOWN_ISSUES.md`.
- A development dedicated server exercised the commands from the console, RCON, a command block, the example datapack and a scheduled function, across dimensions, chunk-border and unloaded-chunk cases, and through a save and restart. It also checked barrel and door generation, redstone on iron doors, hopper access, live config reloads and the loot, librarian and wandering-trader enchantment settings. Scenarios needing a player client, other optional mods or C2ME are listed as not yet run in `KNOWN_ISSUES.md`.

## 1.7.5 — Forge 1.20.1

### Lock combinations no longer follow public lock IDs

- **New combinations are generated independently of the lock's public ID.** Previously, a client could reproduce the pin order from the ID already included in lock synchronization. Clients now receive only the ID, pin count and locked state; their lock objects contain no combination.
- **Existing ID-derived combinations migrate once when loaded.** A secret salt stored in the overworld's `locks_lockables.dat` supplies the replacement sequence consistently across dimensions and duplicate saved records. The `ComboVersion` marker prevents the migration from running again after saving.
- Valid saved combinations that differ from the old ID-derived sequence, including previously reshuffled combinations, are preserved. **Keys, key rings, ownership and open/locked state retain their existing associations.** A previously learned ID-derived pin order may change on upgrade.
- Saved combinations are checked for valid pin ranges, duplicates and supported lengths. Malformed combinations are regenerated, and decoded pin counts are bounded to 1–20. Combination arrays are copied when restored or serialized so another object cannot modify a lock's secret through a shared array.
- Lock and key credentials now require an integer `Id` tag. A mistyped string, list or compound can no longer silently become credential zero and match other malformed stacks.

### Picking sessions and multiplayer

- Pin requests and replies now include the menu ID and request sequence; replies also carry the server's progress and completion state. Duplicate requests replay the previous result without advancing another pin or applying additional wear, and older requests are ignored.
- The screen allows one outstanding request at a time and checks the result sequence before animating a pin. A response timeout releases the pending request so missing feedback does not permanently block further input.
- Sessions now verify the original dimension and the current lock record. Removing or replacing the target, or changing dimension, invalidates the attempt instead of allowing it to modify a stale lock object.
- **The final correct pin unlocks the lock immediately on the server.** Closing the screen no longer performs the unlock, eliminating the race between completion, menu closure and target removal.
- All six packet types have explicit client/server directions, and client result handling is isolated from dedicated-server packet loading.
- **Forge's network protocol changes from `3` to `4`. Update both client and server to 1.7.5.** Older protocol-3 builds cannot connect to this release.

### Crafting, structures and Carry On

- **Copper mechanisms remain craftable without another mod supplying copper nuggets.** When `forge:nuggets/copper` is empty, the recipe uses three springs and four copper ingots. When nuggets are available, the existing three-spring, three-nugget, three-ingot recipe applies.
- Structure templates copy their lock state and item stacks. Each placement receives an independent combination, while the existing option to preserve or randomize key credentials still applies.
- Carry On restoration retains lock records rejected by the world handler, together with their original position, instead of deleting them after a failed placement. Only successfully restored records leave the carried block's saved payload.
- Carry On compatibility now tracks whether the adapter was compiled into the JAR and logs when the installed mod has no adapter available in this build.

### Client fixes

- Fixed idle locks producing a non-finite rotation when their swing duration was zero. Swing progress is now bounded and idle locks remain still.
- Guarded HUD tooltip rendering when the targeted lock loses its block between render passes.
- Queued screen and item-model property registration onto the main thread during client setup.

### Build and validation

- Added `-PrequireCarryOn=true` to make release builds fail if `libs/carryon-forge-1.20.1-2.1.2.7.jar` is missing, preventing accidental omission of the optional adapter.
- The Forge 1.20.1 release build passed with **96 tests**, including combination generation/migration, saved-lock round trips, session policy, Carry On payload retention and swing calculations. The compiled Carry On adapter is included in `build/libs/locks_reforged-1.7.5.jar`; these tests do not establish an in-game Carry On round trip.

## 1.7.4

### Lock picks stack again, and only one pick in the stack wears down

- **Lock picks stack to 64 once more.** 1.7.3 gave every pick tier real durability, and Minecraft makes a durable item unstackable as a matter of course — so picks silently dropped to a stack size of one, crafting yields halved, and trades halved with them. All of that is undone: fresh picks merge into ordinary stacks again, the copper, gold, iron, steel and diamond recipes are back to **2** per craft, and the villager and wandering-trader pick trades sell 2 again at the same emerald price. Loot tables were never changed and still roll 2–4.
- **Durability works exactly as it did in 1.7.3, and lands on exactly one pick.** Minecraft stores damage on the stack rather than on the individual items in it, so a damaged stack of 64 would show every pick as worn and hand you 64 damaged picks the moment you split it. Instead, the first wrong pin that actually costs durability splits the stack for you: the single pick you are working with stays in your hand carrying the damage, and the untouched remainder goes straight back into your inventory. Break that pick and only one item leaves the stack — the next pristine pick is already in your hand and the attempt continues as before.
- **A worn pick will not merge back into a fresh stack.** That is the point rather than an oversight: it is what keeps the lost durability on the one pick that earned it. Repair it at an anvil or with Mending and it stacks normally again.
- If every inventory slot is full when the split happens, the remainder drops at your feet rather than disappearing.
- Creative mode and Unbreaking are respected. If a wrong pin ends up costing no durability at all, the stack is left whole instead of being split for nothing.
- Worlds saved under 1.7.2 or earlier load unchanged, and a stack of picks carried over from them stays a valid stack that wears down one pick at a time.

### Anvils will not enchant a whole stack

- **An enchanted book applied to a stack of picks is now refused.** An anvil copies its left-hand input in full, count and all, so a single book would otherwise have enchanted all 64 picks at once for a flat 40 levels. The result slot now stays empty for any pick stack larger than one. A single pick enchants, repairs and renames exactly as before, and the enchanting table was already limited to single picks.

### Internal

- `LockPickItem#getMaxStackSize(ItemStack)` restores the maximum of 64 through Forge's stack-sensitive item hook, overriding the 1 that `Item.Properties#durability` bakes into the item. Vanilla's own `ItemStack#isStackable` already refuses to merge a damaged stack, and that is what keeps a worn pick separate.
- The split lives in `LockPickItem#damagePick`, which applies wear to a singleton copy and reports whether that pick broke. `LockPickingContainer#wearPick` now takes the break verdict from that return value instead of inferring it from an empty held stack, which was only correct while picks stacked to one.
- New `LockPickItem#isBookEnchantable` override, which Forge consults inside `AnvilMenu#createResult`.

## 1.7.3

### Lock picks now use durability instead of a random break chance

- **A lock pick no longer vanishes on a coin flip.** Every wrong pin used to roll against the pick's strength and, on a losing roll, destroy the whole item — a fresh wood pick was gone on 80% of far misses, sometimes on the very first guess, with nothing to show for it. A wrong pin now costs the pick a fixed amount of durability, and the pick breaks only when that durability reaches zero. The durability bar tells you exactly how many mistakes you have left.
- **The lock decides the cost.** Each lock tier carries a new `pick_wear` stat — the durability one wrong pin takes off whatever pick you are holding. Wood costs 1, iron 3, steel 6, diamond 12, netherite 24. Picking a netherite lock chews through a pick twenty-four times faster than picking a wood one, so lock tier is now a real economic defence and not just a longer combination.
- **Every pick tier has durability**, not just netherite: wood 32, gold 40, copper 48, iron 96, steel 192, diamond 384, netherite 768. The ladder is tuned so a pick gets roughly **32 wrong pins against a lock of its own tier**. Take a wood pick to a netherite lock and a single mistake ends it; take a netherite pick to a wood lock and it will outlast your patience.
- A guess that is off by exactly one pin still costs about a third as much, replacing the old 0.33 break-chance multiplier — and never rounds down to nothing.
- **Pick strength no longer affects breakage at all.** It now does one job: deciding which locks a pick may attempt in the first place (the Complexity gate). Raising `Lockpick Strength` in the config no longer makes a pick harder to break; set `durability` in `config/locks/lockpick_types/` for that.

### Enchantments carried over to the durability model

- **Sturdy** (on the lock) now makes each wrong pin cost +50% durability per level, replacing its old divisor on pick strength. Tunable as `Sturdy Wear Per Level`.
- **Finesse** (on the pick) now removes 15% of the durability cost per level. A wrong pin always costs at least 1 durability, so no combination of levels and config values can make picking free — the durability-era successor to the old "never fully unbreakable" clamp.
- **Last Catch** now has its ~20% chance to cancel the durability cost of a wrong pin entirely. It is the only die roll left anywhere in the break path, and it can only ever *save* durability: a pick still dies exactly when its pool hits zero and never before.
- `Finesse Strength Per Level` has been replaced by **`Finesse Wear Reduction Per Level`** (same 0.15 default). The old key described a break-roll bonus that no longer exists; it will simply sit unused in an existing config file.
- Added **`Near Miss Wear Multiplier`** (default 0.33), which was a hardcoded constant before.
- **Shocking's pick-break trigger now fires far less often**, because a pick only breaks when its durability runs out. Turn on `Shocking Triggers On Wrong Pin` for something closer to the old frequency.

### Consequences worth knowing before you update

- **Lock picks stack to one now.** Durability makes them proper tools, which in Minecraft means a stack size of one. Crafting recipes for the copper, gold, iron, steel and diamond picks now yield **1** instead of 2, and villager and wandering-trader pick trades sell 1 per trade instead of 2 at the same emerald price. Loot tables are unchanged — chests that roll several picks now hand them over as separate single items.
- Existing worlds holding a stack of several picks will load fine; the stack clamps to one as it is moved.
- **Picks can be repaired and enchanted like tools.** Mending works on every tier, and Unbreaking applied at an anvil genuinely reduces wear. Anvil repair with a material ingot is still netherite-only.
- A pick registered with `"durability": 0` is deliberately unbreakable and stays stackable — the escape hatch for pack authors who want the pre-1.7.0 "picks never break" feel. Third-party items in the `locks:lock_picks` tag that are not damageable are now unbreakable rather than consumed.
- Pick **durability** cannot be changed by a datapack stat override or by the TOML config: it is baked into the item at registration, before either is read. A datapack that tries logs a warning. Use `config/locks/lockpick_types/<name>.json`, which is read before registration.
- **The network protocol is unchanged at `3`.** A worn-but-alive pick is already indistinguishable on the wire from any other wrong pin, so 1.7.3 clients and servers talk to 1.7.2 ones at the protocol level — but the gameplay differs, so update both sides anyway.

### Configuration

- New per-lock **`Pick Wear`** entries under `[Lock Stats]` in `locks-common.toml`, and a new `pick_wear` field in lock JSON definitions and datapack lock stat overrides.
- New `durability` field in lock pick JSON definitions.
- New `Sturdy Wear Per Level` and `Near Miss Wear Multiplier` under `[Enchantments.Lock Pick]` in `locks-server.toml`.

### Internal

- The wear arithmetic lives in a new `common/container/LockPickWearPolicy`, a pure static class in the same style as `LockPickingPolicy`, covered by 10 unit tests (71 in the suite). `LockPickingContainer#tryBreakPick` became `#wearPick` and `LockPickingPolicy#shouldRollPickBreak` became `#shouldWearPick`.
- Whether a pick actually broke is read off the ItemStack after the damage lands rather than predicted, so Unbreaking eating a hit and creative mode ignoring one both give the right answer.
- `LockPickItem#getOrSetStrength` was replaced by a read-only `#getStrength`. The old version wrote NBT on every read, which meant a pick that had merely been looked at stopped stacking with a fresh one and every caller had to guarantee it never saw an empty stack.

## 1.7.2

### Awareness locks no longer shut their own owner out

- **Fixed an Awareness lock making its block permanently unusable for the player who placed it.** Every branch that recognised the owner also cancelled the interaction, so the click that opened the lock never reached the chest, and the next click silently re-locked it. Unlock, re-lock, unlock, re-lock — the chest never opened, and because the re-lock ran first the lock could not be taken off either. Reported as *"I could open the lock but not open the chest or remove the lock"*.
- **An Awareness lock now simply does not apply to its owner.** An ordinary right-click opens the chest or door and leaves the lock completely alone, so it stays shut to everyone else — the block is never left open behind you. Sneak + right-click with an empty hand is the gesture that acts on the lock: it opens a locked one, and once open the usual sneak-with-an-empty-hand gesture takes it off. Put the lock back on to re-lock it.
- Owners can now also break their own Awareness-locked block in survival, which the old behaviour made impossible because the lock was never open.
- The transparency applies only to the owner's own interactions. Hoppers, pistons, explosions, redstone and door-opening AI still see the lock as locked, so an Awareness door keeps villagers out **even for its owner** — better than leaving it unlocked would have been.
- Fixed a second latent flip-flop in the same code: the unlock loop toggled each lock individually, so where two of your own locks overlapped and one was already open, opening the other *closed* that one.
- Fixed a worn Curios key ring swallowing the sneak-with-an-empty-hand gesture, which stopped an unlocked lock from being removed in the same way.

### Locked doors now stop villagers and other door-opening AI
- **Fixed villagers walking straight through a locked door.** Lock enforcement ran on the player interaction event and on redstone, but mob AI does not simulate a right-click — it drives the door through Minecraft's own entity-facing door API, which nothing guarded. Locks now guard that method directly, so vanilla villagers, other door-opening mobs, raiders, and modded AI that operates a vanilla or subclassed `DoorBlock` are all covered by the same "is this locked" check every other protection already used.
  - Closing a locked door is still allowed — only opening is refused. Nothing is done beyond refusing: no sound, no game event, no interference with pathing or AI memory, because AI retries constantly and any feedback there would be spam.
  - **Re-locking an open door now closes it**, so a door can no longer stand physically open while its lock reports locked. Placing a lock on an already-open door closes it too. Every unlock and re-lock path — matching key, key ring, Curios ring, Master Key, Awareness owner, Auto-Pick, and a completed minigame — now runs through one helper that owns this rule.
  - *Boundary:* this covers doors that go through the vanilla door API. A modded "door" that does not extend `DoorBlock`, or that writes its open state directly, needs its own compatibility hook. Trapdoors and fence gates were checked and need nothing: neither has an entity-facing open method in 1.20.1, so their only openers are players and redstone, both already covered. Zombies *breaking* a door is a separate, pre-existing gap — break protection hangs off a player-only event.

### Optional itemless lock picking
- Added the server option **Allow Itemless Lock Picking** (default: **off**). When enabled, right-clicking a locked block with an empty main hand plays the normal pin minigame with no lock pick at all.
- Itemless attempts never consume, damage, move or create an item, never roll Auto-Pick, and are never blocked by Complexity — so loot can never end up permanently gated behind a pick you do not have. A wrong pin instead drops every solved pin, keeping a real failure cost. The pick-break shock never fires (nothing broke); the opt-in wrong-pin shock still can.
- Only a genuinely empty main hand qualifies. An arbitrary held item is never treated as a virtual pick, and a matching key, key ring, Curios ring or Awareness ownership still takes precedence — an empty hand never forces you into the minigame when you could simply open the lock.
- **Physical lock picks are unchanged**: tiers, strength, durability, breakage, replacement-pick selection, Auto-Pick probability, and Finesse, Attunement, Grounded, Quiet Hand, Last Catch and Sturdy all behave exactly as in 1.7.1.
- The server decides the mode when the screen opens and tells the client only so it can draw the right tool; the client can never claim a session is itemless. Every pin the client sends is re-validated server-side against lock state, mode, config, reach and hand contents.
- **Multiplayer note:** the network protocol moved from `2` to `3` because the lock-picking screen's payload changed. A 1.7.1 client cannot join a 1.7.2 server, or the reverse — the connection is refused cleanly at the handshake rather than misbehaving later. Update both sides together.

### Clearer and easier key pairing
- **Fixed a lock crafted or taken straight from the creative menu into a crafting grid refusing to pair.** Locks and keys are assigned their ID during an inventory tick, so one that never sat in a player's inventory had none yet — and the recipe required an ID to already be there. Locks and keys are now stamped the moment they are crafted, and the recipe assigns one server-side if it is still missing, so pairing works on the first try.
- **The recipe no longer accepts just any item carrying an `Id` NBT field.** It now recognises the source by item type and by the `locks:locks` / `locks:keys` tags, and explicitly rejects the Master Key, the Key Ring, and lock picks. An unrelated mod's item that happens to use a tag named `Id` can no longer cut a key.
- Added **Key Blank tooltips** and an in-world hint: right-clicking a placed lock with a blank now explains the pre-placement workflow instead of the generic "this block is locked" message. It reads nothing from the lock and changes nothing.
- Added full pairing instructions to the README and the mod description. Keys are paired from an **unplaced** lock; a blank key still cannot copy a lock that is already placed — that restriction is the point of the mod, not an oversight.
- Note for anyone who read the old notes: pairing in the 2×2 inventory grid already worked in 1.7.1. The recipe's grid-size rule was dead code that nothing consulted, and it has been corrected to say what it means, but that was never the failure people were hitting.

### Hardening
- **Lock-picking sessions now end when you walk away.** The screen previously stayed usable from any distance, through walls; it now closes beyond normal container reach (8 blocks) and in spectator mode. This applies to physical picking as well as itemless — an intentional change to 1.7.1 behavior, and the only one in this release.
- Fixed a lock-picking packet arriving with no Locks screen open throwing an `UnsupportedOperationException` on the server. Menu identity is now checked with `instanceof` rather than by asking for a menu type that a plain inventory does not have.
- Fixed scanning a key ring writing a random lock ID into `ItemStack.EMPTY`'s shared tag, which leaked NBT visible to other mods.

### Build
- Deleted two dead files from the project root: a byte-identical copy of `locks.mixins.json` that the build never packaged, and a stray `curios.mixins.json` belonging to Curios itself for classes this project does not contain. The project root is not a resource root, so neither was ever read — keeping them synchronized only invited drift. `src/main/resources/locks.mixins.json` is the only manifest that ships.
- Added 28 pure-logic unit tests covering picking-mode selection, session validity, pin outcomes, the mode wire codec, the key-pairing slot rules, and lock-state idempotence. `./gradlew test` now runs 53.

## 1.7.1

### Native steel fallback — self-sufficient steel that defers to a modpack's own steel economy
- **Fixed the reported "empty tag: forge:ingots/steel" crafting failure.** The mod shipped full steel *content* (steel lock, lock pick, and mechanism items, models, textures, lang, creative tab) but never provided the steel *material*, so in a vanilla-only pack every steel recipe showed an uncraftable empty-tag ingredient.
- Added **Steel Ingot** (`locks:steel_ingot`), **Steel Nugget** (`locks:steel_nugget`), **Steel Ore** (`locks:steel_ore`) and **Deepslate Steel Ore** (`locks:deepslate_steel_ore`) with models, textures, blockstates, loot tables, translations, and creative-tab entries. They populate the standard `forge:ingots/steel`, `forge:nuggets/steel`, `forge:ores/steel` tags (plus the `forge:ingots` / `forge:nuggets` / `forge:ores` umbrellas and `minecraft:mineable/pickaxe` + `needs_iron_tool`), so steel is fully craftable in a locks-only install **and** any external steel mod (Create, Immersive Engineering, Mekanism, Thermal, …) merges into the same tags automatically.
- **Prefers a modpack's own steel.** A single detection policy (`common/steel/NativeSteelPolicy`) inspects the members of the Forge steel tags — **ignoring Locks' own entries** so its own ingot never masks the check — and, per material form, only enables Locks' native version when no *foreign* mod already provides it. Each form falls back independently: an external mod that ships steel ingots but no nuggets still gets Locks' nugget as a missing-form fallback. When a complete external provider supplies ore + ingot + nugget, all native acquisition (recipes, ore generation) and the redundant creative-tab entries are suppressed.
- **Native ore generation** is conservative Overworld-only (uncommon veins, gated to `#minecraft:is_overworld`, no Nether/End) and only runs when no foreign steel ore exists and the native ingot is active — via a custom placement modifier that reads a cached, thread-safe policy snapshot, so it never double-generates against an existing steel economy. Steel ore drops itself (Silk-Touch-safe) and smelts/blasts to a steel ingot.
- **Registry safety.** The native blocks and items are **always registered under stable IDs** regardless of mode or installed mods — "disabled" only removes *acquisition* (no ore gen, no native-producing recipes, omitted from the creative tab, never a hardcoded ingredient). Existing worlds keep their placed `locks:steel_ore` and existing steel stacks; nothing is unregistered or remapped away.
- **New `Steel Material Mode` server config** (`AUTO` / `FORCE_NATIVE` / `EXTERNAL_ONLY`) overrides the automatic behavior — force native steel even alongside another mod, or disable native acquisition entirely. Server-authoritative; changing it may need a `/reload` (recipes) and world reload (ore generation).
- **Custom recipe condition** (`locks:steel`) replaces the naïve `forge:tag_empty` check, which was insufficient once Locks populates the tag itself. Recipes that *produce* native steel load only when that form's native fallback is active; steel locks/mechanisms/picks stay tag-based and accept any foreign tagged steel.
- **Fixed a copy/paste bug:** `steel_lock_pick.json` produced `iron_lock_pick` instead of `steel_lock_pick`. The steel lock pick now yields the steel pick.
- **Fixed hidden upper-tier breakage.** `gold_lock` and `diamond_lock` require `steel_lock_mechanism`; if steel is ever entirely absent, an iron-mechanism fallback recipe activates instead so gold/diamond/netherite stay craftable.
- **Diagnostics:** on server data load, a single concise summary logs the selected mode, any detected foreign ingot/nugget/ore IDs, and which native fallbacks are active. `EXTERNAL_ONLY` with empty steel tags logs a warning naming the missing forms instead of crashing.

## 1.7.0

### Lock pick enchantments — counterplay for the picker
- Added five **lock-pick-side** enchantments in a new `LOCK_PICK` enchantment category, complementing the existing seven lock-side enchantments. Design spine: locks define resistance, lock picks define technique. Each is config-gated (enable toggle + tunable values under the `Enchantments` section) and, when disabled, restores the exact prior behavior.
  - **Finesse** (RARE, max III) — reduces the chance a pick breaks after a wrong pin by boosting effective pick strength in the break roll only (+15%/level by default). Never affects Complexity/`canPick`; keeps at least a 5% break chance so a pick can never become unbreakable through Finesse alone.
  - **Attunement** (VERY_RARE, max II) — increases effective pick strength against Complex locks inside `canPick` only (+0.10/level), letting a lower-tier pick cross a Complexity threshold.
  - **Grounded** (RARE, max III) — reduces Shocking-lock damage while a pick is held in either hand (−20%/level, taking the higher level across both hands), floored at 0.
  - **Quiet Hand** (UNCOMMON, max I) — lowers the wrong-pin sound volume (1.0 → 0.25 by default); the correct-pin sound is unchanged.
  - **Last Catch** (VERY_RARE, max I) — a 20% chance to cancel a break that would otherwise occur. **Mutually incompatible with Finesse** (enforced in both classes).
- **Data-driven enchantability.** Lock picks are now enchantable at the enchanting table, with per-pick enchantability read from a new optional `enchantment_value` field in `data/locks/lockpick_types/*.json` (wood 5, copper 7, iron 10, steel 12, gold 22, diamond 10, netherite 15). The old hardcoded netherite-only enchantability constant is retired in favor of this field; picks with no entry default to 0 (not table-enchantable) and are unaffected.
- **Config:** new enable toggles (`Enable Finesse/Attunement/Grounded/Quiet Hand/Last Catch`) and a `[Enchantments.Lock Pick]` tuning subsection (`Finesse Strength Per Level`, `Attunement Strength Per Level`, `Grounded Reduction Per Level`, `Last Catch Save Chance`, `Quiet Hand Volume`). Also fixed a misleading `Enable Sturdy` comment to describe what Sturdy actually does (reduces effective pick strength).

## 1.6.5

### Carry On compatibility — locks travel with carried blocks
- Added optional, server-authoritative compatibility with [Carry On](https://www.curseforge.com/minecraft/mc-mods/carry-on). Because a Locks Reforged lock is a spatial `Lockable` (bounding box + `Lock` + transform + lock item + id) held in per-chunk `LockableStorage`, **not** data on the chest block entity, Carry On — which only copies block state + block-entity NBT — was blind to it. Two concrete failures resulted: with `Protect Lockables` **off**, Carry On removed the block but left the `Lockable` behind (a floating "ghost" lock at the old spot and an unlocked chest at the new one); with it **on**, Carry On gates pickup on a `BlockEvent.BreakEvent` that Locks already cancels for protected locked blocks, so *no* locked container could be carried, even by its owner.
- Now the existing lock is **moved** with the block (never re-created): id, `Lock` combo, locked/open state, enchantments, Awareness owner, and key / key ring / master key compatibility are all preserved, and the restored lock renders, blocks interaction, supports lockpicking, and persists across chunk reload and server restart. Transfer rides inside the block entity's Forge persistent data — which Carry On already serializes into its carried `"tile"` NBT and restores on placement — so no second storage system is introduced; the canonical store stays `LockableStorage` + `LockableHandler`, updated through the existing `remove(id)` / `add(lockable)` fan-out (all touched chunks marked unsaved, add/remove packets sent).
- Implemented as three thin mixins into Carry On (`PickupHandler`, `CarryOnData`, `PlacementHandler`) delegating to a new `common/compat/CarryOnCompat` + `CarriedLockTransfer`. Both normal placement (`tryPlaceBlock`) and forced placement on death/drop (`placeCarried`) restore the lock. Locks' `onBlockBreak` now yields to an authorized carry via a thread-scoped marker instead of vetoing it.
- **Authorization:** carrying an *unlocked* lockable is always allowed (it simply moves so it can't ghost). For *locked* blocks, the new `Require Authorization To Carry Locked Blocks` option (default **off** — anyone can carry, the lock just travels) can be enabled to require a matching key, key ring, master key (anywhere in the inventory, since Carry On needs empty hands), Awareness ownership, or creative — so Carry On can't be used to bypass a lock.
- **Safety:** a lock spanning more than the single carried block (e.g. a locked double chest) is denied pickup rather than corrupted (`Deny Partial Multi Block Lock Pickup`, default on). A lockable on a block with no block entity (only reachable via Carry On's `pickupAllBlocks`) is denied, since there is nowhere durable to carry the lock.
- **Config:** new `[Compatibility.CarryOn]` server-config section — `Enable Carry On Compatibility`, `Allow Carrying Locked Blocks`, `Require Authorization To Carry Locked Blocks`, `Deny Partial Multi Block Lock Pickup`, `Log Carry On Lock Transfers`.
- **Async-chunk safe:** restore validates target chunks are loaded and reuses the main-thread `handler.add`; no new blocking chunk fetches (consistent with the 1.6.x C2ME work).

### Build
- The Carry On compat is compiled only when `libs/carryon-forge-1.20.1-2.1.2.7.jar` is present (vendored + gitignored, like the Respawning Structures jar). Its mixins need the target classes on the compile classpath, so when the jar is absent the build automatically excludes the compat sources, its mixin config, and all extra mixin wiring — the mod still builds normally, just without Carry On support. A second, plugin-gated mixin config (`locks_carryon.mixins.json`) applies these mixins only when `carryon` is actually installed at runtime.

## 1.6.4

### C2ME / Async Chunk — the world-load HANG (re-entrant blocking chunk fetch)
- Fixed a hard hang (no crash, no exception — the game freezes during initial world generation) under C2ME. The Server thread, while blocked awaiting a spawn chunk, is made by C2ME's `beforeAwaitChunk` redirect to **drain the chunk executor** (`managedBlock`); a chunk-load completion fires `ChunkEvent.Load` **re-entrantly on that same thread**. Our `onChunkLoad` handler ran inline (it was already "on the server thread") and called a **blocking** `Level#getChunk(x, z)` to re-fetch the chunk — which re-parks on the very chunk future the thread is mid-completing. Permanent self-deadlock.
- `onChunkLoad` now uses the live `LevelChunk` the event already provides (the blocking re-fetch was redundant) and keeps only a **non-blocking** `hasChunk` staleness guard. `registerChunkStorage` is a leaf-`mutex` map put with no chunk fetch, so running it inline during the drain is safe.
- Hardened `LocksThreadUtil.runOnServerThread` with a hard contract that deferred work must never perform a blocking chunk fetch, and made the `server == null` branch degrade safely (run inline only on the owning thread, otherwise drop + warn-once) instead of mutating the global handler off-thread.
- Replaced every `hasChunk`-guarded **blocking** `getChunk`/`getChunkAt` in `LockableHandler` (`add`, `addDirect`, `getInChunk`, `markDirty`, `update`) with the non-blocking `getChunkSource().getChunkNow(x, z)`. Behaviour-preserving on the main thread; removes the same latent re-entrant-hang surface (including the path reached by `StructureTemplate#placeInWorld`'s deferred `add`).

### C2ME correctness hardening
- **Border-spanning generated locks no longer silently dropped.** When `LockChestsFeature` adds a lock to a neighbour the worldgen region returns as an already-finished `ImposterProtoChunk`, the lock previously landed in an inherited `ProtoChunk` list that nothing drains. It is now written through to the wrapped `LevelChunk`'s storage and registered with the world handler on the main thread.
- **Per-chunk `LockableStorage` is now thread-safe.** Its fastutil map is written on C2ME worker threads (`deserializeNBT`, the `LevelChunk` drain) and read on the main thread; all mutations and a new `snapshot()` copy are guarded by the storage monitor, giving an explicit happens-before edge (used by `registerChunkStorage` and `ChunkMapMixin`).
- Added a one-time diagnostic warning if `nextId()` allocates off-thread before the persisted counter is bootstrapped (`initIds`), so any future ordering regression is observable; the existing `advanceLastId` backstop still reconciles ids on chunk load.

### Build
- Fixed the recurring **mislabeled jar** bug: `processResources` did not track `mod_version` as an input, so it stayed UP-TO-DATE and baked a stale version into `mods.toml` even as the jar filename updated (e.g. a "1.6.3" jar internally reporting 1.6.2). Added `inputs.property 'mod_version'` so the embedded version always matches the release.

## 1.6.3

### C2ME / Async Chunk — the *remaining* crash (off-thread read of the handler map)
- Fixed an `ArrayIndexOutOfBoundsException` (same `Index -1` signature as the 1.6.2 crash, now on the **read** side) that could still occur under C2ME. `StructureTemplate#fillFromWorld` (our mixin) runs on a C2ME worker thread and was copying the world-global `LockableHandler.lockables` map (`new ArrayList<>(handler.getLoaded().values())`). The 1.6.x fixes serialized all *writes* to that map onto the main thread, but **building a snapshot of a fastutil open-addressing map while the main thread rehashes it still reads a torn backing array** — the copy itself crashes. A plain snapshot does not make a concurrent read safe.
- `LockableHandler` now guards every structural mutation of its map with an internal monitor and exposes `snapshotLoaded()`, a synchronized copy used by `fillFromWorld` (and the Respawning Structures compat). No behavior change on the main thread or without C2ME; we only serialize the rare worker-thread read against main-thread writes.
- Also closed a lower-probability worldgen race: a border-spanning generated lock is appended to **neighbouring** `ProtoChunk` lock lists from `LockChestsFeature` on worldgen worker threads. That list is now synchronized and is drained under its monitor when the chunk converts to a `LevelChunk`.

### Ghost-locked doors — a door could stay blocked with no visible, pickable lock
- Root cause: two stores must mirror each other — the per-chunk `LockableStorage` (read by **door-blocking** via `getInChunk`) and the world-global `LockableHandler` index (read by **rendering** and the **lock-picking minigame**, including the client). When they diverged (e.g. a missed sync under async chunk loading), a door blocked authoritatively while its lock was invisible and could not be picked — and force-loading the chunk didn't help because the chunk was already loaded.
- **Self-healing reconcile at interaction time (server-authoritative).** When a player interacts with a block that has lockables, the server now re-registers that chunk's storage into the world index (idempotent, no extra packets) so every lock that can block a door is the canonical, observed instance — guaranteeing its lock/unlock changes persist and sync. When a lock actually blocks the interaction, the server also pushes it to the interacting player so a desynced or missing client copy re-renders and becomes pickable. A door can no longer be permanently blocked by a lock the player cannot see or pick.
- **Lock-picking no longer dead-ends on a sync race.** The open-screen packet now carries the full lockable instead of just its id, so the client reconstructs it directly instead of failing with "Lockable not found" when its loaded map hasn't caught up. The pin order stays server-authoritative (the network form is lossy on it). The client still prefers its already-loaded instance when present.

### No more resurrected / duplicate locks across chunk reloads
- `LockableHandler.remove` previously skipped chunks of a multi-chunk lockable that were unloaded, leaving a stale copy on disk that `registerChunkStorage` resurrected as canonical on reload (a removed lock reappearing, or a duplicate after a structure respawn). On the server it now force-loads each chunk the lockable spans (they already exist on disk — this loads, it does not generate) and clears the lock from all of them. The client path stays best-effort and never force-loads.

### Respawning Structures — preserved and hardened
- No behavioral change to the respawn re-lock flow; it still runs on the server thread and reuses the exact world-generation rules (`LocksUtil.createChestLockable`). It now benefits directly from the fixes above: the stale-lock clear uses the thread-safe `snapshotLoaded()`, and `remove` clearing every chunk copy means repeated respawns can't accumulate duplicate locks.

### Tests
- Added a JUnit source set (`src/test`) covering the bootstrap-free pure logic: `Cuboid6i` geometry and chunk-span math (including negative coordinates and border spanning), `Lock` combo/locked NBT round-trips plus the seed-regeneration backward-compat path, and `LockableHandler`'s id-counter monotonicity (the guarantee that prevents id-reuse resurrection). Run with `./gradlew test`.

## 1.6.2

### C2ME / Async Chunk — the remaining crash (chunk capability deserialization)
- Fixed a crash (`ArrayIndexOutOfBoundsException: Index -1 out of bounds for length 33` in `LockableStorage.deserializeNBT`, e.g. `Couldn't load chunk [97, -71]`) still present in 1.6.1 under C2ME / async chunk loading. The 1.6.0 fix funneled the `LevelChunk` constructor and structure mixins onto the main thread but **missed the chunk capability deserialization path**: Forge reads each chunk's `LockableStorage` NBT on C2ME worker threads, and that code was mutating the world-global, non-thread-safe `LockableHandler` map (and registering observers) directly off-thread.
- `LockableStorage.deserializeNBT` is now **pure chunk-local NBT parsing**: it only hydrates that chunk's own storage, never touches the world handler, observers, packets, or the chunk's level, and makes no thread assumptions. Registration of a chunk's lockables into the world handler now happens on the main server thread via a single new path, `LockableHandler.registerChunkStorage`, driven by `ChunkEvent.Load` (inline without async chunk mods, deferred to the next tick under C2ME). Chunk unload bookkeeping is likewise routed onto the main thread.

### Locks no longer disappear after chunk unload/reload or server restart
- **ID collision across restarts (primary cause).** The lockable id counter (`lastId`) lives on the `LockableHandler`, which is a **Level capability** — and Forge does not persist Level capabilities, so the counter reset to `0` on every server restart. Newly placed locks then reused ids belonging to already-saved locks in unloaded chunks; when an old chunk reloaded, the by-id merge made the old lock adopt the new lock's object and position, so it rendered in the wrong place or vanished. The counter is now persisted per-level via `SavedData` (`LocksSavedData`) and is also advanced to the maximum id seen when chunks register, keeping lock ids globally unique across restarts. It is resolved early on the main thread (`LevelEvent.Load`) so ids stay correct even when structure generation allocates them off-thread under C2ME.
- **Chunk-border identity.** When a lockable spans multiple chunks, whichever chunk loads first now provides the single canonical runtime instance, and later-loading chunks are pointed at it — so a stale chunk copy can never overwrite live lock state, regardless of the order adjacent chunks load or unload.
- **Lock-state persistence.** Changing a lock's state (lock/unlock, combo reshuffle, etc.) now marks **every** loaded chunk the lockable occupies as unsaved, not just the one that triggered the change. Previously the state update only synced to clients and could fail to persist across a save/restart.
- **Client force-load.** The client handler for `AddLockableToChunkPacket` no longer calls `mc.level.getChunk(x, z)`, which force-created a client chunk if it wasn't loaded yet. It now registers the lockable into the client's world handler (the render source) and only touches chunk storage when the chunk is already loaded, via a non-forcing lookup.
- Chunk NBT loading is now defensive: a malformed lockable entry (missing/invalid bounding box, empty lock stack, or any parse error) is skipped with a warning naming the chunk and id, instead of aborting the whole chunk load.

## 1.6.1

### Respawning Structures Compatibility
- Added compatibility with the **Respawning Structures** mod (`someaddons/respawningstructures`). When that mod regenerates a structure, it re-places the structure's chests and loot by replaying its structure pieces, which does not re-run biome decoration — so our `LockChestsFeature` never fired again and respawned chests came back unlocked. Locks Reforged now re-locks the chests of a respawned structure automatically.
- Implemented as a soft dependency via Respawning Structures' public `StructureRespawnEvents.AFTER_RESPAWN_EVENT` callback (wired by reflection, so there is no hard dependency and no effect when the mod is absent). After a structure respawns, stale lockables overlapping the structure footprint are cleared and the freshly placed chests are re-locked using the **same rules as world generation** (generation chance, loot-scaled tiers, and enchant chance), so the lock distribution matches a newly generated structure. Double chests receive a single lock spanning both halves.
- Extracted the per-chest lock selection logic into a shared `LocksUtil.createChestLockable(...)` helper so world generation and the respawn path stay identical; normal world-generation behavior is unchanged.

## 1.6.0

### C2ME / Async Chunk Compatibility
- Fixed a crash (`ArrayIndexOutOfBoundsException` in `LevelChunk`) when running alongside C2ME (Concurrent Chunk Management Engine) or other mods that load/generate chunks on parallel threads (issue #10). The `LevelChunk` constructor mixin was mutating the world-global lockable handler map, registering observers, and sending packets directly from the (now off-thread) constructor, corrupting the non-thread-safe handler map.
- Lockable handler mutation and packet sync from chunk and structure code paths are now funneled onto the main server thread. Without an async chunk mod this work still runs inline on the server thread, so behavior is unchanged; under C2ME it is deferred to the next server tick. A one-time log line notes when compatibility deferral first activates.
- Hardened `LootValueCalculator`'s value cache (now a `ConcurrentHashMap`) against concurrent writes from world-generation worker threads, and snapshotted lockable collections before iterating in the chunk-watch and structure-copy paths to avoid `ConcurrentModificationException`.

### Shocking — Configurable Damage & Theft Punishments
- The Shocking enchantment's damage is no longer hardcoded. New server config (under **Enchantments > Shocking**): **Shocking Damage Base** (default 0.0), **Shocking Damage Per Level** (default 1.5), **Shocking Max Damage** (default 1024.0), **Shocking Requires Enchantment** (default true), and **Shocking Cooldown Ticks** (default 0). The default formula is unchanged: **1.5 damage per enchantment level when a lock pick breaks**.
- New opt-in theft punishments (all default **off**, preserving existing behavior): **Shocking Triggers On Wrong Pin**, **Shocking Triggers On Unauthorized Interaction** (interacting with a locked block without a key), and **Shocking Triggers On Block Break Attempt** (trying to break a protected locked block). The original pick-break shock remains **on** by default. Creative players remain exempt; raising the cooldown is recommended when enabling the interaction triggers.

### Configurable Trades
- Villager and wandering trader lock trades are now configurable (under **Trades**). Lock picks, locks, and lock mechanisms can each be toggled independently for villagers and the wandering trader, so you can disable easy lock picks while still selling locks (or vice versa).
- The lock villager profession is configurable via **Villager Profession** (default `minecraft:toolsmith`).
- Added optional, default-**off** early-game villager lock sales (wood/copper/iron locks at trade levels 1-3) via **Enable Villager Lock Trades**, so `Enable Villager Lockpick Trades = false` + `Enable Villager Lock Trades = true` removes lock picks while letting players buy locks for chest protection. All existing default trades are unchanged when the config is left at defaults.

### Loot-Scaled Locks (hardening + docs)
- Removed the unused **Loot Value Samples** config option (the loot-value estimator is deterministic, so it was never read).
- Expanded the **Loot Value Tiers** documentation with a worked example for making diamond/netherite locks exclusive to high-value chests. The existing system already supports this: chests below the lowest threshold get no lock, and higher loot values map to higher lock tiers.

### Curios Key Ring Behavior
- A key ring worn in a Curios slot now only unlocks/relocks a lock when the player is actually aiming at the lock model, instead of toggling on any right-click of the host block. This stops a worn key ring from instantly re-locking a door or chest the moment you try to open it. Held keys, held key rings, master keys, lock picks, the Awareness enchantment, and the shift-empty-hand Curios key ring screen are unaffected.

### Bug Fixes & Hardening
- Fixed a potential client `NullPointerException` when a lock-state update packet (`UpdateLockablePacket`) arrived while the client level was still null (world load/unload/disconnect); it now guards the level like the other lockable packets.
- Fixed a lock that straddles a chunk boundary disappearing from rendering and stopping its lock/unlock sync when only one of its chunks unloaded. On chunk unload, a lockable is now kept in the handler until none of the chunks it occupies remain loaded.
- Capability providers now invalidate their `LazyOptional` when detached (chunk/level unload, player logout), following the standard Forge pattern.
- Minor cleanup in `Cuboid6i.containedChunksTo` (append instead of index-insert) and an aligned fastutil default-value check in `UpdateLockablePacket`.

## 1.5.4

### Bug Fixes
- Fixed a ghost lockpick briefly appearing at the insertion depth when a pick broke at the far end of a long lock (netherite and other 13+ pin locks). `LockPickingScreen.updatePickParts()` did not clamp the right fragment's texture width, so on long locks the UV overflowed the pick atlas and the edge-clamped sample rendered as a full pick silhouette behind the breaking pieces. The right fragment now clips to the atlas and follows the pick's actual insertion position.

## 1.5.3

### Bug Fixes
- Fixed inability to place locks on containers in Adventure gamemode. Vanilla's `ItemStack.useOn()` short-circuits when `mayBuild` is false, which prevented `LockItem.useOn()` from ever firing. Lock placement now falls back to the `RightClickBlock` event handler when sneak-clicking with a lock item in Adventure mode, matching how picking, relocking, and pickup already worked.

## 1.5.2

### Bug Fixes
- Fixed keys, master keys, key rings, Awareness enchantment, and curio key rings being unable to re-lock unlocked lockables. The toggle logic only ran when at least one lockable was locked; unlocking all lockables at a position made re-locking impossible in all game modes.
- Fixed `NullPointerException` crash in `StructureTemplateMixin` when the lockable handler capability is missing during structure copy or paste operations.
- Fixed `Lock.fromBuf` creating an all-zero pin combo on the client instead of generating a proper dummy combo from the lock's ID seed.
- Fixed `KeyRingInventory.extractItem` using `getMaxStackSize()` instead of `getCount()` as the extraction limit, violating the `IItemHandler` contract.
- Fixed `Transform.fromDirectionAndFace` returning null for unmapped direction/face combinations, which could cause `NullPointerException` in lock state calculations. Now falls back to `NORTH_MID`.
- Fixed `LockItem.isOpen()` calling `getOrCreateTag()` on read, which unnecessarily created empty NBT tags on items without existing data.

### Loot-Scaled Lock Generation
- Chests whose loot value falls below all configured tier thresholds no longer receive a lock when loot-scaled locks are enabled. Previously, these low-value chests always received a wood lock despite the config description stating otherwise.

### New Config
- Added **Loot Table Injection Patterns** server config option. Controls which loot tables receive lock pick and key loot injection. Default: `minecraft:chests/`. Add entries like `some_mod:chests/` to inject into modded dungeon chests.

### Security
- Added additional server-side validation to lock picking packets: the server now re-checks that the lock is still locked and the player still holds a valid pick before processing each pin attempt.

### Misc
- Invalid entries in the `Lockable Tags` config list now log a warning instead of being silently skipped.

## 1.5.0

### Generation Chance
- Re-enabled the `Generation Chance` config setting. In 1.4.4 this was disabled and all generated chests received a lock unconditionally. It is now a functional setting again (default 1.0). Lowering it allows a percentage of generated chests to skip lock placement.

### Bug Fixes
- Fixed lock picking GUI showing garbled textures when a lockpick breaks. The broken pick halves were being rendered with the lock body texture atlas (48x80) instead of the lockpick texture atlas (160x16), causing completely wrong UV sampling.
- Fixed the left broken pick piece's fade animation targeting the wrong sprite (right piece instead of left piece).
- Fixed adjacent Lootr chests not all receiving locks. When two Lootr single chests were next to each other, Minecraft auto-connected them as a double chest (`LEFT`/`RIGHT`), and the `RIGHT` half was filtered out before lock placement could run.

## 1.4.8

### Security
- Lock pin combinations are no longer sent to clients over the network. The server now only transmits the pin count; pin validation remains fully server-authoritative. Previously, the full combo was readable from packets, trivially bypassing the lock picking minigame.
- Network version predicates now enforce strict version matching. Clients and servers with mismatched mod versions are cleanly rejected instead of silently connecting with incompatible packet formats.
- Server-to-client pin attempt packets are now range-validated, rejecting out-of-bounds pin indices.

### Bug Fixes
- Fixed locks failing to render on multiplayer clients when the server's `Max Lockable Volume` config exceeded the default value. Client-side packet handling no longer re-runs volume/intersection validation that only the server should perform.
- Fixed potential client crash (`NullPointerException`) when lock packets arrive during dimension transitions or disconnect, before the client level is initialized.
- Fixed potential server crash (`NullPointerException`) when removing a lockable whose bounding box spans a chunk that has already been unloaded. Unloaded chunks are now skipped gracefully.
- Fixed lock-close sound playing to nearby players even when lock placement fails server-side validation (e.g. overlapping an existing lock). Sound now plays only after successful placement.
- Fixed the key crafting recipe consuming all key blanks in the grid but producing only one key. The recipe now accepts exactly one blank per craft.
- Fixed worldgen lock placement only registering in the first chunk when a double chest spans a chunk boundary. All intersecting proto-chunks now receive the lockable.
- Fixed potential `ArrayIndexOutOfBoundsException` when loading lockables with corrupted or out-of-range transform data from NBT. Invalid indices now fall back to the default transform.
- Fixed lock picking GUI springs not animating when pins move (regression from 1.4.2 rendering migration).

### Textures
- Changed the Netherite Lock Pick texture.
- Fixed the unlocked Netherite Lock texture.
- Darkened the Netherite lock mechanism texture.

### Cleanup
- Removed dead code: unused `LocksCapabilities.registerCaps()`, `LocksConfig.canGen()`, `WrittenBookItem` import, and commented-out code blocks across `Lock`, `Cuboid6i`, `LockPickingContainer`, and `LocksClientUtil`.

## 1.4.4

### Guaranteed Lock Generation
- All generated chests with loot tables now receive a lock. Chests that previously fell below the lowest loot value threshold (or failed the 85% generation chance roll) now get a wooden lock instead of no lock at all.
- The `Generation Chance` config setting is no longer used — all generated chests are locked unconditionally. The setting is kept in the config file for backwards compatibility.

## 1.4.3

### Bug Fixes
- Fixed locked chest generation being restricted to overworld biomes. Structure chests can now generate locks in the nether, the end, and modded dimensions as well.

## 1.4.2

### Netherite Lock Pick
- Netherite lock picks now use durability instead of being consumed outright when a failed pin attempt triggers a break.
- Added **128 durability** to the Netherite Lock Pick.
- Netherite lock picks can now be repaired with **Netherite Ingots** in an anvil.
- Netherite lock picks can now receive **Mending**.
- **Netherite Lockpick Unbreakable** now prevents durability loss entirely instead of only preventing the item from being deleted.

### Bug Fixes
- Fixed loot-scaled lock generation causing massive startup logspam from sampled loot functions such as invalid `SetItemDamageFunction` rolls on non-damageable items.
- Fixed loot-scaled lock generation crashing some modpacks by invoking loot-table behavior that performed structure lookups, world generation, or block-state access during startup/off-thread precomputation.
- Reworked loot value calculation to estimate chest value directly from loot table JSON data instead of executing live loot generation.
- When a chest loot table cannot be estimated safely, lock generation now falls back to the old random weighted system instead of failing or crashing world load.

## 1.4.1

### Bug Fixes
- Fixed locks not generating on chests during initial world creation. The async loot value pre-computation introduced in v1.4.0 left the cache empty during spawn area generation, causing all chests to receive no locks. Now falls back to random weighted lock selection while pre-computation runs in the background.

## 1.4.0

### Netherite Lock & Lock Pick
- Added **Netherite Lock** — the strongest lock tier with 14 pins, 200 explosion resistance, and 8 enchantability. Crafted at a smithing table from a Diamond Lock + Netherite Ingot + Netherite Upgrade Template.
- Added **Netherite Lock Pick** — strength 0.95, making it nearly unbreakable. Crafted at a smithing table from a Diamond Lock Pick + Netherite Ingot + Netherite Upgrade Template.
- Both netherite items are **fire-resistant** and survive in lava, like vanilla netherite gear.
- Added **Netherite Lockpick Unbreakable** server config option (off by default). When enabled, netherite lock picks never break during lock picking.
- Netherite lock picks are sold by level 5 toolsmith villagers (16 emeralds). Enchanted netherite locks are offered by wandering traders (40 emeralds).
- Added to loot-scaled lock generation with a value threshold of 60.0 (the highest tier).

### Awareness Enchantment
- Added **Awareness** enchantment (max level I, very rare). When an Awareness-enchanted lock is placed, it remembers who placed it. That player can open and re-lock it with a bare hand — no key needed.
- Works with overlapping locks: each lock independently tracks its owner, so multiple players' Awareness locks at the same position each work correctly.
- Configurable via **Enable Awareness** toggle in the server config (on by default).
- Shows "Aware (Owner-Bound)" tooltip on locks that have an owner.

### New Config
- Added **Netherite Lock** stat overrides (Length, Enchantment Value, Resistance) in the common config.
- Added **Netherite Lockpick Strength** override in the common config.
- Added **Netherite Lockpick Unbreakable** toggle in the server config.
- Added **Enable Awareness** enchantment toggle in the server config.

### Bug Fixes
- Fixed world loading hang in modpacks caused by synchronous loot table pre-computation blocking the server thread. Loot values are now computed asynchronously on a background thread. Chests generated before pre-computation finishes gracefully fall back to no lock.
- Fixed lockpicking GUI rendering corruption (textures smeared/repeated vertically) when using rendering optimization mods like **ImmediatelyFast** or **Embeddium**. Migrated all lockpicking screen rendering from raw Tesselator calls to `GuiGraphics.blit()`, which optimization mods handle correctly.
- Fixed potential `IndexOutOfBoundsException` crash in lock generation if the "Generated Lock Chances" config list was shorter than the "Generated Locks" list (e.g. from manual config editing). Now uses safe bounds checking with a warning log.
- Fixed potential crash in random lock generation if the weighted lock map was empty (e.g. all weights set to 0).

## 1.3.3

### New Config
- Added **Hide HUD Tooltip** server config option under Display. When enabled, the floating tooltip that appears in the world when looking at a lock while holding a lockpick is completely hidden (item name, enchantments, and all other info). Off by default.

### Bug Fixes
- Fixed lockpick controls remaining active after a lockpick breaks — holding left/right during a break would cause the new lockpick to slide on its own and break the break animation.

## 1.3.2

### Loot-Scaled Lock Generation
- Lock tier is now determined by the **value of a chest's loot table contents** instead of random weighted selection. Village chests get wood/copper locks, while end city chests get gold/diamond locks. Chests with loot below a configurable minimum threshold get no lock at all.
- **Multi-sample averaging**: each loot table is sampled 32 times (configurable) and averaged, producing consistent tier assignments across server restarts instead of relying on a single random roll.
- **Sub-linear stack count scaling**: item value now scales with `sqrt(count)` instead of linearly, so 64 cobblestone no longer outranks a diamond sword.
- **Item value overrides**: configurable per-item base values for materials that are valuable but have COMMON rarity (diamonds, emeralds, netherite, etc.). 15 vanilla items have sensible defaults out of the box.
- Fully configurable: item base value, rarity multipliers (Common/Uncommon/Rare/Epic), enchantment value bonus, per-tier loot value thresholds, sample count, and item overrides.
- Enabled by default. Set `Enable Loot-Scaled Locks = false` in `locks-common.toml` to revert to the old random weighted system.

### Per-Enchantment Config Toggles
- Each of the 6 enchantments can now be individually enabled or disabled in `locks-server.toml` under the new **Enchantments** section.
- Disabled enchantments won't appear in enchanting tables, villager trades, or loot, and their effects are ignored on existing items.
- Disabled enchantments are also stripped from locks generated during world generation.

### Item Renames & Textures
- Renamed **Copper Lock Pick** → **Bobby Pin Lock Pick** to better reflect its bent-wire design.
- Renamed **Bobby Pin Lock Pick** (wood) → **Wood Lock Pick**.
- Redesigned the Wood Lock Pick texture as a whittled wooden stick with a flat chisel tip, visually distinct from the wire-shaped bobby pin picks.

### Bug Fixes
- Fixed lockpicking GUI rendering corruption (textures smeared/repeated vertically) caused by unflushed `GuiGraphics` buffers conflicting with raw Tesselator draw calls, and blend state leaking into other mods' rendering.
- Fixed world generation deadlock (freeze at ~50% "Preparing spawn area") caused by loot-scaled lock generation calling `getRandomItems()` during worldgen feature placement. Loot table values are now pre-computed at server start.

## 1.3.0

### New Enchantments
- **Silent**: Suppresses the lock rattle sound when access is denied. Useful for hidden locks on secret bases. Incompatible with Shocking.
- **Auto-Pick**: Gives lock picks a 10%/20%/30% chance (per level) to instantly open the lock, bypassing the minigame entirely. Represents a faulty lock mechanism. Incompatible with Complexity.
- **Reinforced**: Increases the lock's explosion resistance by 50%/100%/150% per level. Protects against TNT and creeper griefing.

### Bug Fixes
- Fixed multiplayer packet duplication in `ChunkMapMixin` — lock data was being sent to ALL players tracking a chunk instead of only the player who just loaded it. Reduces unnecessary network traffic in multiplayer.

### Misc
- Resolved FIXME comment on offhand interaction handling with a clear explanation of the correct behavior.
- Added GitHub Actions CI workflow for automated builds.

## 1.2.4

### Bug Fixes
- Fixed pervasive null-pointer crashes caused by unsafe `.orElse(null)` capability chains across 12 files — affects lock placement, lock picking, key ring usage, chunk loading, packet handling, and client rendering.
- Fixed chunk iteration bug in `Cuboid6i.getContainedChunks()` where X/Z axes were swapped, causing incorrect chunk lookups for locks spanning non-square chunk areas.
- Fixed hopper lock bypass at negative coordinates — `(int)` truncation replaced with `Mth.floor()` for correct block position calculation.
- Fixed `BreakSpeed` event defaulting to `BlockPos.ZERO` when position is absent, which could falsely block mining at world origin.

### Resources
- Added missing `shock2.ogg` to the shock sound event in `sounds.json`.
- Removed empty `forge:ingots/steel` tag file.

## 1.2.1

### Bug Fixes
- Fixed startup crash (`UnsupportedOperationException`) caused by `Files.newDirectoryStream()` on Forge's `UnionFileSystem` when loading lock/lockpick type definitions from the mod JAR.

### Curios API Integration
- Added optional integration with [Curios API](https://www.curseforge.com/minecraft/mc-mods/curios) (v5.14.0+).
- The **Key Ring** can now be equipped in the **Charm** curio slot.
- Locks automatically check curio-equipped key rings when no matching key or key ring is found in hand.
- Right-clicking with an empty main hand opens the curio key ring's inventory GUI.
- Hand-held key rings are still checked first, preserving existing priority.
- Fully optional — the mod works normally without Curios installed.

## 1.2.0

### Tag-Based Lockable Blocks
- Blocks can now be marked as lockable using **block tags** in addition to the existing regex system.
- Added `locks:lockable` block tag, which includes `forge:chests`, `forge:barrels`, `c:chests`, and `c:barrels` out of the box.
- Modded chests and barrels that use community convention tags are now automatically lockable without needing custom regex patterns.
- Added `Lockable Tags` server config option to specify additional block tags whose members can be locked.
- The tag check runs before the regex fallback for better performance.

### Data-Driven Item Recognition
- Custom lock, lock pick, and key items registered via JSON configs are now **automatically recognized** without manually editing item tag JSONs.
- Items extending `LockItem`, `LockPickItem`, or `KeyItem` are detected via `instanceof` first, with the existing tag system preserved as a fallback for third-party mods.

### Misc
- Removed resolved FIXME on the lock enchantment category.
