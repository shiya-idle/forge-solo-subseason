# Fern Minecraft Mod Feature Gap Report — 2026-11-30

## Repository and validation

The public mod repository is `shiya-idle/forge-solo-subseason`. The current public-scope commit was pushed as `f346a69`. The Minecraft Dev MCP scan was attempted, but the configured MCP process fails before startup because its Node entry point resolves to the literal placeholder `<absolute-path>`; repository inspection was therefore performed locally.

The current worktree is clean and matches `origin/main`. A full Gradle test was attempted, but the sandbox only provides Java 21 while the Fabric Loom dependency requires Java 25. The failure is an environment prerequisite failure, not a reported Java source/test failure.

## Already present and retained

- Exactly three Mythic skills per playable class in `ContentCatalog`.
- Persistent upgrade points and the requested values: 0.005 cooldown reduction, 0.007 mana-usage reduction, and 0.03 strength enhancement per point.
- A generated set of 100 rotating quest definitions with persistence and upgrade-point rewards.
- Server-authoritative skill casting, mana, cooldown, class selection, and progression persistence.
- A native Bedrock/Floodgate button form for class and skill/upgrade actions.
- A Java companion/resource-pack panel path and server fallback messaging.
- Class-change arena routing and existing waypoint/claim protections.

## Missing or incomplete requirements

1. **Arcana talents:** the API has no Arcana talent catalog or six requested names: Incendiary Attack, War God’s Rage, Frost Bite, Peerless Tang: The Jade Empress Scorpion, Blinding Light, and Baldy’s Might. The current five playable classes must remain unchanged; Arcana talents should be modeled as a separate unlockable talent catalog, not as extra class skills.
2. **Gacha lifecycle:** no persistent first-join marker, three free initial rolls, one-hour playtime reward, or requested weighted outcome table exists. The implementation must make roll grants idempotent across reconnects/restarts.
3. **Paid reroll boundary:** the mod has no trusted payment/redeem integration. A future `/redeem` command must validate a server-side authenticated source or shared database record and atomically mark a code redeemed; a manually issued code alone must not grant rewards.
4. **AFK timeout:** there is no five-minute inactivity tracker and kick policy in the Fabric entrypoint. Movement/action timestamps must be server-side and reset on meaningful player activity, with a warning and configurable timeout.
5. **Java parity:** Bedrock receives native button forms when Floodgate/Cumulus is available. Java interaction currently relies on the optional companion/resource-pack path and otherwise falls back to chat commands. The server actions are shared, but a fully standalone vanilla Java clickable panel is not present.
6. **Purchase products:** monthly `/tp` and permanent subworld ownership are website/Discord purchase records only. The user explicitly removed subworlds and PvP from the public mod scope, so these products must not silently reintroduce those gameplay systems. Fulfillment remains blocked until the server-side redeem contract is designed and tested.

## Next implementation batch

Implement and test the low-risk, server-authoritative foundations first:

- Add a persistent gacha service with exact configured probabilities, an idempotent first-join grant of three rolls, and a one-hour connected-playtime grant.
- Add a five-minute AFK tracker with warning/kick events and tests for activity/reset/expiry behavior.
- Add a separate Arcana talent catalog and server-side definitions without expanding the three Mythic class skill slots.
- Add focused unit tests that do not require a live Minecraft server.

After Java 25 is available, run the complete Gradle suite and only then wire the next batch into the Fabric entrypoint and release bundle.
