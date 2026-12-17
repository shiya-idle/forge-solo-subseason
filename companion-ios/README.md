# Forge Solo iOS Safari PWA

The iOS companion shares the Android companion's server-side accounts and API, with an iPhone-sized HUD interface modeled on the Android overlay.

## HUD features
- Compact always-visible HP, Mana and Thirst bars with class and rank.
- Up to three circular quick-skill buttons.
- Floating Settings, Upgrade and Menu shortcuts.
- Independently closable Skill Loadout panel with Skills, Upgrades and Menu tabs; reopen it with the SKILLS chip.
- Layout editor: tap Settings, drag HUD elements, resize the selected element with − / +, then tap DONE. RESET restores the default arrangement.
- Layout preferences are stored locally on the device. Authentication tokens are not persisted.
- Live snapshot refresh every 1.5 seconds; skill casts, upgrades and allowlisted menu commands are server-validated.

## iOS platform limitation
Safari PWAs cannot create Android-style system-wide floating overlays or draw over Minecraft Bedrock. The HUD is interactive while Forge Solo Companion is foregrounded; switching to Minecraft hides it. It recreates the Android design and companion actions, not Android's ability to overlay another app.

## Hosting
Serve this directory over HTTPS. For the existing Caddy host, publish these files at `/opt/fern-server/www/companion/` and add a Caddy route before the existing reverse proxy:

```caddy
hud.thronesauth.asia {
    handle_path /app/* {
        root * /opt/fern-server/www/companion
        try_files {path} /index.html
        file_server
    }
    reverse_proxy 127.0.0.1:8765
}
```

Open `https://hud.thronesauth.asia/app/`. Keep port 8765 private behind the TLS proxy. The API origin is fixed to `https://hud.thronesauth.asia`.

## Install on iPhone
1. Open `https://hud.thronesauth.asia/app/` in Safari.
2. Tap Share, then Add to Home Screen.
3. Enable Open as Web App if iOS offers it, then tap Add.
4. Launch Forge Solo from the Home Screen and sign in with the same account as Android.

For first registration, run `/fern companion pair` in Minecraft and enter the 8-character code before it expires. Existing accounts do not need another pairing code.

## Session and privacy
- HTTPS is required for account and API requests.
- The bearer token is held in page memory only. Closing or reloading requires signing in again; the account and Minecraft link remain on the server.
- Disconnect revokes the current token through `/revoke`.
- The service worker caches static app files only, not API responses or credentials.
- HUD layout preferences use local browser storage; passwords, pairing codes and tokens are not stored there.
- Face ID / Touch ID is not currently used as a PWA session gate.

## API
Uses POST `/register`, POST `/login`, GET `/snapshot`, POST `/action` and POST `/revoke`. No server JAR changes are required.
