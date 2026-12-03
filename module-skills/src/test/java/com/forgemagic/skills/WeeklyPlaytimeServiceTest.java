package com.forgemagic.skills;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeeklyPlaytimeServiceTest {
    @Test
    void weekStartsOnMondayUtc() {
        assertEquals("2026-11-30", WeeklyPlaytimeService.weekKey(Instant.parse("2026-12-03T17:00:00Z")));
        assertEquals("2026-11-30", WeeklyPlaytimeService.weekKey(Instant.parse("2026-11-30T00:00:00Z")));
        assertEquals("2026-12-07", WeeklyPlaytimeService.weekKey(Instant.parse("2026-12-07T00:00:00Z")));
    }

    @Test
    void ranksByActiveTimeThenNameThenUuidAndRewardsTopThree() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID b = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID c = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID d = UUID.fromString("00000000-0000-0000-0000-000000000004");
        List<WeeklyPlaytimeService.Entry> entries = List.of(
                new WeeklyPlaytimeService.Entry(d, "D", 1_000),
                new WeeklyPlaytimeService.Entry(c, "C", 2_000),
                new WeeklyPlaytimeService.Entry(b, "B", 2_000),
                new WeeklyPlaytimeService.Entry(a, "A", 3_000));
        assertEquals(List.of(a, b, c, d), WeeklyPlaytimeService.ranked(entries).stream()
                .map(WeeklyPlaytimeService.Entry::playerId).toList());
        assertEquals(List.of(5, 3, 3), WeeklyPlaytimeService.rewards(entries).stream()
                .map(WeeklyPlaytimeService.Reward::rolls).toList());
    }
}
