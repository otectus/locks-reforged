# Locks Reforged: Create compatibility

How Locks Reforged 1.8.2 works with [Create](https://www.curseforge.com/minecraft/mc-mods/create) item vaults, mechanical
crafters and contraptions on Minecraft 1.20.1 / Forge 47.x. Create is optional: without it nothing here loads and
Locks works as usual.

- [Supported versions](#supported-versions)
- [Locking a vault](#locking-a-vault)
- [What a vault lock protects](#what-a-vault-lock-protects)
- [The rule: remove the lock before rebuilding or moving a vault](#the-rule-remove-the-lock-before-rebuilding-or-moving-a-vault)
- [Mechanical crafters and key pairing](#mechanical-crafters-and-key-pairing)
- [Contraptions and other locked blocks](#contraptions-and-other-locked-blocks)
- [Configuration](#configuration)
- [Diagnostics](#diagnostics)
- [Tested artifacts and results](#tested-artifacts-and-results)
- [Limits](#limits)

## Supported versions

| Create release line | Verified artifact | Status |
| --- | --- | --- |
| 6.0.x | `create-1.20.1-6.0.8.jar` | Supported |
| 0.5.1.x | `create-1.20.1-0.5.1.j.jar` | Supported |
| anything else | | Not supported: reported at startup, new vault locks refused, mechanical crafters do not pair keys |

Every Create hook is in `locks_create.mixins.json`, which always ships in the jar. At startup each hook is applied only
when the installed Create belongs to one of the verified release lines **and** the target class really contains every
method, field and call the hook relies on (checked in its bytecode before anything is applied). One release line's hook
is never forced onto the other: both lines share the class and method names these hooks target, and the check proves it
for the installed jar. The outcome of every hook is logged at startup and shown by `/locks inspect create`.

The hooks need no Create classes at compile time, so every Locks build contains the same adapter, and a release-time
check of the built jar refuses to pass if a mixin config, mixin class, plugin or refmap is missing.

## Locking a vault

Place a lock on **any block of a vault**: the lock protects the **whole vault** as its controller describes it, from a
single block up to 3 x 3 x 9 = 81 blocks, along either horizontal axis. Clicking the controller or any other member gives
the same result.

Before anything is placed, Locks reads the vault's controller (without loading any chunk), checks its size and axis, and
checks that every block of the vault is loaded, is a vault, has the same axis and reports that controller. Then:

- the item is consumed only when the lock was actually created;
- a vault that is partly unloaded, being rebuilt or broken is refused with a message, never locked as the clicked block
  alone;
- a vault larger than `Max Vault Lock Volume` is refused before the lock is used up;
- a vault that already carries a lock anywhere is refused (the interaction goes to the existing lock instead).

`Max Lockable Volume` (6 by default) still limits free-form manual selections. A verified vault uses its own limit instead.
With `Easy Lock = false`, a manual selection touching a vault must name exactly one whole vault: both corners in the same
complete vault, which is then locked whole. Anything else is refused with an explanation.

`/locks ensure <pos> <lock_item>` creates the same whole-vault lock from a command, and every other `/locks` subcommand
selects the whole vault from any of its blocks.

## What a vault lock protects

| Path | While the vault is locked |
| --- | --- |
| Hoppers, chutes, funnels, mechanical arms and other mods' item pipes | No insertion and no extraction. Simulated transfers are refused too. Transfer resumes as soon as the vault is unlocked. |
| An item handler fetched while the vault was unlocked and kept | Refused from the next operation on. Every operation re-checks the lock. |
| Create 6.x packagers, stock tickers/links and item hatches | Cannot move items through the vault. |
| Create's waiting consumers (funnels, chutes, packagers, threshold switches and others that skip an inventory until its contents change) | Told to look again whenever the lock changes, so they resume right after unlocking. |
| Keys, key rings, the Master Key, lock picks, itemless picking | Work from any block of the vault, on every lock attached to it. |
| Breaking a vault block, explosions | Protected like any locked block (`Protect Lockables`). |
| Comparators, Create's own saving, loading and rebuilding | Unaffected. Contents stay visible to comparators and goggles, as copies. |

The protection sits inside Create's own inventory wrapper, so Create's inventory-version tracking stays intact and every
consumer, Create's or another mod's, goes through it. A handler that belongs to a vault topology that has since changed
(merged, split, rebuilt, removed) reports no slots and refuses every operation, whatever an old consumer still holds.

A vault has no inventory screen of its own, and Locks adds none.

Older locks that cover only part of a vault (from manual selections) protect the vault's whole shared inventory too:
every lock attached anywhere on a vault applies to all of it, and several such locks all stay enforced until you remove
them.

## The rule: remove the lock before rebuilding or moving a vault

A vault that carries a lock, **locked or unlocked**, keeps its exact footprint until the lock is removed:

- **Extending**: a vault placed against it (by hand, by a vault item's multi-placement, by a schematicannon or a
  contraption) stays a separate vault instead of merging into the locked one. Vaults without a lock still merge as usual,
  and a locked vault reloads with the same membership.
- **Wrenching**: rotating a member and splitting a vault with a wrench on its top or bottom are refused, with
  "Remove the lock from this vault before rebuilding, splitting or moving it." Dismantling a member with a sneaking wrench
  is refused the same way.
- **Contraptions**: any contraption assembly that would take any block of the vault is refused before anything is captured
  or removed from the world, with Locks' message on the bearing, piston, gantry or station. The vault, its contents and
  its lock stay exactly where they were.
- **Carry On**: a block of a vault carrying a lock is never picked up.

Unlocking restores item transfer. **Removing the lock** (sneak + empty hand on an unlocked lock, where the server allows
it) is what permits rebuilding or moving the vault. Breaking a vault block outright follows the normal break protection:
a locked vault cannot be broken in survival, and breaking a block that an unlocked lock covers removes that lock,
dropping it once.

Locks does not move locks with contraptions: a lock record, its credential, combination, owner and enchantments would all
need to travel with the moving blocks, which this release does not do.

## Mechanical crafters and key pairing

Create's mechanical crafter consumes every grid item and only returns item-level crafting remainders, so a key pairing
(a Key Blank plus a lock or key) would have used up the source. Locks hooks the crafter's commit for exactly its own
pairing recipe: the crafter outputs the new key **and the source item, once**, with all its data. Nothing changes for any
other recipe, and no lock or key gets a general "returns itself" remainder.

- Create's `allowRegularCraftingInCrafter` setting and its recipe automation exclusions still decide whether the pairing
  runs in a crafter at all.
- A fresh lock in the grid gets its credential on the server before the recipe is evaluated, exactly as in a crafting
  table, so the new key and the returned lock always match.
- On an unsupported Create version, when the crafter hook did not apply, or when `Enable Mechanical Crafter Key Pairing`
  is off, the pairing recipe does not match in a mechanical crafter: the crafter ejects its grid and nothing is consumed.
  A warning is logged once.

## Contraptions and other locked blocks

The same contraption check covers every block, not only vaults. A contraption leaves in place:

- a block under a **locked** lock (an arena chest included);
- a door with any lock, and any block of a lock bound to a modded door;
- a block under a **fixed** lock (`/locks ensure ... removable false`);
- every block of a vault carrying any lock.

A block under an unlocked, removable plain lock can still be moved; the lock stays behind and is removed (dropped once)
because its block is gone, as before.

The check runs before Create captures anything, and it cannot be overridden by another mod's registered movement check.
On Create 6.0 and 0.5.1 Locks also registers the same rule through Create's public movement-check API.

## Configuration

`<world>/serverconfig/locks-server.toml`, section `[Compatibility.Create]`:

| Option | Default | Meaning |
| --- | --- | --- |
| `Enable Create Vaults` | `true` | Allow new locks on item vaults. Existing vault locks stay enforced either way. |
| `Max Vault Lock Volume` | `81` (1 to 81) | Largest vault, in blocks, a new lock may cover. |
| `Enable Mechanical Crafter Key Pairing` | `true` | Let mechanical crafters pair keys; when off, such crafts are ejected unconsumed. |

Item vaults are lockable through the optional `create:item_vault` entry of the `locks:lockable` block tag, which only
applies when Create is installed. Removing it from the tag (or from `Lockable Blocks`/`Lockable Tags`) stops new vault
locks.

## Diagnostics

- `/locks inspect create`: installed version, vault and crafter support, and each hook's state with its reason.
- `/locks info <pos>` on a vault block: the vault's size, block count, controller and axis, every lock attached to it,
  and whether each covers the whole vault.
- Startup log: one line per hook, then a summary such as `Create 6.0.8 detected (6.0 line): item vaults lock whole, ...`.

## Tested artifacts and results

Tested on 2026-11-01 with the production (reobfuscated) `locks_reforged-1.8.2.jar` on a Forge 47.2.0 dedicated server,
driven through RCON with no player connected.

| Artifact | SHA-256 |
| --- | --- |
| `create-1.20.1-6.0.8.jar` | `6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0` |
| `create-1.20.1-0.5.1.j.jar` | `a18763be04f6a7921d2e3bc5e9150b0bb5bc89b5ef45a607e93939972021f932` |
| `forge-1.20.1-47.2.0-installer.jar` | `bc2a0f7b161a2d8284df3d603f7f2b22313b246f026ad77511cbd35bcd01caac` |

Passed on both Create versions (2 x 2 x 4 along X on 6.0.8; 3 x 3 x 6 along Z on 0.5.1.j):

- all five Create hooks applied, startup summary and `/locks inspect create` correct;
- `/locks info` and `/locks ensure` from any member resolve and lock the whole vault (16 and 54 blocks, beyond
  `Max Lockable Volume`);
- a hopper above and a Create chute above cannot insert, and a hopper below cannot extract, while locked; both transfer
  immediately after unlocking; after relocking, the chute (holding its cached handler) and the hopper are refused again;
- a full layer of vault blocks placed against a locked vault forms its own vault, while the same layer against a vault
  without a lock merges;
- a mechanical bearing driven by a creative motor fails to assemble a vault carrying an unlocked lock, and a locked chest,
  with Locks' message; a vault without a lock assembles normally;
- after a restart: same lock, same protection, same membership.

The same jar without Create starts cleanly and the `/locks` commands work.

Not run yet (need a player client or setups not built for this release): wrench rotation, splitting and dismantling by a
player; mechanical-crafter key pairing (including stalled output, reloading and breaking a crafter mid-craft); packagers,
stock logistics, item hatches and mechanical arms; trains, elevators, gantries, pulleys and minecart assemblers; vaults
across chunk borders with the opposite chunk-load order; Carry On together with Create. See `KNOWN_ISSUES.md`.

## Limits

- Supported: Create's own `create:item_vault`. Vault-like blocks from Create addons, and inventories that other mods
  expose through their own APIs instead of Forge's item-handler capability, are not covered.
- Operations made off the server thread cannot read the world safely: such an operation is refused unless the server
  thread's last answer is still current (no lock anywhere has changed since) and says the vault is unlocked.
- A vault spanning chunks whose controller is not loaded is treated as protected whenever a lock is found within the
  largest volume a vault could occupy there.
- Moving vaults with their locks, and locks on contraptions in general, are not supported.
