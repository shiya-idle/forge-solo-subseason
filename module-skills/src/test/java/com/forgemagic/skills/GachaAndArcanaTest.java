package com.forgemagic.skills;

import org.junit.jupiter.api.Test;

import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

class GachaAndArcanaTest {
    @Test
    void arcanaHasExactlySixSeparateTalents() {
        assertEquals(6, ArcanaCatalog.all().size());
        assertEquals(2, ArcanaCatalog.forArcana(ArcanaCatalog.Arcana.FLAME).size());
        assertEquals(2, ArcanaCatalog.forArcana(ArcanaCatalog.Arcana.FROST).size());
        assertEquals(2, ArcanaCatalog.forArcana(ArcanaCatalog.Arcana.LIGHT).size());
        assertEquals(3, ContentCatalog.routeSkills(com.forgemagic.api.ClassId.HEALER).size());
    }

    @Test
    void firstJoinAndOneHourGrantsAreIdempotent() {
        var first = GachaService.grantFirstJoin(GachaService.PlayerState.fresh());
        assertEquals(3, first.rollsGranted());
        var repeated = GachaService.grantFirstJoin(first.state());
        assertEquals(0, repeated.rollsGranted());
        var beforeHour = GachaService.recordConnectedPlaytime(first.state(), GachaService.ONE_HOUR_MILLIS - 1);
        assertEquals(0, beforeHour.rollsGranted());
        var hour = GachaService.recordConnectedPlaytime(beforeHour.state(), 1);
        assertEquals(1, hour.rollsGranted());
        assertEquals(0, GachaService.recordConnectedPlaytime(hour.state(), 10_000).rollsGranted());
    }

    @Test
    void probabilityWeightsSumToOneHundredPercent() {
        assertEquals(GachaService.WEIGHT_TOTAL,
                GachaService.outcomes().stream().mapToInt(GachaService.Outcome::weight).sum());
    }

    @Test
    void rollConsumesSeparatelyAndArcanaCarriesTalent() {
        var state = new GachaService.PlayerState(true, false, 0, 1);
        var roll = GachaService.roll(new FixedRandom(0), state);
        assertEquals(GachaService.Outcome.ARCANA, roll.outcome());
        assertNotNull(roll.arcanaTalent());
        assertEquals(0, GachaService.consumeRoll(state).rollsAvailable());
    }

    @Test
    void tenDrawConsumesExactlyTenAndKeepsArcanaRarePerDraw() {
        var state = new GachaService.PlayerState(true, false, 0, 10);
        var bundle = GachaService.tenDraw(new FixedRandom(0), state);
        assertEquals(10, bundle.rolls().size());
        assertEquals(0, bundle.state().rollsAvailable());
        assertTrue(bundle.rolls().stream().allMatch(roll -> roll.outcome() == GachaService.Outcome.ARCANA));
    }

    @Test
    void tenDrawRejectsPartialBundlesWithoutChangingInputState() {
        var state = new GachaService.PlayerState(true, false, 0, 9);
        assertThrows(IllegalStateException.class, () -> GachaService.tenDraw(new FixedRandom(0), state));
        assertEquals(9, state.rollsAvailable());
    }

    @Test
    void rollGrantsSaturateInsteadOfWrappingNegative() {
        assertEquals(Integer.MAX_VALUE, GachaService.addRolls(Integer.MAX_VALUE, 5));
        assertEquals(8, GachaService.addRolls(5, 3));
        assertThrows(IllegalArgumentException.class, () -> GachaService.addRolls(-1, 1));
    }

    private record FixedRandom(int value) implements RandomGenerator {
        @Override public int nextInt(int bound) { return Math.floorMod(value, bound); }
        @Override public long nextLong() { return value; }
        @Override public long nextLong(long bound) { return Math.floorMod(value, (int) bound); }
    }
}
