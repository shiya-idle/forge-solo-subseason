from pathlib import Path
import json
import shutil
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "resource-pack/assets/forge_solo"
OUT = ROOT / "bedrock-resource-pack"
OVERLAY = ROOT / "bedrock-resource-pack-overlay"
ARCHIVE = ROOT / "forge-solo-bedrock-26.3.mcpack"
manifest_path = OUT / "manifest.json"
try:
    existing_manifest = json.loads(manifest_path.read_text()) if manifest_path.exists() else {}
except (OSError, json.JSONDecodeError):
    existing_manifest = {}

if OUT.exists():
    shutil.rmtree(OUT)
OUT.mkdir(parents=True)

pack_uuid = existing_manifest.get("header", {}).get("uuid") or str(uuid.uuid4())
module_uuid = next((module.get("uuid") for module in existing_manifest.get("modules", [])
                    if isinstance(module, dict) and module.get("type") == "resources" and module.get("uuid")), None)
module_uuid = module_uuid or str(uuid.uuid4())
manifest = {
    "format_version": 2,
    "header": {
        "name": "Forge Solo Visuals — Fern",
        "description": "Bedrock visuals for Fern via Geyser/Floodgate. Target Bedrock 26.40–26.70; the manifest minimum is 26.40.",
        "uuid": pack_uuid,
        "pack_scope": "world",
        "version": [1, 0, 3],
        "min_engine_version": [26, 40, 0],
    },
    "modules": [{
        "description": "Fern Bedrock resource assets",
        "type": "resources",
        "uuid": module_uuid,
        "version": [1, 0, 3],
    }],
}
(OUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
(OUT / "README.md").write_text("""# Forge Solo Bedrock pack

Target Bedrock 26.40–26.70 with Geyser/Floodgate on Minecraft Java 26.3.

## Permanent status HUD

A Bedrock JSON UI override inserts a permanent PLAYER / STATUS panel into the HUD root at the lower-left. It displays class, rank, HP, MP, and TH with proportional text bars; the server refreshes it every half second. The status panel is permanent for Floodgate players; `/skills mana false` cannot hide it. Java players retain their existing HUD toggle.

## Skill loadout, upgrades, and menu

Run `/skills panel` to open the native Cumulus loadout. Its SKILLS page lists every class ability and labels the first three as QUICK casts. Selecting one casts it and reopens the loadout. The UPGRADES page shows current progression and offers cooldown, mana-efficiency, and strength purchases. The MENU page exposes the supported server destinations (waypoints, quests, arcana, class, player menu, return menu, leaderboard, music, and craftsman). Tabs let players move between these pages; closing the form does not affect the permanent status HUD. Run `/skills panel` again to reopen it.

Bedrock JSON UI can render a persistent HUD panel, but a resource-pack HUD button cannot directly invoke arbitrary Fabric server callbacks or open/close a server form. The permanent PLAYER / STATUS panel therefore stays in the HUD, while interactive controls use native Cumulus forms opened by `/skills panel`. The first three skill buttons are quick-cast choices inside the form, not floating touch buttons.

## Build and compatibility

Build with `python3 tools/build_bedrock_pack.py`. The script merges reviewed files from `bedrock-resource-pack-overlay/`, including the HUD root modification. Install the resulting `forge-solo-bedrock-26.3.mcpack` in Geyser's `packs` directory and restart/reload Geyser.

Bedrock JSON UI overrides are client-side and version-sensitive. Verify on the exact Bedrock versions and device families used by players before making the pack mandatory.
""")

textures = OUT / "textures/ui/forge_solo"
textures.mkdir(parents=True)
for source in sorted((JAVA / "textures/gui").glob("*.png")):
    shutil.copy2(source, textures / source.name)
source_icons = JAVA / "textures/gui/icons"
if source_icons.exists():
    bedrock_icons = textures / "icons"
    bedrock_icons.mkdir(parents=True)
    for source in sorted(source_icons.glob("*.png")):
        shutil.copy2(source, bedrock_icons / source.name)

font_source = JAVA / "font/forge_glyphs.png"
if font_source.exists():
    shutil.copy2(font_source, textures / "forge_glyphs.png")

sounds = OUT / "sounds"
sounds.mkdir(parents=True)
for source in sorted((JAVA / "sounds").glob("*.ogg")):
    shutil.copy2(source, sounds / source.name)


def sound_entry(name):
    return {"category": "player", "sounds": [{"name": f"sounds/{name}", "volume": 0.8}]}


sound_defs = {
    "format_version": "1.14.0",
    "sound_definitions": {
        "forge_solo.cast_arcane": sound_entry("cast_arcane"),
        "forge_solo.cast_nature": sound_entry("cast_nature"),
        "forge_solo.cast_radiant": sound_entry("cast_radiant"),
        "forge_solo.cast_shadow": sound_entry("cast_shadow"),
        "forge_solo.impact": sound_entry("impact"),
        "forge_solo.notice": sound_entry("notice"),
    },
}
(sounds / "sound_definitions.json").write_text(json.dumps(sound_defs, indent=2) + "\n")

icon_source = JAVA / "textures/gui/skill_panel.png"
if icon_source.exists():
    shutil.copy2(icon_source, OUT / "pack_icon.png")

# Kafal-converted Bedrock assets live outside OUT because OUT is regenerated on every build.
# Merge the reviewed conversion over generated assets without destroying the source overlay.
if OVERLAY.exists():
    for source in sorted(OVERLAY.rglob("*")):
        if source.is_file():
            relative = source.relative_to(OVERLAY)
            destination = OUT / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, destination)

if ARCHIVE.exists():
    ARCHIVE.unlink()
with zipfile.ZipFile(ARCHIVE, "w", zipfile.ZIP_DEFLATED) as zf:
    for path in sorted(OUT.rglob("*")):
        if path.is_file():
            zf.write(path, path.relative_to(OUT).as_posix())
print(f"created {ARCHIVE}")
print(f"pack uuid {pack_uuid}")
