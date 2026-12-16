# Bedrock Crossplay on the Fabric Server

This project targets a **dedicated Fabric server** with Geyser-Fabric and Floodgate-Fabric. The Bedrock resource-pack target is **Bedrock 26.71** (latest stable as of 2026-12-16). Do not install Paper/Spigot plugins on this server.

**Crossplay support gate:** Geyser's currently published supported-version page lists Bedrock 26.40–26.70, not 26.71. Do not claim 26.71 connectivity until a Geyser build explicitly supports it and a real 26.71 client successfully joins. Keep the pack optional during this test. The repository's Fabric mod/server target remains Minecraft Java 26.3; keep the Geyser build aligned with that Java protocol target.

## Runtime components

- Fabric Loader and Fabric API for the server's Minecraft version.
- The Fern Fabric server mod built for the same Minecraft version.
- Geyser-Fabric in the server `mods/` directory.
- Floodgate-Fabric in the server `mods/` directory, with a compatible Geyser build.
- Geyser configured with `auth-type: floodgate`.

Follow the official GeyserMC Fabric/Floodgate setup instructions for the exact versions and configuration. Keep Floodgate's `key.pem` private; never commit or share it.

## Fern Bedrock UI

The server-side Fern mod detects Floodgate players and provides:
- an action-bar status display (health, mana and thirst);
- Cumulus native Bedrock forms for the skill deck and class selection when the Floodgate/Cumulus API is available;
- clickable chat fallback when forms cannot be sent.

Gameplay values and skill validation remain server-authoritative. A Bedrock resource pack only supplies artwork; it does not run Java client code or create a live HUD by itself.

The Bedrock form bridge selects a Floodgate `sendForm` overload by checking that its parameter accepts the actual built form. This avoids selecting an unrelated one-argument overload.

## Resource-pack conversion with Kafal

1. Build the current Java visuals pack using the project's normal resource-pack build task.
2. Keep a backup of the complete Java pack ZIP.
3. Convert the complete resource pack with Kafal, choosing its Bedrock/Geyser output where available.
4. Download and inspect the generated Bedrock pack. Do not upload the Java ZIP or a Fabric mod JAR as if it were a Bedrock pack.
5. Extract the converted pack contents into the repository folder `bedrock-resource-pack-overlay/`, preserving the pack's relative paths (for example `textures/`, `ui/`, `sounds/`, and `manifest.json`).
6. Run `python3 tools/build_bedrock_pack.py`. The builder generates the Fern baseline pack and then overlays reviewed Kafal output. The overlay folder is kept separate so the build does not erase the converted source assets.
7. Inspect the resulting `forge-solo-bedrock-26.3.mcpack` and test it with a real Bedrock client before making it required.

Kafal converts supported resource assets and selected UI/HUD workflows. It cannot convert Fabric Java classes, mixins, Cumulus callbacks, server event handlers, or server-generated particle logic into Bedrock runtime code. Those behaviors need their own server-side compatibility path.

## Geyser pack installation

For Geyser-Fabric, copy `forge-solo-bedrock-26.3.mcpack` into:

```
config/Geyser-Fabric/packs/
```

Restart the server or reload Geyser so connecting Bedrock clients receive the pack. Keep the pack optional until the target Bedrock client versions and devices have been tested.

## Verification checklist

- Geyser and Floodgate load without errors on the Fabric server.
- Geyser uses `auth-type: floodgate`.
- A Bedrock player is recognized by `BedrockCompatibility.isBedrockPlayer`.
- The Bedrock player sees the status action bar.
- `/skills panel` opens a native form when Cumulus is available.
- Selecting a form button invokes the same server-side skill/class validation as Java.
- If forms or pack artwork are unavailable, text buttons and the action-bar fallback remain usable.
- Converted textures, fonts and sounds load on the actual Bedrock client version.
- Java players retain their existing Java resource pack and server behavior.
