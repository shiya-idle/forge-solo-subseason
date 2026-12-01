# Fern gacha and Arcana balance review — 2026-12-02

## Current table

The current table is internally consistent and totals 10,000 weight units:

| Outcome | Weight | Per-draw chance |
|---|---:|---:|
| Arcana talents | 5 | 0.05% |
| Diamond armor | 4,000 | 40.00% |
| One extra reroll | 3,500 | 35.00% |
| Netherite armor | 1,495 | 14.95% |
| Two upgrade points | 500 | 5.00% |
| Personal subworld entitlement | 500 | 5.00% |

The implementation uses an unbiased integer draw from 0 through 9,999, so there is no floating-point boundary error.

## Ten-draw math

Treating Arcana as the grand prize and keeping each draw independent, the chance of at least one Arcana in a ten-draw bundle is:

```text
1 - (1 - 0.0005)^10 = 0.498875%
```

That is approximately **1 in 200 ten-draw bundles**. The chance of missing the grand prize in all ten draws is approximately **99.501125%**. This is genuinely very rare without making the tenth draw secretly more likely.

A specific one of the six talents is approximately 0.008333% per draw, or about 0.0833% to appear at least once in ten independent draws if Arcana talent selection remains uniform. Duplicate Arcana results currently remain possible; because unlocks are stored as a set, duplicates should be converted into a small non-power consolation reward rather than silently disappearing.

## Recommended ten-draw rule

Add a `/gacha ten` bundle only when the player has at least ten rolls:

- Consume exactly ten rolls atomically.
- Use the same table for every draw; do not increase the Arcana odds on draw ten.
- Display all ten results only after the server persists the bundle seed/results.
- Keep the grand-prize chance at 0.498875% per ten-draw bundle.
- Do not add a hard pity guarantee if the design goal is a super-low chance.
- If a duplicate Arcana is rolled, convert it to a bounded consolation reward such as one upgrade point, with a daily cap if needed.
- Keep paid rerolls outside the mod until the authenticated bridge is deployed; never let purchase status alter the random odds.

This avoids misleading players with a “guaranteed grand prize” claim while still making a ten-draw bundle meaningful. If the intended meaning was a guaranteed prize on every tenth draw, that is a different economy and should be explicitly approved before implementation.

## Talent balance

The six Arcana talents are currently modeled as rare unlockable effects separate from the three Mythic class slots, which preserves the requested three-skill limit. The current common effect mappings are conservative, but the following balance controls should be applied before live release:

- Arcana should have longer cooldowns than ordinary Mythic skills or a separate Arcana cooldown pool.
- Crowd-control talents such as Frost Bite and Peerless Tang should have short durations, capped range, and boss/elite resistance.
- Defensive talents such as War God's Rage and Baldy's Might should not stack multiplicatively with upgrade strength or vendor health modifiers.
- Incendiary Attack should not create unbounded fire spread or bypass claim protections.
- Blinding Light should be brief and should not prevent counterplay.
- Use a per-player unlock set and persist results before the reveal so reconnects cannot reroll or duplicate a grand prize.

## Scope conflict to resolve

The requested personal-subworld outcome conflicts with the later instruction to remove subworld gameplay from the public mod. The current implementation records it as a pending entitlement and does not create a world or teleport route. Keep that behavior until the user explicitly restores subworld gameplay.
