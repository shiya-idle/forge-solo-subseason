# Forge Solo Bedrock pack

Target Bedrock 26.40–26.70 with Geyser/Floodgate on Minecraft Java 26.3.

## Permanent status HUD

The pack inserts a FERN / STATUS panel into the Bedrock HUD root at the lower-left. The Fabric server refreshes HP, MANA, and THIRST values and proportional text bars every half second. The status panel is permanent for Floodgate players; `/skills mana false` cannot hide it. Java players retain their existing HUD toggle.

## Skill controls

Run `/skills panel` to open the native, tappable Cumulus skill form. It contains ability casts, upgrades, and an explicit `× Close panel` button. Selecting an ability or upgrade runs the server-side action. The form can be closed using its close button or the Bedrock form close control.

The persistent right-side Java-style panel with an interactive close button is not implemented: Bedrock JSON UI resource-pack buttons cannot directly invoke arbitrary Fabric server callbacks or control server forms. The native form is the supported interactive Bedrock interface; `/skills panel` opens it.

## Build and compatibility

Build with `python3 tools/build_bedrock_pack.py`. The script merges reviewed files from `bedrock-resource-pack-overlay/`. Install the resulting `forge-solo-bedrock-26.3.mcpack` in Geyser's `packs` folder and restart/reload Geyser.

Bedrock JSON UI overrides are client-side and version-sensitive. Verify on the exact target Bedrock versions and device families before making the pack mandatory.
