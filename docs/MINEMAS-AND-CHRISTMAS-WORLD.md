# Minemas seasonal event and Christmas world expansion

This document records the intended event/world design. It is not a claim that every listed feature is implemented; see the implementation status at the end.

## Scope

- The event is called **Minemas**.
- The event takes place only in the primary overworld (the server's configured main world).
- Every online player receives the event title announcement regardless of their current dimension.
- Only players physically in the main overworld may join, score, or interact with event objectives.
- All five activities support solo participation. UUID-based parties support up to four enrolled players and maintain a separate shared score; objective inventories and personal progress remain individual.
- Event progress and rewards must be tracked by UUID, not player name.
- Participation must not require PvP, item loss, or access to another dimension.
- Event progress must be persisted and duplicate objective claims must be rejected.

## Five activities

### 1. Parcel Dash
A route-based delivery activity. Players collect marked parcels from route-labelled pickup points and deliver them to stalls with the same route ID. Each player's virtual carry inventory is capped at five parcels. Teams may coordinate, but parcels and score remain personal.

### 2. Snowglobe Search
A world exploration activity. A round reveals clues to several hidden snowglobes in the main overworld. Each UUID can claim each clue reward once per round. Teams can share clue-solving, but a single pickup cannot be duplicated by relogging or swapping dimensions.

### 3. Gingerbread Workshop
A virtual crafting activity. Each player gathers typed ingredients and completes one of three recipes at a matching board station. Ingredients are event progress, not valuable survival inventory items; recipe inventories are currently personal rather than shared.

### 4. Reindeer Route Rally
A timed checkpoint course through a marked route in the main overworld. It is a movement and navigation challenge with optional team relay scoring. Checkpoints validate order and use server-side elapsed time; no client-submitted times are trusted. Distance validation between checkpoints is not implemented yet.

### 5. Star of Minemas
A server-wide contribution objective. Players contribute light tokens earned in other activities; each contribution advances the global counter and consumes one personal token. The current prototype announces milestones at 25, 100, and 250 contributions. It does not yet include a staged visual restoration or party token pooling. Optional score-based Tomat payouts debit a separately funded treasury through durable idempotency keys. They remain disabled until an owner funds the treasury and configures the reward rate and cap; the system does not mint currency.

## Event lifecycle and safety

- Admin-controlled start, stop, pause, and status operations.
- Configurable main-world dimension identifier, event plaza, duration, and activity locations.
- A single global announcement uses title/subtitle packets for all online players, regardless of dimension.
- Joining and objective interaction are rejected outside the configured main-world dimension.
- A player changing dimension during an activity pauses their personal objective state; it does not award completion.
- Rewards are bounded, UUID-based, and issued once. No direct valuable survival item drops are required.
- Server restart restores event state and prevents already-claimed rewards from being repeated.
- The event must not alter the protected Christmas dimension or the main world's normal terrain outside configured event structures.

## Christmas world expansion

The repository identifies the protected Christmas test dimension as fern:forge_christmas_test. Keep it protected from ordinary player block edits, item use, and hostile entity loading.

Expand the world with a connected festive district around its existing spawn:
- Grand Christmas tree plaza with gift display and paths.
- Snowy cottage neighborhood with varied rooflines and lit interiors.
- Santa's workshop and toy assembly hall.
- Reindeer stable and sleigh landing platform.
- Gingerbread bakery and candy-cane market.
- Frozen pond skating plaza and warming hut.
- Snow-covered train station and short scenic rail loop.
- Ice palace lookout and aurora terrace.
- Small forest cabins, bridges, lantern trails, and decorative snow sculptures.

Avoid replacing existing builds. New structures should be placed in surveyed empty areas and linked with paths. The target world-border diameter is **100,000 blocks**, centered on the existing world center (normally 0,0): 50,000 blocks from center in each horizontal direction. Do not pre-generate the entire border; generate chunks only as players explore.

## Implementation gates

1. Inspect actual server main-world and Christmas-world identifiers, spawn coordinates, and current world save before placing structures.
2. Implement Minemas in the Fabric server module with tests for dimension gating, UUID reward idempotency, restart persistence, and global announcements.
3. Add world-border configuration/instructions for the Christmas dimension without changing the main-world border.
4. Build and run CI.
5. Validate structure placement on a copy of the Christmas world before touching the live save.
6. Do not deploy automatically; provide a backup-first installation plan.


## Current implementation note

The Fabric event controller now persists pause state and remaining round duration. `/minemas pause` freezes the countdown and disables joining/objective interactions; `/minemas resume` restores the remaining time. This is server-side behavior and still requires Java and Bedrock client validation on a test server.

## Implementation status (verified against current branch)

Implemented in the Fabric prototype: round start/stop/countdown, pause/resume persistence, enrollment, UUID-based personal progress, block-coordinate stations for all five activities, dimension gating, cross-dimension announcements, unique snowglobe claims, clue-gated plaza/forest/station/palace snowglobes, route-matched parcel pickup/delivery, typed gingerbread ingredients and validated recipes, ordered three-checkpoint rally with timeout/speed bonuses/best-time persistence, personal leaderboard, global Star contribution counter with 25/100/250 milestones, and UUID-based four-player parties with expiring invitations, shared scoring, persistence, and a party leaderboard.

Still outstanding: live validation of Java and Geyser/Floodgate Bedrock gameplay; an owner-funded treasury plus approved reward rate and per-player cap (idempotent TomatLedger payout is implemented but disabled by default); complete shared finale/reward presentation; station placement and Christmas structures after inspecting and backing up the selected world save; and dimension-specific 100,000-block border enforcement without changing Main World.

The current objective stations still use configured block interactions and virtual event counters rather than custom Bedrock screens or physical survival-inventory ingredients. The branch is not release-complete and must not be deployed to production.



## Detailed placement plan

See [CHRISTMAS-WORLD-PLACEMENT-PLAN.md](CHRISTMAS-WORLD-PLACEMENT-PLAN.md) for the spawn-relative district layout, compact free schematic candidates, licence restrictions, import checklist, and outstanding world-save validation gates. The plan is design-only; it does not authorize or perform live-world placement.


## Automatic Christmas World generator

The Fabric branch now includes an admin-only code-based generator for the protected `fern:forge_christmas_test` dimension. It uses the recovered spawn anchor `(140, 22, 103)`, checks planned positions before writing, and places original vanilla-block structures in bounded tick batches. Use `/minemas-world preview`, then `/minemas-world generate confirm`, and `/minemas-world status` from inside that dimension. See [CHRISTMAS-WORLD-GENERATOR.md](CHRISTMAS-WORLD-GENERATOR.md). This is source implementation only: exact-version compilation, disposable-save validation, Java/Bedrock verification, and explicit production approval are still required. No live world has been changed.
