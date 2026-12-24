# Escher Dungeon — staging validation checklist (Minecraft 26.3)

**Status: staging only.** The datapack and Fern integration have passed startup/parser and selected command-level checks, but they have not passed a complete player-driven dungeon run. Do not install this release into the public world until every required check below has an observed result.

## 1. Prepare an isolated test server

- Use a disposable copy of the server files and a fresh test world. Do not use the live Fern world or player data.
- Match the production versions: Minecraft Java 26.3, Fabric Loader 0.19.5+, Java 25, the matching Forge Solo Subseason JAR, and the matching Escher datapack.
- Enable `enable-command-block=true`, then fully restart the test server. A datapack reload alone does not register new dimensions.
- Keep a backup of the disposable world before each destructive generation or structure test.
- Confirm the datapack is enabled and that the startup log has no `tid:` registry or function parse errors.

## 2. Entry and safe landing

Test both `/waypoint dungeon` and `/waypoint escher` from the Overworld.

- Confirm the player arrives in `tid:layer_1`, on a solid non-fluid floor, with clear feet and head space.
- Confirm the entry-preparation function runs before the teleport.
- Repeat with two players and after a full server restart.
- Temporarily test with the datapack disabled on the disposable server: the command should refuse entry with a clear message, not teleport a player to an unsafe coordinate.
- Confirm an unavailable dimension or failed landing check leaves the player in their original world.

## 3. World generation and room connectivity

Use a fresh test world/seed for each generation pass.

- Generate the first playable route and verify that the entry room, corridors, doors, stairs, and adjacent rooms physically join.
- Walk the entire route in both directions. Check for gaps, blocked doors, overlapping structures, floating rooms, suffocation spaces, and dead ends that have no intended exit.
- Repeat generation several times and inspect different random branches, orientations, and room combinations.
- Repeat on every supported Escher layer and any transition between layers.
- Confirm regeneration does not duplicate rooms indefinitely or overwrite previously generated rooms unexpectedly.

Record the seed, layer, coordinates, and function/structure name for every failure.

## 4. Portal routing and return paths

- Walk through every portal transition used by the route; confirm the destination dimension and arrival position are correct.
- Walk back through the corresponding return portal. Confirm there is no immediate bounce-back, repeated teleport, or contact loop.
- Specifically test the Hellion return approach and Finale color-13 pad geometry described in `RUNTIME-VALIDATION-26.3.md`.
- Existing worlds may contain old untagged portal markers. Minecraft 26.3 did not preserve the legacy `Color` NBT needed to infer their destination reliably. Rebuild these markers from the current tagged structures/functions or retag them only from a verified destination-color mapping; never guess a portal color.

## 5. Mobs, bosses, and progression

- Verify ordinary Escher monster spawning, target selection, movement, and attack behavior.
- Test each custom mob variant and each boss encounter from start to completion, including any phase changes, summons, death handling, and exit/next-room trigger.
- Confirm mobs do not spawn repeatedly from a tick function, remain stuck after a room transition, or fail to despawn/clean up where expected.
- Restart the test server mid-progression and verify the encounter does not duplicate or become impossible to finish.

## 6. Escher Delver quest and rewards

- Run `/quests` and verify the separate **Escher Delver** objective appears.
- Kill 10 monsters in a `tid:` dimension. Confirm only those dungeon monster kills advance this objective.
- Kill monsters outside Escher and confirm they do not advance Escher Delver.
- Claim `daily_escher_delver` and verify exactly 16 emeralds are awarded once.
- Restart the server and try to claim again. The claimed state must remain saved and must not duplicate the reward.
- Confirm the normal rotating Fern quest still works independently.

## 7. Fern return behavior

- Enter Escher from the Overworld, then use `/fern return last`; verify the player returns to the saved location.
- Use `/fern return spawn`; verify the player reaches the Overworld spawn.
- Enter from a non-Overworld destination and verify the saved main-world location is retained.
- Restart the server while a test player is in the dungeon, reconnect, and verify `/fern return last` still works.
- Check the Java companion menu and Bedrock native form both expose the Escher entry and return actions.

## 8. Performance gate

The existing port retains the upstream `max_command_sequence_length 1000000000` value and force-loads a 15×15-chunk area per TID dimension during initialization. Prior combined startup testing recorded a 6,889 ms / 137 tick delay; the source and steady-state cost were not isolated.

- Capture baseline startup time, memory, and tick time before enabling Escher.
- Capture the same metrics after dimension registration, during first-time room generation, during boss encounters, and after five minutes of idle operation.
- Check loaded/force-loaded chunk counts per TID dimension and whether every layer needs the full 15×15 area.
- Do not lower the command-sequence limit blindly. Profile the largest real generation function on staging, then test the smallest safe limit against repeated generation seeds.
- Stop the test if ticks continue falling behind, memory grows without settling, or generation causes persistent server stalls.

## 9. Release gate and rollback

Escher is ready for production only after all entry, route, mob/boss, quest, return, restart, and performance checks have an observed pass on staging. Save the test logs and world seed with the results.

For rollback, stop the test server, remove the Escher datapack and its matching compatibility JAR, then restore the pre-test world/config backup. Do not copy a partially generated staging world into production.
