# Locks Reforged 1.7.5 — validation status

This file describes the NeoForge 1.21.1 release aligned to Forge 1.20.1 commit `51b7a7d`. It supersedes the initial port's stale 1.8.0/1.7.4 status and the historical checklists.

## Automated and runtime evidence

See [docs/PARITY_AUDIT_1.7.5.md](docs/PARITY_AUDIT_1.7.5.md) for the final commands, test count and resource comparison. The audit includes policy tests, item data components, malformed credentials, key-ring isolation/inventory handling, migration fixtures, SavedData salt/counter persistence, and all six payload codecs.

Dedicated-server startup, resource reload, save and graceful shutdown have been exercised in an isolated local world with NeoForge 21.1.248, Curios 9.5.1 and Carry On 2.2.6.13. A second server run passed with both optional mods absent, exercised librarian book generation and detected simulated external steel providers. Startup and compilation establish that the adapters load; they do not establish a successful Carry On pickup/placement round trip.

## Manual acceptance still required

- Client rendering: lock models underwater and with Fabulous graphics, shaders/ImmediatelyFast, FOV/view bobbing, selection overlays, HUD tooltip ordering, and physical/itemless pin animations.
- Multiplayer picking: rapid input, delayed replies, menu replacement, dimension changes, range/spectator invalidation, disappearing lock targets, completion and replacement picks.
- Key rings: ordinary/shift clicks with partially full inventories, Curios use and the Awareness removal gesture.
- Gameplay protections: single/double chests, doors and AI, redstone, hopper/pipe insertion and extraction, pistons, explosions, overlapping Awareness locks and config switches.
- Migration of an actual representative Forge 1.20.1 world: keys and key rings, enchanted/owned locks, reshuffled combinations, high IDs, cross-chunk lockables, structures, then save, restart and verify again. Fixtures cover serialized formats but do not substitute for that world.
- Carry On pickup/placement including partial multi-block refusal and failed restore recovery; Respawning Structures' actual NeoForge API/callback and regenerated-chest behavior.
- Async chunk/worldgen stress with a compatible 1.21.1 implementation. No C2ME compatibility claim is made from unit tests.

## Preserved Forge boundaries

- Door-opening protection guards the vanilla `DoorBlock` API. Mods that write door state directly need their own integration. Mob destruction such as zombies breaking doors remains outside the player break event used by the reference release.
- Automation protection covers item handlers and vanilla containers; fluids and energy are outside the original scope.
- The loaded lock index, numeric IDs, cross-chunk canonicalization and observer model follow Forge 1.7.5. This audit does not introduce the separately proposed future revision/tombstone/UUID persistence redesign.
- Lock removal deliberately loads every occupied server chunk to clear its saved copy. General protection queries remain non-blocking.
- Existing generated trade offers are persistent Minecraft data; config changes govern newly generated offers rather than rewriting offers already stored on villagers.
- Respawning Structures remains optional and reflective; API mismatch is logged. No actual 1.21.1 dependency jar was supplied for its runtime acceptance test.

## Build and upgrade requirements

Use Java 21, Minecraft 1.21.1 and NeoForge 21.1.248 or newer in the 21.1 series. The release filename is `locks_reforged-neoforge-1.21.1-1.7.5.jar`. To include Carry On support, vendor one compatible jar in `libs/` and run `./gradlew clean test build -PrequireCarryOn=true`.

Both peers need this NeoForge build (protocol 5). Forge protocol 4 and the initial NeoForge protocol 4 are incompatible. Back up worlds before upgrading Minecraft. The combination migration preserves credentials and ownership, but intentionally replaces combinations previously derivable from public IDs. Downgrading to the old code is unsupported.
