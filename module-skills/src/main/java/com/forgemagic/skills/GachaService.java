package com.forgemagic.skills;

import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

/** Server-authoritative gacha rules and lifecycle state. Probabilities use 10,000 units. */
public final class GachaService {
    public static final int WEIGHT_TOTAL = 10_000;
    public static final long ONE_HOUR_MILLIS = 60L * 60L * 1_000L;
    public static final int FIRST_JOIN_ROLLS = 3;

    public enum Outcome {
        ARCANA(5), DIAMOND_ARMOR(4_000), ONE_REROLL(3_500), NETHERITE_ARMOR(1_495),
        TWO_TIMES_SKILL_UPGRADE(500), PERSONAL_SUBWORLD(500);
        private final int weight;
        Outcome(int weight) { this.weight = weight; }
        public int weight() { return weight; }
    }

    /** Persist this record with the player profile; booleans make grants restart-safe. */
    public record PlayerState(boolean firstJoinRollsGranted, boolean hourRollGranted, long connectedMillis,
                              int rollsAvailable) {
        public PlayerState {
            if (connectedMillis < 0 || rollsAvailable < 0) throw new IllegalArgumentException("invalid gacha state");
        }
        public static PlayerState fresh() { return new PlayerState(false, false, 0L, 0); }
    }

    public record Grant(PlayerState state, int rollsGranted, String reason) { }
    public record Roll(Outcome outcome, ArcanaCatalog.Talent arcanaTalent) { }
    public record TenDraw(List<Roll> rolls, PlayerState state) {
        public TenDraw { rolls = List.copyOf(rolls); }
    }

    public static Grant grantFirstJoin(PlayerState state) {
        Objects.requireNonNull(state, "state");
        if (state.firstJoinRollsGranted()) return new Grant(state, 0, "first-join-already-granted");
        return new Grant(new PlayerState(true, state.hourRollGranted(), state.connectedMillis(),
                addRolls(state.rollsAvailable(), FIRST_JOIN_ROLLS)), FIRST_JOIN_ROLLS, "first-join");
    }

    public static Grant recordConnectedPlaytime(PlayerState state, long elapsedMillis) {
        Objects.requireNonNull(state, "state");
        if (elapsedMillis < 0) throw new IllegalArgumentException("elapsedMillis cannot be negative");
        long total = Math.min(Long.MAX_VALUE - state.connectedMillis(), state.connectedMillis() + elapsedMillis);
        if (state.hourRollGranted() || total < ONE_HOUR_MILLIS) {
            return new Grant(new PlayerState(state.firstJoinRollsGranted(), state.hourRollGranted(), total,
                    state.rollsAvailable()), 0, "playtime-recorded");
        }
        return new Grant(new PlayerState(state.firstJoinRollsGranted(), true, total,
                addRolls(state.rollsAvailable(), 1)), 1, "one-hour-playtime");
    }

    public static Roll roll(RandomGenerator random, PlayerState state) {
        Objects.requireNonNull(random, "random");
        Objects.requireNonNull(state, "state");
        if (state.rollsAvailable() < 1) throw new IllegalStateException("no gacha rolls available");
        int draw = random.nextInt(WEIGHT_TOTAL);
        int cursor = 0;
        Outcome selected = Outcome.ARCANA;
        for (Outcome outcome : Outcome.values()) {
            cursor += outcome.weight();
            if (draw < cursor) { selected = outcome; break; }
        }
        ArcanaCatalog.Talent talent = selected == Outcome.ARCANA
                ? ArcanaCatalog.all().get(random.nextInt(ArcanaCatalog.all().size())) : null;
        return new Roll(selected, talent);
    }

    /** Performs exactly ten independent draws and computes the final state atomically. */
    public static TenDraw tenDraw(RandomGenerator random, PlayerState state) {
        Objects.requireNonNull(random, "random");
        Objects.requireNonNull(state, "state");
        if (state.rollsAvailable() < 10) throw new IllegalStateException("ten gacha rolls required");
        List<Roll> rolls = new java.util.ArrayList<>(10);
        int bonusRolls = 0;
        for (int i = 0; i < 10; i++) {
            Roll roll = roll(random, state);
            rolls.add(roll);
            if (roll.outcome() == Outcome.ONE_REROLL) bonusRolls++;
        }
        PlayerState next = new PlayerState(state.firstJoinRollsGranted(), state.hourRollGranted(),
                state.connectedMillis(), addRolls(state.rollsAvailable() - 10, bonusRolls));
        return new TenDraw(rolls, next);
    }

    /** Saturate defensive persisted/admin state rather than wrapping into a negative balance. */
    public static int addRolls(int current, int amount) {
        if (current < 0 || amount < 0) throw new IllegalArgumentException("roll counts cannot be negative");
        return current > Integer.MAX_VALUE - amount ? Integer.MAX_VALUE : current + amount;
    }

    public static PlayerState consumeRoll(PlayerState state) {
        Objects.requireNonNull(state, "state");
        if (state.rollsAvailable() < 1) throw new IllegalStateException("no gacha rolls available");
        return new PlayerState(state.firstJoinRollsGranted(), state.hourRollGranted(), state.connectedMillis(),
                state.rollsAvailable() - 1);
    }

    public static List<Outcome> outcomes() { return List.of(Outcome.values()); }
}
