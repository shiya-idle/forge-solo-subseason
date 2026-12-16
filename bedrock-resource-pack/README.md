# Forge Solo Bedrock pack

Target: Bedrock 26.40–26.70 with Geyser/Floodgate on Minecraft Java 26.3.

## Permanent status panel

The Bedrock JSON UI override places the FERN / STATUS panel at the lower-left. Live HP, MANA, and THIRST values are supplied by the server action-bar feed. The panel is always enabled for Floodgate players; `/skills mana false` cannot hide it. Java players retain their existing HUD toggle.

## Skill panel

Run `/skills panel` to open the native, tappable Cumulus skill form. Ability and upgrade selections are processed server-side. The form includes an explicit `× Close panel` button and the Bedrock form's normal close control. Mana and cooldown checks remain server-authoritative.

## Build and compatibility

Build with `python3 tools/build_bedrock_pack.py`. The script merges reviewed UI files from `bedrock-resource-pack-overlay/`. Install the resulting `forge-solo-bedrock-26.3.mcpack` in Geyser's `packs` folder and restart/reload Geyser.

Bedrock JSON UI overrides are client-side and version-sensitive. Verify on the actual target Bedrock versions and device families before making the pack mandatory.
