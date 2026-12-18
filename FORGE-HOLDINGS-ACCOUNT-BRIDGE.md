# Forge Holdings account-link bridge (Fabric)

This document covers the Fabric-side receiver for the ReadySpace website account system.

## Requirements

- Forge Solo Subseason Fabric mod for Minecraft 26.3, Java 25+.
- The Forge Holdings website deployed with its account database and Fern Control Agent configured.
- Floodgate installed alongside Geyser for Bedrock account verification. Java linking does not require Floodgate.
- HTTPS outbound access from the Minecraft server to `forgeholdings.name`.

## What changed

- Added `FernAccountLinkBridge` as a Fabric server entrypoint.
- Adds `/fern link <code>` to the existing Fern command root.
- Reads the player's UUID and profile name from the authenticated server session.
- For Floodgate players, reads the Bedrock Gamertag and XUID from the Floodgate player object. It never accepts identity values as command arguments.
- Signs the exact website callback body with HMAC-SHA256 and a fresh timestamp and nonce.
- Sends the callback asynchronously with HTTPS certificate verification and short timeouts.
- Does not run whitelist commands locally. The website verifies the challenge and asks the Fern Control Agent to update the allowlist.

## Server configuration

On first start, the mod creates:

`config/fern-account-bridge.properties`

It is created disabled by default:

```properties
enabled=false
endpoint=https://forgeholdings.name/api.php?action=server-verify
secret=
```

After the website is deployed and tested, generate one new 64-character random hex secret on a trusted terminal:

```bash
openssl rand -hex 32
```

Put the exact same secret in both locations:
- ReadySpace private `fern-config.php`: `account_link_secret`
- Minecraft server `config/fern-account-bridge.properties`: `secret`

Keep the value private. Do not paste it into chat, commit it, or put it in the website's public directory.

Only after the website's database, SMTP, HTTPS Fern Control Agent connection, and account callback have been tested, change `enabled=true` in the server properties file and set `account_link_bridge_enabled => true` in the private ReadySpace config. Restart the Fabric server after changing the server properties.

## Build

From the repository root:

```bash
./gradlew :platform-fabric:build
```

The server mod JAR is produced in:

`platform-fabric/build/libs/forge-solo-subseason-0.1.0-SNAPSHOT.jar`

Install that JAR in the Fabric server's `mods/` directory and restart. Keep the existing server bundle and make a backup before replacing the current mod.

## Bedrock identity note

Bedrock linking requires Floodgate. The website resolves the Bedrock UUID through GeyserMC and obtains the actual XUID from the official GeyserMC XUID endpoint. The Fabric callback sends the XUID as a 16-character hexadecimal value, matching the website's stored representation. See the [GeyserMC XUID API documentation](https://geysermc.org/wiki/api/api.geysermc.org/global-api-web-api-xbox-controller-get-xuid-v-2/).

The Floodgate username prefix configured in Geyser/Floodgate must match `bedrock_username_prefix` in the ReadySpace private config.

## Verification checklist

1. Confirm the website account database and SMTP are operational.
2. Confirm Owner Panel reports the Fern Control Agent online.
3. Confirm the website reports linking disabled until both bridge feature flags are enabled.
4. Test Java with a verified email account. Generate a code, join as that Java account, and run `/fern link <code>`.
5. Confirm only that exact Java UUID/name is added to the whitelist.
6. Test Bedrock with a Floodgate player and confirm the XUID and Floodgate UUID match the website identity record.
7. Test expired, reused, wrong-edition, mismatched-name, and mismatched-UUID codes. They must all fail without adding a whitelist entry.
8. Test Owner Panel revoke and restore.
9. Only then enable the bridge for normal use.

If Floodgate is missing or cannot return the live XUID, Bedrock linking must fail closed. Never substitute a player-supplied XUID or infer an XUID from a UUID.
