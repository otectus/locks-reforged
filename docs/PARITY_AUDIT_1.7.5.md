# Forge 1.20.1 → NeoForge 1.21.1 parity audit

Audit date: 2026-09-08. Forge reference: `51b7a7d` (Locks Reforged 1.7.5). NeoForge starting commit: `5419cfc`. Release version: **1.7.5** on both platforms.

## Comparison coverage

The review compared the current Forge source and its 1.7.5 release delta with the NeoForge port: item/lock definitions, recipes, loot, assets, configuration, picking policies, menus, item components, chunk storage, worldgen, networking, protection mixins, rendering, optional integrations and documentation. Loader replacements were checked against the cached NeoForge 21.1.248 sources and [NeoForge's attachment](https://docs.neoforged.net/docs/1.21.1/datastorage/attachments/) and [capability documentation](https://docs.neoforged.net/docs/1.21.1/inventories/capabilities/).

The shipped textures/models/sounds/translations and seven lock/seven pick default definitions match the Forge reference. Recipes and loot retain their content after accounting for singular directories, common tag names, result `id`, NeoForge conditions and global loot modifiers. The copper fallback is two mutually exclusive recipe resources instead of Forge's conditional envelope. Shared pure policies and their applicable regression tests were ported.

## Corrections

| Area | Correction |
| --- | --- |
| Secret combinations | Ported generated/restored/client-view separation, defensive permutations and bounded decoding, `ComboVersion`, saved overworld salt and one-time legacy migration. No combo can be reconstructed from public wire state. |
| Picking session | Container/sequence/progress identity, duplicate replay, client stale-result rejection, same-request retries, dimension and canonical-record checks, final-pin unlock. |
| Item credentials | Legacy `Id` must be an integer; malformed types cannot become zero. |
| Client enchantments | Removed the server-only Attunement placeholder; keyed stack holders work on remote clients. |
| Structures | Copy template state and item stacks; each placement has a fresh independent combination. |
| Carry On | Retain rejected/unreadable transfers and origins, including when the block is picked up again with newly attached locks. Detect adapter resources without loading mixin classes; optional release guard and one-jar check. |
| Key rings | Defensive copying through the record accessor, explicit shift-click source/destination writeback, capability rejection without consuming non-keys, negative extraction refusal. |
| Legacy items | Old `Count`/`tag` stacks migrate even when the enclosing chunk already reports the current DataVersion. Modern stacks are not fixed again. |
| Native steel | Detection now uses `c:` tags like the actual resources. Refresh worldgen policy after config loads and reload recipes automatically for a non-default initial mode. |
| Copper crafting | Conditional four-ingot fallback when copper nuggets are absent. |
| Worldgen/storage | Register locks placed into already-full neighbouring chunks; avoid off-thread SavedData mutation; client logout does not clear an integrated server's index. |
| Enchantments/trades | Config toggles filter table/loot/equipment candidates and librarian books. Rebuild trade lists after server config loads. |
| Rendering | Finite idle swing, flush pending GUI batches, stale tooltip guard, inclusive selection volume and isolated selection depth state. |
| Version/docs | Version 1.7.5 throughout release metadata and current docs; loader-specific artifact name; historical specs clearly labeled. |

Intentional empty `effects` objects in enchantment JSON retain Java-driven effects. Empty mixin-plugin hooks and the generated invoker's assertion body are API contracts, not unfinished implementations. Cosmetic pitch/Bezier TODOs were resolved as explicit preserved behavior; the observer chain is retained by design.

## Validation

- `./gradlew clean test build runData -PrequireCarryOn=true`: passed on Java 21 / NeoForge 21.1.248. **149 tests across 20 test classes**, zero failures/errors. `runData` establishes successful data-generation bootstrap; the server resource reload exercises actual recipe/tag/registry loading.
- Dedicated server with Curios 9.5.1 and Carry On 2.2.6.13: reached `Done`, completed `/reload` and `/save-all flush`, then stopped cleanly with exit code 0.
- Dedicated server with both optional mods absent, while retaining the compiled Carry On adapter: the same startup/reload/save/stop sequence passed. Newly spawned librarians generated enchanted-book offers, exercising the trade mixin.
- The absence run included a test datapack contributing vanilla iron items to the three `c:` steel tags. Detection reported the external ingot/nugget/ore providers and disabled all three AUTO fallbacks as expected. This checks tag detection, not a third-party steel mod's entire integration.
- Compared all **105 Forge asset files**: JSON content, binary textures/sounds and other asset content match. Shared recipes, loot and tags match after platform format changes; the copper fallback is split into mutually exclusive resources.
- Inspected the built JAR: version 1.7.5, NeoForge metadata and both mixin declarations, compiled Carry On adapter, singular resource directories, and no compiled `net/minecraftforge/` references. All source JSON parses successfully.

Server smoke tests used separate disposable local worlds, not the user's world. Client/server peers must both use NeoForge payload protocol 5.

The final clean test/build/data-generation run also passed in the requested NeoForge project folder. Local evidence is retained under `build/reports/parity/` (clean build and both server logs), alongside the normal HTML test report at `build/reports/tests/test/index.html`. These generated reports are removed by `clean`; this audit records their results.

Compilation and fixture tests alone do not prove complete in-game equivalence. The client, actual legacy-world upgrade, Carry On transfer, Respawning Structures and async stress acceptance cases remain listed in [KNOWN_ISSUES.md](../KNOWN_ISSUES.md).
