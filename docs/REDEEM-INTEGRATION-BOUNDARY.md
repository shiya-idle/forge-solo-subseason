# Fern redeem integration boundary

The Discord bot and website can generate and store approved one-time codes, but the Minecraft mod must not trust a code merely because a player typed it. The current approved-code records live in the Discord/ReadySpace purchase workflow, while the Minecraft server has no authenticated database/API client configured.

## Current state

- Discord staff approval requires a payment screenshot and generates one code.
- The website stores payment proof and a five-day expiry, but does not issue a code.
- The Minecraft mod now contains the gacha reward engine and persists player state, but it does **not** consume purchase codes automatically.
- A code must not be accepted through chat, a client packet, a public JSON file, or an untrusted HTTP endpoint.
- The removed subworld gameplay remains removed. A personal-subworld purchase cannot silently recreate it.

## Required production contract

Choose one authenticated server-side bridge before enabling `/redeem`:

1. **Shared ReadySpace database:** the Fabric server uses a restricted read/write database identity over a private network path. A transaction selects an approved, unredeemed code bound to the requesting Minecraft identity, marks it redeemed, and inserts an idempotent fulfillment record. The code, player identity, product, and redemption transaction must be checked in the same transaction.
2. **Private HTTPS redeem service:** the Minecraft server calls a private endpoint through the Fern Control Agent or a tunnel. Requests use HMAC signatures with timestamp, nonce, method, path, and body. The service validates the approved code and identity, atomically marks it redeemed, and returns a product-specific reward instruction. Replay, timeout, and duplicate redemption must be rejected.

The browser and Discord bot must never send a code directly to a public Minecraft command endpoint, and the database password or HMAC secret must never enter a mod JAR, website JavaScript bundle, Discord message, or repository.

## Product fulfillment rules

- `gacha`: add one gacha roll only after the atomic redemption succeeds.
- `tp_monthly`: add a server-side expiry entitlement only after the server's approved teleport policy is explicitly enabled. It must not bypass claims, combat restrictions, or removed-world policy.
- `subworld`: hold as a pending entitlement until a future design explicitly restores subworld gameplay. Do not create or teleport to a removed subworld from a purchase code.

Until one of the authenticated contracts is deployed and tested against ReadySpace/EC2, the mod should report redemption as unavailable rather than issue a false success. End-to-end acceptance testing must cover approval, exact-player binding, expired/duplicate codes, concurrent redemption, disconnect/retry, and reward persistence.
