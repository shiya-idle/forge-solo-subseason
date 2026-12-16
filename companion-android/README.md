# Forge Solo Android Companion

A separate Android application for displaying the Forge Solo HUD over Minecraft Bedrock.

## Current status

This is the first UI scaffold only. It requests Android's overlay permission and draws:
- a persistent bottom-left FERN Status panel;
- a right-side Skill Loadout panel;
- an × close control and a small reopen chip.

The values are placeholders. This scaffold does **not** connect to the Minecraft server, pair an account, cast skills, or perform upgrades yet. Do not treat it as a functional release.

## Build

Open this directory in Android Studio, or run:

```sh
gradle :app:assembleDebug
```

Use JDK 17 or the JDK required by the installed Android Gradle Plugin, with Android SDK platform 36 installed.

## Run

1. Install the debug APK on the Android phone that runs Minecraft Bedrock.
2. Open Forge Solo Companion.
3. Grant **Display over other apps** permission.
4. Start the HUD overlay.
5. Switch to Minecraft Bedrock.

Android may restrict overlays on some screens or by device vendor policy. The HUD is an OS-level overlay, not a native Bedrock UI screen.

## Planned next work

1. Add secure per-player pairing with short-lived credentials.
2. Add a narrow authenticated transport for HUD snapshots and typed actions.
3. Add Fabric-side validation and server-thread dispatch for cast/upgrade requests.
4. Replace placeholder labels with live HP, mana, thirst, class, rank, skill and cooldown state.
5. Add touch controls for skill selection, casting and upgrades.
6. Test overlay touch behavior, scaling, orientation, battery behavior and reconnect handling on the target phone.

Never embed a permanent server secret in the APK. All gameplay actions must be validated by the Fabric server.
