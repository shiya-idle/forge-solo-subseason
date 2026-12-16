# Forge Solo Android Companion

An Android OS-level overlay for the Bedrock player HUD. It is separate from Minecraft Bedrock's UI and is intended to remain visible while Minecraft is foregrounded.

## Implemented in this branch

- Persistent bottom-left PLAYER / STATUS panel with live HP, mana and thirst values. The status overlay is transparent and non-touchable so Minecraft keyboard and gameplay touches pass through it.
- Smaller, translucent right-side Skill Loadout panel with class, rank, upgrade points and class skills. Skills are the default tab; Upgrades and Menu are separate tabs.
- Skill touch actions, separate cooldown/mana/strength upgrade controls, and a Menu tab with buttons for allowlisted mod command roots such as waypoints, quests, gacha, arcana, class, return, leaderboard, music and craftsman.
- Independently closeable Skill Loadout panel with a SKILLS reopen chip; skill data is re-rendered from the latest snapshot when reopened.
- In-game one-time pairing command: `/fern companion pair`.
- HTTPS-only Android pairing and API requests.
- Graphical HP, mana and thirst progress bars; enlarged touch targets for skill and upgrade controls.
- The Android Disconnect control revokes the server token before clearing local credentials (use the in-game revoke command if the phone is offline).
- Per-install token encrypted with an Android Keystore AES-GCM key.
- Fabric bridge authenticates snapshot and action requests and dispatches gameplay access to the Minecraft server thread.
- The Fabric bridge binds only to `127.0.0.1:8765`.

This is an implementation in progress. CI builds and device-level testing are still required before treating it as a release. Android overlay scaling, vendor restrictions, touch behavior, reconnect behavior and real gameplay actions have not yet been validated on the target phone.

## Secure network setup

The Fabric bridge intentionally listens on loopback only. **Do not open TCP port 8765 to the internet and do not change the bridge to bind to 0.0.0.0.**

Put a TLS reverse proxy or private HTTPS tunnel on the Minecraft host in front of `127.0.0.1:8765`. The Android app accepts HTTPS URLs only and does not follow redirects. Example Caddy site configuration when you have a DNS name pointing to the host:

```caddy
hud.example.com {
    reverse_proxy 127.0.0.1:8765
}
```

Use your own hostname; the example is not a configured endpoint. The Android phone must be able to reach that HTTPS hostname. A private mesh VPN with HTTPS serving is also suitable.

## Pairing and API behavior

1. Start the Minecraft server with this Fabric mod installed.
2. In game, run `/fern companion pair`.
3. Enter the server's HTTPS base URL and the displayed one-time code in the Android app.
4. The code expires after 90 seconds and can be used once. A new pairing replaces the previous companion session for that player.
5. The bridge returns a random bearer token. The app encrypts it using Android Keystore.
6. The app polls `GET /snapshot` and sends typed actions to `POST /action`.

The current bridge keeps pairing codes and bearer tokens in memory. Tokens expire after 12 hours and are invalidated when the server stops or restarts; pair again after a restart. Use `/fern companion revoke` in game to revoke the current companion session immediately. Pairing attempts and action requests are rate limited. Gameplay actions are restricted to `cast` and `upgrade`; the Fabric server remains authoritative for class access, mana, cooldowns and upgrade points.

Never embed a permanent shared secret in the APK. Do not expose the loopback HTTP listener directly.

## Build

Open this directory in Android Studio, or run:

```sh
gradle :app:assembleDebug
```

Use JDK 17, Android SDK platform 36 and Android build-tools 36.0.0. The GitHub Actions workflow builds a debug APK artifact.

## Run

1. Install the debug APK on the Android phone running Minecraft Bedrock.
2. Open Forge Solo Companion and enter the HTTPS server URL.
3. In Minecraft, run `/fern companion pair` and enter the one-time code in the app.
4. Grant **Display over other apps** permission.
5. Start the HUD overlay and switch to Minecraft Bedrock.

Android may restrict overlays on some screens or by device-vendor policy. The HUD is an Android OS-level overlay, not a native Bedrock screen. The Status panel is designed to stay visible; the Skill Loadout panel can be closed and reopened independently.
