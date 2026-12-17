# Forge Solo Android Companion

An Android OS-level overlay for Minecraft Bedrock. It is separate from Bedrock's UI and can remain visible while Minecraft is foregrounded.

## Implemented in this branch

- Compact graphical HP, mana and thirst bars across the top of the screen. They contain no labels or numbers and remain touch-through during normal gameplay.
- A compact three-button skill arc in the lower-right area. Each button casts one of the first three skills supplied by the server.
- Top-right Upgrade and Menu shortcuts open a semi-transparent dark panel on the corresponding tab. The panel includes class, rank, upgrade points, skills and allowlisted server menu commands.
- The Skill Loadout panel can be closed and reopened independently.
- A Settings control opens layout-edit mode. In that mode, the status bars, Skill Loadout panel, Settings control, Upgrade shortcut, Menu shortcut and each quick-skill button can be repositioned. The three quick-skill buttons can also be resized independently.
- Layout positions and quick-skill sizes are stored locally on the device using normalized screen coordinates. Save exits edit mode; Reset restores the default layout.
- First-time account linking uses the in-game one-time command: `/fern companion pair`. Subsequent logins and app reinstalls do not require a new code.
- HTTPS-only Android pairing and API requests.
- Email/password accounts backed by a persistent SQLite database on the Minecraft server; passwords are PBKDF2-HMAC-SHA256 hashed with per-account random salts.
- One Minecraft UUID can be linked to only one account, and one account can be linked to only one Minecraft UUID.
- Long-lived opaque sessions are stored as SHA-256 token hashes in the server database; reinstalling the APK loses the local token but not the account link.
- The app requires Android biometric/device-credential authentication when unlocking an existing saved session. Reinstalling removes local app/Keystore data, so sign in with email/password and authenticate again.
- The Android Disconnect control revokes the server token before clearing local credentials (use the in-game revoke command if the phone is offline).
- Fabric bridge authenticates snapshot and action requests and dispatches gameplay access to the Minecraft server thread.
- The Fabric bridge binds only to `127.0.0.1:8765`.

## Input limitations

The companion can receive touches only inside its own overlay controls. Touches outside those controls remain available to Bedrock, including camera/look swipes.

Android overlays cannot universally disable or replace Minecraft Bedrock's native touch controls. If you want to avoid overlapping controls, you may need to change Bedrock's touch-control settings manually on the device.

The companion HUD intentionally leaves movement and combat input to Minecraft Bedrock. The joystick, attack, break, run and crouch overlay controls are omitted. Skill buttons, status bars, Settings, Upgrade, Menu and the Skill Loadout panel remain available. Touchable overlay windows use Android's not-touch-modal and split-touch flags so outside touches can pass through to Bedrock, including camera/look swipes.

**Gesture-injection finding:** Android's public `AccessibilityService.dispatchGesture()` API cancels gestures already in progress, including user gestures. The companion does not enable an AccessibilityService or inject gestures into Bedrock.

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

## Account registration and login

1. For the first registration only, join Minecraft and run `/fern companion pair`.
2. Enter the HTTPS base URL, email, password (10–128 characters) and one-time code, then choose **Create account and link Minecraft**.
3. The server creates the account and permanently binds it to that Floodgate/player UUID. Email verification is disabled for now.
4. Later, including after uninstall/reinstall, enter the same email and password and choose **Log in**. No new Minecraft code is needed.
5. Android prompts for fingerprint, face unlock or the device screen lock to unlock the app session. After reinstalling, this local biometric gate must be set up again by signing in and authenticating on the device.

The SQLite database is stored at `config/forge-companion/accounts.db` on the server. Back up the database together with the server's other persistent data. Do not put it in a temporary directory or delete it when updating the mod. The server never stores plaintext passwords or raw bearer tokens.

## Pairing and API behavior

1. Start the Minecraft server with this Fabric mod installed.
2. In game, run `/fern companion pair`.
3. Enter the server's HTTPS base URL and the displayed one-time code in the Android app.
4. The code expires after 5 minutes and can be used once. A new pairing replaces the previous companion session for that player.
5. The bridge returns a random bearer token. The app encrypts it using Android Keystore.
6. The app polls `GET /snapshot` and sends typed actions to `POST /action`.

The bridge keeps only pending first-registration codes in memory. Account records and hashed bearer sessions persist in SQLite across server restarts and mod updates. Sessions expire after one year. The app's **Disconnect this device** action revokes its current session; `/fern companion revoke` revokes all sessions for that Minecraft player. Login and registration attempts are rate limited. Gameplay actions are restricted to skill casts, upgrades and allowlisted commands; the Fabric server remains authoritative for class access, mana, cooldowns and upgrade points.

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
3. For first-time account creation, run `/fern companion pair` in Minecraft and enter the code. Existing users simply log in with email and password.
4. Grant **Display over other apps** permission.
5. Start the HUD overlay and switch to Minecraft Bedrock.
6. Tap Settings to enter layout-edit mode. Drag the Skill Loadout header, top shortcuts or individual skill buttons to customize the layout. Use +/− to resize the selected element, Save to finish, or Reset to restore defaults.

Android may restrict overlays on some screens or by device-vendor policy. The HUD is an Android OS-level overlay, not a native Bedrock screen. The Status bars are visible during normal play; the Skill Loadout panel can be closed and reopened independently.
