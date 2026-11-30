# Updated External Repository Check — 2026-11-26

## Finding

The four referenced repositories have no new commits relative to the revisions already used in the Fern redesign. Fetching all remotes, tags, and pruned refs left each checked-out `HEAD` equal to the current upstream default-branch ref. No new feature, loader, dependency, worldgen, networking, entity, screen, command, or license change therefore needs to be integrated into Fern.

The Fern checkout itself is locally behind `origin/main` by four commits. That is separate from the external-repository scan. The remote Fern updates include market/economy work, branding/resource-pack changes, Escher runtime fixes, and later Java panel/Bedrock form changes. The armament catalog, class-weapon authority service, and external integration plan were not changed by those four remote commits. Fern should be fast-forwarded or checked out at `origin/main` before the final end-to-end test, but this scan did not merge or push anything.

## Upstream revision comparison

| Repository | Previous local revision | Current upstream revision | Result |
|---|---|---|---|
| [Plenty Of Armors](https://github.com/aleganza/Plenty-Of-Armors) | `5b6241f5efaaeba08550a36d530dcfecc48a3c2b` | `5b6241f5efaaeba08550a36d530dcfecc48a3c2b` | Unchanged; latest commit is `docs: changelog typo` from 2026-08-19 |
| [EnhancedCraft](https://github.com/onlyspxctre/enhancedcraft) | `2e98f2eec3f38af89cfa35998c80bfd37b7935b6` | `2e98f2eec3f38af89cfa35998c80bfd37b7935b6` | Unchanged; latest commit fixes Amethyst Skeleton tracking range from 2024-06-28 |
| [Awesome Armaments](https://github.com/TheV123/AwesomeArmaments) | `35f5e761674a039a7f85b34eb095485cb83fb83e` | `35f5e761674a039a7f85b34eb095485cb83fb83e` | Unchanged; latest commit modifies Aqua loot tables/recipes from 2023-12-17 |
| [WeaponMaster](https://github.com/greatericontop/weaponmaster) | `c497d326a2d00ed7ca2726760fc5bbeed3334f8f` | `c497d326a2d00ed7ca2726760fc5bbeed3334f8f` | Unchanged; latest commit adds Anduril duration customization from 2026-10-13 |

Because old and new object IDs match in every case, the changed-file set for this update is empty for all four repositories.

## Compatibility scan

### Plenty Of Armors

The current upstream branch is a Fabric 1.21.1 project using Fabric API and LGPL-2.1-or-later metadata. It contains 28 Java source files and a large resource/data surface, including 179 data files and 375 asset files. The source remains focused on registered armor/items and effects; no new Fern-compatible class route, dimension, networking, or panel system appeared.

The existing Fern decision remains correct: keep only the armor-set and bounded-effect concepts as clean-room Fern definitions. Do not import the old registration/material APIs or assets without preserving LGPL obligations. The current `fern:plenty_firewalker` definition does not need revision because upstream is unchanged.

### EnhancedCraft

The current upstream branch remains a Fabric 1.20.4 project under GPL-3.0 metadata. It has 116 Java source files, 139 data files, and 268 assets. The existing scan still finds a broad registry surface, custom entities, and server networking. Its README continues to describe ores, armor/tools, a harder difficulty, mobs, and multiplayer balance changes, with Fabric API and Trinkets listed as dependencies.

This remains the highest collision-risk source. Its mixins, access-widener/ASM surface, entity registrations, and networking should not be copied into Fern. Only individually specified mechanics should be reimplemented against Fern's current `SkillRuntime`, item identity, world-policy, and server-authoritative payload boundaries. No new upstream material changes that recommendation.

### Awesome Armaments

The current upstream branch remains a compact Fabric 1.20.1 project under MIT metadata. It has 35 Java source files, 83 data files, and 201 assets, with registry, entity, payload, and screen-related code. Its README still describes the Plated, Wise, Aqua, Berserk, Bulwark, Infinite Sight, Neptune, Bloodlust, Windcaller, Stormcaller, Venomous, and Withering archetypes.

It remains the most practical source of gameplay ideas, but it is not binary/source compatible with Minecraft 26.3. The current Fern mappings in `ArmamentCatalog`—including Stormcaller, Wise, Aqua-like, and bounded class-route abilities—remain appropriate. No direct source or asset merge is justified by this update.

### WeaponMaster

The current upstream branch remains a Java Maven Paper/Spigot plugin for Minecraft 1.21+, under GPL-3.0 metadata. Its README describes 77 weapons/armor/tools, the WeaponMaster Dragon, Wither Challenge, progression rewards, and admin commands. The source scan still finds Bukkit `PlayerInteractEvent` and `InventoryClickEvent` usage plus many entity-related classes.

This is still a gameplay-design reference only. Bukkit listeners, `JavaPlugin`, `ItemMeta`, inventory GUI logic, and Bukkit scheduler state cannot be integrated into Fabric. Fern's existing weapon ability, cooldown, target validation, Brigadier, and real client panel boundaries remain the correct redesign path.

## Build verification

Build attempts were made against the fetched revisions:

- Plenty Of Armors: failed during Java compiler/toolchain resolution because the configured Java 21 installation did not provide the required `JAVA_COMPILER` capability. This is an environment/toolchain failure.
- EnhancedCraft: failed at `compileJava` with `release version 21 not supported`; the environment did not provide the Java 21 compiler expected by this project.
- Awesome Armaments: failed at `compileJava` with `release version 17 not supported`; the environment did not provide the Java 17 compiler expected by this project.
- WeaponMaster: could not start because `mvn` is not installed in the environment.

These results do not indicate new source regressions. The projects target older or different toolchains than Fern's Java 25 / Minecraft 26.3 setup. Fern's own Java 25 build remains the relevant integration gate.

## Fern impact and action

No Fern code changes are required from the updated external repositories. Do not copy or merge external source/assets automatically. Preserve the current server-authoritative checks for class, weapon definition, owner UUID, skill route, mana, cooldown, and world policy. Preserve the real Java panel and the reflective Floodgate/Cumulus plus chat/action fallback for Bedrock.

Before the next final test pass, use the four commits currently on Fern `origin/main` as the test base rather than the stale local `7e02b3d` checkout. In particular, re-run the Fern build and Bedrock/client regression checks after incorporating the later remote panel and Bedrock-form edits. This is a Fern synchronization/testing step, not an external-repository integration.

## References

[1]: https://github.com/aleganza/Plenty-Of-Armors "Plenty Of Armors repository"
[2]: https://github.com/onlyspxctre/enhancedcraft "EnhancedCraft repository"
[3]: https://github.com/TheV123/AwesomeArmaments "Awesome Armaments repository"
[4]: https://github.com/greatericontop/weaponmaster "WeaponMaster repository"
