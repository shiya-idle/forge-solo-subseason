package com.forgemagic.mobs;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AfkKickPolicyTest {
    @Test
    void warnsAtFourMinutesAndKicksAtFiveMinutesOnce() {
        var policy = new AfkKickPolicy();
        UUID player = UUID.randomUUID();
        policy.join(player, 0L);
        assertEquals(AfkKickPolicy.Decision.ACTIVE, policy.observe(player, 239_999L));
        assertEquals(AfkKickPolicy.Decision.WARN, policy.observe(player, 240_000L));
        assertEquals(AfkKickPolicy.Decision.ACTIVE, policy.observe(player, 299_999L));
        assertEquals(AfkKickPolicy.Decision.KICK, policy.observe(player, 300_000L));
        assertEquals(AfkKickPolicy.Decision.ACTIVE, policy.observe(player, 301_000L));
    }

    @Test
    void activityResetsWarningAndKickClock() {
        var policy = new AfkKickPolicy();
        UUID player = UUID.randomUUID();
        policy.join(player, 0L);
        assertEquals(AfkKickPolicy.Decision.WARN, policy.observe(player, 240_000L));
        policy.activity(player, 250_000L);
        assertEquals(AfkKickPolicy.Decision.ACTIVE, policy.observe(player, 489_999L));
        assertEquals(AfkKickPolicy.Decision.KICK, policy.observe(player, 550_000L));
    }
}
