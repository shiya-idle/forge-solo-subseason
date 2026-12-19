# Forge Solo Native iOS Companion

A native SwiftUI iPhone app that shares the existing Forge Solo account and authenticated HTTPS API. The Safari PWA in `companion-ios/` remains available as a fallback.

## Features
- Sign in or first-time account registration with the same account used by Android and the Safari PWA.
- First-time pairing with the one-use code from `/fern companion pair`.
- Live PLAYER / STATUS dashboard with health, mana, thirst, class, rank and upgrade points.
- Skills, server-validated upgrades and the same allowlisted Minecraft menu commands.
- Face ID-protected bearer token in the iOS Keychain; no token in UserDefaults or app preferences.
- Background Live Activity and Dynamic Island status for class, rank, health, mana and thirst, when enabled by iOS.
- Basic layout customization for the status panel and menu actions.
- HTTPS-only API calls to `https://hud.thronesauth.asia`.

## Platform limitation
iOS does not provide a public Android-style system-wide overlay API. The native app cannot draw floating controls over Minecraft Bedrock or inject touches into it. Live Activities and Dynamic Island can show a limited status summary, but they are not a persistent interactive skill HUD. Open the companion app to cast skills, upgrade or run menu actions.

## Build with Xcode
Install Xcode and XcodeGen, then from this directory run:

```sh
brew install xcodegen
xcodegen generate
open ForgeSolo.xcodeproj
```

Select the ForgeSolo scheme and an iPhone device/simulator. Set your Apple development team under Signing & Capabilities before installing on a physical iPhone. Live Activities require a supported iOS version/device and must be enabled in iOS settings.

## Account setup
1. For first-time registration, join Minecraft and run `/fern companion pair`.
2. Enter the 8-character code before its five-minute expiry and create the account.
3. Existing accounts sign in with the same email/password; no new pairing code is needed.
4. Face ID is used to protect the locally saved session. If biometric enrollment changes or the Keychain item becomes unavailable, sign in again.

## Security and behavior
- API base URL is fixed to the HTTPS host; no custom insecure endpoint.
- Tokens are stored in Keychain with `biometryCurrentSet` access control and device-only accessibility.
- The app uses an ephemeral URLSession configuration and does not persist API responses.
- Disconnect revokes the server token before deleting the local Keychain item.
- The Fabric server remains authoritative for gameplay state and validates every action.
- The PWA is unchanged and remains the browser fallback.

## Live Activity
The app starts a local Live Activity after receiving a player snapshot and refreshes it periodically. It does not use push notifications. iOS may pause, limit or dismiss Live Activities according to system policy; the app remains the source of current live gameplay data.
