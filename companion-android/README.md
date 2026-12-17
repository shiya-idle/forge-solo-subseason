# Forge Solo Android Companion

An Android OS-level overlay for Minecraft Bedrock. It is separate from Bedrock's UI and can remain visible while Minecraft is foregrounded.

## Implemented in this branch

- Compact graphical HP, mana and thirst bars across the top of the screen. They contain no labels or numbers and remain touch-through during normal gameplay.
- A compact three-button skill arc in the lower-right area. Each button casts one of the first three skills supplied by the server.
- Top-right Upgrade and Menu shortcuts open a semi-transparent dark panel on the corresponding tab. The panel includes class, rank, upgrade points, skills and allowlisted server menu commands.
- The Skill Loadout panel can be closed and reopened independently.
- A Settings control opens layout-edit mode. In that mode, the status bars, Skill Loadout panel, Settings control, Upgrade shortcut, Menu shortcut and each quick-skill button can be repositioned. The three quick-skill buttons can also be resized independently.
- Layout positions and quick-skill sizes are stored locally on the device using normalized screen coordinates. Save exits edit mode; Reset restores the default layout.
- In-game one-time pairing command: `/fern companion pair`.
- HTTPS-only Android pairing and API requests.
- Per-install token encrypted with an Android Keystore AES-GCM key.
- The Android Disconnect control revokes the server token before clearing local credentials (use the in-game revoke command if the phone is offline).
- Fabric bridge authenticates snapshot and action requests and dispatches gameplay access to the Minecraft server thread.
- The Fabric bridge binds only to `127.0.0.1:8765`.

## Input limitations

The companion can receive touches only inside its own overlay controls. Touches outside those controls remain available to Bedrock, including camera/look swipes.

Android overlays cannot universally disable or replace Minecraft Bedrock's native touch controls. If you want to avoid overlapping controls, you may need to change Bedrock's touch-control settings manually on the device.

The overlay now includes a customizable virtual joystick, forward-push sprint (plus a hold-to-sprint button), double-tap crouch, a target attack button and a block-break button. These controls send authenticated, typed requests to the Fabric server; the server clamps joystick axes and applies movement through normal entity velocity, while attack and block-break requests use the player's server-side look ray and normal game-mode block breaking. The controls do not inject Android touch gestures. Touchable overlay windows use Android's not-touch-modal and split-touch flags so outside touches can pass through and a second pointer can be routed to Bedrock's camera surface where the device supports split touch. This behavior must still be verified on the target phone. This is a server-mediated control layer, not a native Bedrock input API: movement prediction, touch latency, attack reach and block-breaking behavior still require real-device gameplay testing before it can be considered a full replacement for Bedrock's native controls.

**Gesture-injection finding:** Android's public `AccessibilityService.dispatchGesture()` API cancels any gestures already in progress, including gestures initiated by the user. That makes it unsuitable as a transparent second-finger input path while a player is simultaneously dragging the native Bedrock camera. This branch deliberately does not enable an AccessibilityService or claim that injected joystick gestures can coexist with camera swipes. See the [Android API reference](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#dispatchGesture(android.accessibilityservice.GestureDescription,android.accessibilityservice.AccessibilityService.GestureResultCallback,android.os.Handler)).

Device-level testing is still required. Android overlay scaling, vendor restrictions, touch behavior, reconnect behavior and real gameplay actions have not yet been validated on the target phone.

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
4. The code expires after 5 minutes and can be used once. A new pairing replaces the previous companion session for that player.
5. The bridge returns a random bearer token. The app encrypts it using Android Keystore.
6. The app polls `GET /snapshot` and sends typed actions to `POST /action`.

The current bridge keeps pairing codes and bearer tokens in memory. Tokens expire after 12 hours and are invalidated when the server stops or restarts; pair again after a restart. Use `/fern companion revoke` in game to revoke the current companion session immediately. Pairing attempts and action requests are rate limited. Gameplay actions are restricted to skill casts, upgrades and allowlisted commands; the Fabric server remains authoritative for class access, mana, cooldowns and upgrade points.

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
6. Tap Settings to enter layout-edit mode. Drag the Skill Loadout header, top shortcuts or individual skill buttons to customize the layout. Use +/− to resize the selected element, Save to finish, or Reset to restore defaults.

Android may restrict overlays on some screens or by device-vendor policy. The HUD is an Android OS-level overlay, not a native Bedrock screen. The Status bars are visible during normal play; the Skill Loadout panel can be closed and reopened independently.
