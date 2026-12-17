# Forge Solo iOS Safari PWA

The iOS companion is an installable web app that shares the Android companion's server-side accounts and API.

## Features
- Existing account login and first-time registration with the in-game one-time pairing code.
- Live PLAYER / STATUS dashboard: health, mana, thirst, class, rank and upgrade points.
- Skill casting, server-validated upgrades and allowlisted menu commands.
- Responsive iPhone layout with safe-area spacing and touch-friendly controls.
- Installable from Safari's Add to Home Screen action.
- Static app shell can load offline; live data and actions need internet access.

## iOS limitation
Safari PWAs cannot create Android-style floating overlays or draw over Minecraft Bedrock. iOS provides no public API for a PWA to inject touch controls into another app. The dashboard works while Forge Solo Companion is foregrounded; switching to Minecraft hides it. This is a companion dashboard, not an in-game HUD replacement.

## Hosting
Serve this directory over HTTPS. For the existing Caddy host, publish these files at /opt/fern-server/www/companion/ and add a Caddy route before the existing reverse proxy:

    hud.thronesauth.asia {
        handle_path /app/* {
            root * /opt/fern-server/www/companion
            try_files {path} /index.html
            file_server
        }
        reverse_proxy 127.0.0.1:8765
    }

Open https://hud.thronesauth.asia/app/. Keep port 8765 private behind the TLS proxy. The API origin is currently fixed to https://hud.thronesauth.asia.

## Install on iPhone
1. Open https://hud.thronesauth.asia/app/ in Safari, not an in-app browser.
2. Tap Share, then Add to Home Screen.
3. Enable Open as Web App if iOS offers it, then tap Add.
4. Launch Forge Solo from the Home Screen and sign in with the same account as Android.

For first registration, run /fern companion pair in Minecraft and enter the 8-character code before it expires. Existing accounts do not need another pairing code.

## Session and privacy
- HTTPS is required for account and API requests.
- The bearer token is held in page memory only. Closing or reloading requires signing in again; the account and Minecraft link remain on the server.
- Disconnect revokes the current token through /revoke.
- The service worker caches only static same-origin app files. It does not cache API responses or credentials.
- Passwords, pairing codes and tokens are not written to localStorage, IndexedDB or Cache Storage.
- The iOS PWA does not currently use Face ID / Touch ID as a session gate.

## API
Uses POST /register, POST /login, GET /snapshot, POST /action and POST /revoke. No server JAR changes are required.