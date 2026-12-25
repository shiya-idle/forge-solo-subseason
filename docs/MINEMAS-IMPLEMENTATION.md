# Minemas implementation and setup

The Fabric server module now registers `MinemasFabricEntrypoint`. The event is server-authoritative and uses ordinary block interactions, so Java and Geyser/Floodgate Bedrock clients share the same interaction path.

## Commands

- `/minemas` or `/minemas status` — show event state and personal score.
- `/minemas join` — enroll for the current round. Enrollment is required before station interactions count.
- `/minemas leaderboard` — show the top ten scores with saved player names (online names take precedence).
- `/minemas start [minutes]` — start a fresh round (default 30 minutes; Fern admin/operator only).
- `/minemas pause` — freeze the timer and disable participation (Fern admin/operator only).
- `/minemas resume` — continue with the saved remaining duration (Fern admin/operator only).
- `/minemas stop` — end the round (Fern admin/operator only).
- `/minemas dimension <namespace:id>` — configure the primary event dimension (Fern admin/operator only).
- `/minemas station <type> <id> <x> <y> <z>` — register the block at those coordinates in the current dimension (Fern admin/operator only).

The default event dimension is `minecraft:overworld`. Set the correct identifier before configuring stations if the server's primary overworld uses a custom identifier.

## Station types

| Activity | Station type | ID |
|---|---|---|
| Parcel Dash | `parcel_pickup` | Any label; players can carry up to five virtual parcels |
| Parcel Dash | `parcel_delivery` | Any label; delivers one carried parcel |
| Snowglobe Search | `snowglobe` | Unique ID for each hidden snowglobe |
| Gingerbread Workshop | `gingerbread_ingredient` | Any label; adds one virtual ingredient |
| Gingerbread Workshop | `gingerbread_board` | Any label; consumes three ingredients to complete a build |
| Reindeer Route Rally | `reindeer_checkpoint` | Integer `1`, `2`, then `3`; checkpoint 1 starts the timer, checkpoints must be completed in order, and the route expires after 10 minutes. Finishing within 60 seconds earns a 20-point bonus; within 120 seconds earns 10 points. Best time is persisted. |
| Star of Minemas | `star` | Any label; consumes one earned light token per contribution |

Stations are configured against exact block coordinates. Players interact with the configured block itself. The event rejects station interactions outside the configured event dimension. Progress and station definitions are stored atomically in `config/minemas.properties` and keyed by player UUID.

## Current implementation boundary

This is the first playable server-side slice, not the complete seasonal event release:
- Implemented: event start/stop/timer, cross-dimension announcements, enrollment, five objective interaction loops, per-UUID score/progress, persistence, duplicate snowglobe protection, named leaderboard display, dimension gating, and a timed three-checkpoint Reindeer Route Rally with persisted best times and speed bonuses.
- Not implemented yet: team/party sharing, reward payout/claim flow, richer clue text and multi-stage delivery routes, event-specific Bedrock UI, and integration tests with live Java and Bedrock clients.
- A successful Gradle/CI build is required before this branch is considered ready to merge. Live server verification is still required after installation.

Do not deploy to the production server until the build is green, station coordinates are surveyed, and a backup is available.


## Lifecycle controls

Administrators can pause and resume a live round with `/minemas pause` and `/minemas resume`. Pausing stores the remaining duration; resuming rebuilds the deadline. Both states are persisted across server restarts. Stations and joining are disabled while paused. If the round deadline has already elapsed when pause or resume is requested, the event is finalized instead of entering or remaining in a zero-duration paused state.
