# Minemas implementation and setup

The Fabric server module now registers `MinemasFabricEntrypoint`. The event is server-authoritative and uses ordinary block interactions, so Java and Geyser/Floodgate Bedrock clients share the same interaction path.

## Commands

- `/minemas` or `/minemas status` — show event state and personal score.
- `/minemas join` — enroll for the current round. Enrollment is required before station interactions count.
- `/minemas leaderboard` — show the top ten personal scores.
- `/minemas party create` — create a party (up to four enrolled players).
- `/minemas party invite <player>` — invite an online enrolled player; acceptance is required and expires after 60 seconds.
- `/minemas party accept` / `decline` — accept or decline a pending invitation.
- `/minemas party leave` — leave a party (owners must transfer ownership or disband).
- `/minemas party transfer <player>` — transfer ownership to a current member.
- `/minemas party disband` — disband and discard that party's current-round score.
- `/minemas party info` — show current party size, owner, and shared score.
- `/minemas party leaderboard` — show the top ten party scores.
- `/minemas rewards` — show the current round's reward snapshot and next-round configuration.
- `/minemas rewards reload` — reload `config/minemas-rewards.properties` for the next round (Fern admin/operator only).
- `/minemas rewards distribute` — retry unpaid rewards after a round ends (Fern admin/operator only).
- `/minemas rewards fund <centavos>` — transfer Tomats from the admin's own wallet into the configured Minemas treasury (Fern admin/operator only).
- `/minemas start [minutes]` — start a fresh round (default 30 minutes; Fern admin/operator only).
- `/minemas pause` — freeze the timer and disable participation (Fern admin/operator only).
- `/minemas resume` — continue with the saved remaining duration (Fern admin/operator only).
- `/minemas stop` — end the round (Fern admin/operator only).
- `/minemas dimension <namespace:id>` — configure the primary event dimension (Fern admin/operator only).
- `/minemas station <type> <id> <x> <y> <z>` — register the block at those coordinates in the current dimension (Fern admin/operator only).

The default event dimension is `minecraft:overworld`. Set the correct identifier before configuring stations if the server's primary overworld uses a custom identifier. Parcel pickup and delivery station IDs must match exactly. Snowglobe IDs may use `plaza_`, `forest_`, `station_`, or `palace_` prefixes to require the corresponding clue.

## Station types

| Activity | Station type | ID |
|---|---|---|
| Parcel Dash | `parcel_pickup` | Route ID such as `north`; five parcels maximum across all routes |
| Parcel Dash | `parcel_delivery` | Must match the pickup route ID; mismatched stalls reject delivery; successful delivery awards 10 points and one light token |
| Snowglobe Search | `snowglobe_clue` | One of `plaza`, `forest`, `station`, or `palace`; reveals that area's clue once per player |
| Snowglobe Search | `snowglobe` | Unique ID for each hidden snowglobe; IDs beginning with an area prefix such as `forest_01` require that area's clue first |
| Gingerbread Workshop | `gingerbread_ingredient` | One of `flour`, `sugar`, `spice`, or `icing` |
| Gingerbread Workshop | `gingerbread_board` | `house` (2 flour, sugar, spice), `cookie` (flour, sugar, icing), or `star` (sugar, spice, icing); consumes exact ingredients |
| Reindeer Route Rally | `reindeer_checkpoint` | Integer `1`, `2`, then `3`; checkpoint 1 starts the timer, checkpoints must be completed in order, and the route expires after 10 minutes. Finishing within 60 seconds earns a 20-point bonus; within 120 seconds earns 10 points. Best time is persisted. |
| Star of Minemas | `star` | Consumes one earned light token per contribution; global announcements trigger at 25, 100, and 250 contributions |

Stations are configured against exact block coordinates. Players interact with the configured block itself. The event rejects station interactions outside the configured event dimension. Parcel and ingredient inventories, clues, snowglobe claims, personal scores, party state, and station definitions are stored in `config/minemas.properties` using an atomic replacement save and UUID keys.

## Current implementation boundary

This is the first playable server-side slice, not the complete seasonal event release:
- Implemented: event lifecycle, cross-dimension announcements, enrollment, UUID progress, persistence, duplicate snowglobe protection, named leaderboard, dimension gating, timed Reindeer Route Rally, route-matched parcel delivery, four clue-gated snowglobe areas, typed gingerbread recipes, and Star contribution milestone announcements.
- Not implemented yet: configured world structures/station placement, richer multi-stage clue chains, player-facing reward receipt/claim UI, event-specific Bedrock UI, and integration tests with live Java and Bedrock clients.
- A successful Gradle/CI build is required before this branch is considered ready to merge. Live server verification is still required after installation.

Do not deploy to the production server until the build is green, station coordinates are surveyed, and a backup is available.


## Lifecycle controls

Administrators can pause and resume a live round with `/minemas pause` and `/minemas resume`. Pausing stores the remaining duration; resuming rebuilds the deadline. Both states are persisted across server restarts. Stations and joining are disabled while paused. If the round deadline has already elapsed when pause or resume is requested, the event is finalized instead of entering or remaining in a zero-duration paused state.

## Party progression implementation

UUID-based parties, four-player membership, 60-second invitations, accept/decline, leave, ownership transfer, disband, shared score, persistence, and a separate party leaderboard are implemented in the current branch. Party membership persists between rounds while party scores reset. Disbanding discards that party's current-round score. Party rewards remain disabled.

### Rules
- A player belongs to at most one party. Only the owner invites or transfers ownership.
- Joining requires an active, unpaused event and an enrolled player in the configured Main World.
- Joining mid-round does not copy personal points into the party score; only future score awards count.
- Leaving does not remove score already earned by the party.
- Invitations are transient and clear on restart or new round.
- Party state is stored with the event's atomic properties save.

### Automated coverage
- Party membership, invitation expiry, member cap, ownership transfer, leave/disband, score persistence, and malformed records.
- Route-matched parcel pickup/delivery and carry limits.
- Typed recipe validation, ingredient consumption, and inventory persistence.
- Malformed inventory counters and capacity limits.
- Reward schedules default disabled, enforce a per-player cap, and persist one payout per UUID/round through TomatLedger idempotency keys.

Reward payout integration now uses the persistent TomatLedger with an idempotency key per round and player. It is disabled by default and creates `config/minemas-rewards.properties` with zero values:
```properties
enabled=false
centavos-per-point=0
max-centavos-per-player=0
funding-account=system:minemas-treasury
```
Fund the configured treasury using `/minemas rewards fund <centavos>`; this transfers from the admin's own wallet and does not mint Tomats. Then set an approved rate and per-player cap, set `enabled=true`, and run `/minemas rewards reload` before starting the next round. The round snapshots the rate, cap, and treasury; payouts debit that funded treasury when the round ends. If a payout is interrupted, an admin can retry with `/minemas rewards distribute` before starting another round. Values are integer centavos (100 = TMT 1.00). No reward amount is preselected by this implementation.

The party, objective, reward-config, and durable payout tests are included in CI. Live Java and Bedrock gameplay verification is outstanding.
