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
| Parcel Dash | `parcel_pickup` | Route ID such as `north`; five parcels maximum across all routes |
| Parcel Dash | `parcel_delivery` | Must match the pickup route ID; mismatched stalls reject delivery; successful delivery awards 10 points and one light token |
| Snowglobe Search | `snowglobe_clue` | One of `plaza`, `forest`, `station`, or `palace`; reveals that area's clue once per player |
| Snowglobe Search | `snowglobe` | Unique ID for each hidden snowglobe; IDs beginning with an area prefix such as `forest_01` require that area's clue first |
| Gingerbread Workshop | `gingerbread_ingredient` | One of `flour`, `sugar`, `spice`, or `icing` |
| Gingerbread Workshop | `gingerbread_board` | `house` (2 flour, sugar, spice), `cookie` (flour, sugar, icing), or `star` (sugar, spice, icing); consumes exact ingredients |
| Reindeer Route Rally | `reindeer_checkpoint` | Integer `1`, `2`, then `3`; checkpoint 1 starts the timer, checkpoints must be completed in order, and the route expires after 10 minutes. Finishing within 60 seconds earns a 20-point bonus; within 120 seconds earns 10 points. Best time is persisted. |
| Star of Minemas | `star` | Consumes one earned light token per contribution; global announcements trigger at 25, 100, and 250 contributions |

Stations are configured against exact block coordinates. Players interact with the configured block itself. The event rejects station interactions outside the configured event dimension. Progress and station definitions are stored atomically in `config/minemas.properties` and keyed by player UUID.

## Current implementation boundary

This is the first playable server-side slice, not the complete seasonal event release:
- Implemented: event lifecycle, cross-dimension announcements, enrollment, UUID progress, persistence, duplicate snowglobe protection, named leaderboard, dimension gating, timed Reindeer Route Rally, route-matched parcel delivery, four clue-gated snowglobe areas, typed gingerbread recipes, and Star contribution milestone announcements.
- Not implemented yet: configured world structures/station placement, richer multi-stage clue chains, reward payout/claim flow, event-specific Bedrock UI, and integration tests with live Java and Bedrock clients.
- A successful Gradle/CI build is required before this branch is considered ready to merge. Live server verification is still required after installation.

Do not deploy to the production server until the build is green, station coordinates are surveyed, and a backup is available.


## Lifecycle controls

Administrators can pause and resume a live round with `/minemas pause` and `/minemas resume`. Pausing stores the remaining duration; resuming rebuilds the deadline. Both states are persisted across server restarts. Stations and joining are disabled while paused. If the round deadline has already elapsed when pause or resume is requested, the event is finalized instead of entering or remaining in a zero-duration paused state.

## Party progression design (next implementation slice)

Party progression is not implemented yet. The first safe implementation should be limited to event-round membership and shared score, without changing TomatLedger or issuing rewards.

### Membership rules
- A party has one owner UUID and at most 4 members total (owner included).
- A player may belong to only one party at a time.
- The owner invites an online player by UUID-backed server player reference; the target must explicitly accept.
- Invitations are in-memory and expire after 60 seconds. Restart clears pending invitations.
- Owners can transfer ownership to an existing member or disband the party. Any member can leave.
- A player cannot invite themselves, invite a player already in a party, or join while an event round is inactive.
- Party commands and all membership changes are server-authoritative. Player names are display-only; UUIDs are the identity key.

### Shared scoring rules
- Each objective continues to update the participant's personal progress exactly as it does now.
- Every score award is also added once to that participant's current party score at the same server-side award point.
- A player joining a party mid-round contributes only future score; previous personal score is not retroactively copied.
- Leaving a party does not remove points already earned by that party. This avoids score manipulation by repeatedly changing membership.
- Party score is separate from personal score and does not mint currency or items.
- Leaderboard output should show personal and party standings separately, with stable tie-breaking by UUID.

### Persistence and restart behavior
- Persist party ID, owner UUID, member UUIDs, and current-round shared score in the same atomic event-state write.
- On load, reject malformed parties, duplicate memberships, missing owners, and parties over the member cap; never guess ownership from player names.
- At a new round, reset party scores but retain valid party membership.
- Disbanding explicitly discards the party's current-round score; it is never transferred to another party.

### Automated tests added
- Membership uniqueness, owner/member caps, invite expiry, accept/decline, leave, transfer, and disband.
- Shared score awarded exactly once for each objective and not retroactively on join.
- Membership and scores survive restart; malformed persisted records fail closed.
- Personal progress remains unchanged when party membership changes.
- Java and Geyser/Floodgate Bedrock players use the same server-side command path.

The party and objective models have unit coverage, but a successful CI run and live Java/Bedrock test session are still required.\n\nThis specification intentionally does not define event rewards. Reward amounts, funding source, and one-time claim records must be designed against the existing ledger before any payout implementation.
