# Configured Skills, Classes, and Routes

## Active catalog

Fern intentionally exposes a small, server-authoritative skill catalog:

- `NOVICE` is the pre-class state and has no usable class skills.
- `LUMBER`, `MINER`, `CRAFTSMAN`, `MARKSMAN`, and `HEALER` are the five playable classes.
- Each playable class has exactly three `MYTHIC` skills.
- The active catalog contains 15 skills total.
- Common, Rare, Epic, and Legendary route skills are not exposed.
- Generated subclass skills are not exposed and cannot be bound or cast.

The runtime IDs are the IDs accepted by `/skills cast` and `/skills bind`:

| Class | Slot 1 | Slot 2 | Slot 3 |
|---|---|---|---|
| `LUMBER` | `lumber.mythic.0` — Canopy of Eternity | `lumber.mythic.1` — Wrath of the Ancients | `lumber.mythic.2` — Endless Harvest |
| `MINER` | `miner.mythic.0` — Worldcore Tap | `miner.mythic.1` — Heart of the Mountain | `miner.mythic.2` — Oracle of the Deep |
| `CRAFTSMAN` | `craftsman.mythic.0` — Hammer of Creation | `craftsman.mythic.1` — Flawless Creation | `craftsman.mythic.2` — Sanctum of the Forge |
| `MARKSMAN` | `marksman.mythic.0` — Starfall Volley | `marksman.mythic.1` — Spectral Shaft | `marksman.mythic.2` — Moonlit Mark |
| `HEALER` | `healer.mythic.0` — Celestial Rebirth | `healer.mythic.1` — Sanctuary of Dawn | `healer.mythic.2` — Eternal Grace |

Every Mythic skill has a base cooldown of 120 seconds. Skill upgrades remain separate from catalog membership and use the three progression tracks: Cooldown Reduction (`0.005` per point), Mana Usage Reduction (`0.007` per point), and Strength Enhancement (`0.03` per point). Upgrade points are intended to come from quests.

## Unlocking and panels

A player starts as `NOVICE`. After the configured three-connected-day unlock period, the player chooses one permanent playable class in the class-change arena. The class panel and Bedrock fallback receive that class's three Mythic skills. Slots 4–18 remain empty; no former beginner, tier, or subclass entry is assigned.

The active YAML source is `platform-fabric/src/main/resources/forge-solo-skills.yml`. The two deployment bundles carry synchronized copies. Default bindings and PvP/class loadouts use the same runtime IDs shown above.

`ContentCatalog.routeSkills(classId)` is the source of truth for panel display, binding validation, and cast validation. `ContentCatalog.allSkills(classId)` returns the same three entries, and `ContentCatalog.subclassSkills(classId)` returns an empty list for playable classes. `NOVICE` intentionally has no route table.

## Source of truth

- Catalog and IDs: `module-skills/src/main/java/com/forgemagic/skills/ContentCatalog.java`
- Catalog tests: `module-skills/src/test/java/com/forgemagic/skills/ContentCatalogTest.java`
- Class identifiers: `core-api/src/main/java/com/forgemagic/api/ClassId.java`
- Skill tiers: `core-api/src/main/java/com/forgemagic/api/SkillTier.java`
- Java and Bedrock panel/configuration: `platform-fabric/src/main/resources/forge-solo-skills.yml`
- Class unlock timing: `platform-fabric/src/main/java/com/forgemagic/fabric/PlayerClassService.java`
- Upgrade tracks: `platform-fabric/src/main/java/com/forgemagic/fabric/PlayerProgressionModifiers.java`
