package com.forgemagic.skills;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Pure weekly leaderboard rules; persistence and server identity remain platform-owned. */
public final class WeeklyPlaytimeService {
    public static final int FIRST_PLACE_ROLLS = 5;
    public static final int SECOND_AND_THIRD_ROLLS = 3;

    private WeeklyPlaytimeService() { }

    /** ISO date for the Monday starting the UTC leaderboard week. */
    public static String weekKey(Instant instant) {
        return instant.atZone(ZoneOffset.UTC).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toString();
    }

    public record Entry(UUID playerId, String displayName, long activeMillis) {
        public Entry {
            if (playerId == null || activeMillis < 0) throw new IllegalArgumentException("invalid weekly entry");
            displayName = displayName == null || displayName.isBlank() ? playerId.toString() : displayName;
        }
    }

    public record Reward(UUID playerId, int place, int rolls) { }

    public static List<Entry> ranked(List<Entry> entries) {
        return entries.stream()
                .filter(entry -> entry.activeMillis() > 0)
                .sorted(Comparator.comparingLong(Entry::activeMillis).reversed()
                        .thenComparing(Entry::displayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(entry -> entry.playerId().toString()))
                .toList();
    }

    public static List<Reward> rewards(List<Entry> entries) {
        List<Entry> ranked = ranked(entries);
        return ranked.stream().limit(3).map(entry -> {
            int place = ranked.indexOf(entry) + 1;
            int rolls = place == 1 ? FIRST_PLACE_ROLLS : SECOND_AND_THIRD_ROLLS;
            return new Reward(entry.playerId(), place, rolls);
        }).toList();
    }
}
