# Fern client companion

## Java Edition players

The Fern client companion is not required to join the server. Fern no longer sends or verifies a companion handshake. Java players without the companion can join normally and use the server-side action-bar HUD and chat-based skill-panel fallback.

The companion-specific HUD snapshots and client panel are not active without the handshake. Installing the client companion is therefore not needed for normal play while this behavior is in effect.

## Bedrock players

Bedrock Edition cannot load a Java Fabric client mod. Bedrock players use the compatibility path:

1. Install Geyser-Fabric and Floodgate on the server.
2. Keep Floodgate authentication enabled and verify that Bedrock players are recognized by the Floodgate API.
3. The Fern server detects Floodgate players without a hard compile-time dependency.
4. Bedrock players receive a server-side action-bar HUD showing health, mana, and thirst.
5. When Floodgate/Cumulus is available, `/skills panel` and class selection open native Bedrock forms with the same weapon-mapped buttons as the Java client panel. Form callbacks call the same server-authoritative cast/class routes; they do not accept client gameplay values.
6. If Floodgate/Cumulus is unavailable or its optional API is not compatible, Fern falls back to the existing tappable server-chat buttons. No Bedrock player is disconnected or locked out because a form API is missing.
7. Test the required Java resource-pack rule with the selected Geyser version. If the pack is not usable by Bedrock, keep critical information in the action bar and do not make Bedrock access depend on client-only overlays.

The Bedrock path is a server-side compatibility version of the HUD and gameplay systems. Skills, claims, thirst, vendor effects, and PvP rules remain server-authoritative and work for both Java and Bedrock players.

## Production checks

Before opening the server:

1. Build with Java 25.
2. Test that a Java player without the companion can join and use the chat-based skill panel and server-side action-bar HUD.
3. Test a Floodgate Bedrock player and verify the action-bar fallback and, when Cumulus is available, a native `/skills panel` form.
4. Upload the resource pack to HTTPS and set the real URL and SHA-1 in `server.properties`.
