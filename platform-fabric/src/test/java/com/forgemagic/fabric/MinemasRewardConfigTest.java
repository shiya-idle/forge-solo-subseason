package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class MinemasRewardConfigTest {
    @Test
    void rewardsAreDisabledAndZeroFundedByDefault() {
        MinemasRewardConfig config = MinemasRewardConfig.from(new Properties());
        assertFalse(config.enabled());
        assertEquals(0, config.amountForScore(100));
    }

    @Test
    void scoreRewardsAreCappedPerPlayer() {
        Properties properties = new Properties();
        properties.setProperty("enabled", "true");
        properties.setProperty("centavos-per-point", "25");
        properties.setProperty("max-centavos-per-player", "1000");
        properties.setProperty("funding-account", "system:minemas-treasury");

        MinemasRewardConfig config = MinemasRewardConfig.from(properties);
        assertTrue(config.enabled());
        assertEquals("system:minemas-treasury", config.fundingAccount());
        assertEquals(250, config.amountForScore(10));
        assertEquals(1000, config.amountForScore(100));
    }

    @Test
    void disabledAndInvalidSchedulesNeverPay() {
        Properties disabled = new Properties();
        disabled.setProperty("enabled", "false");
        disabled.setProperty("centavos-per-point", "50");
        disabled.setProperty("max-centavos-per-player", "5000");
        disabled.setProperty("funding-account", "system:minemas-treasury");
        assertEquals(0, MinemasRewardConfig.from(disabled).amountForScore(100));

        Properties invalid = new Properties();
        invalid.setProperty("enabled", "true");
        invalid.setProperty("centavos-per-point", "-1");
        invalid.setProperty("max-centavos-per-player", "5000");
        invalid.setProperty("funding-account", "system:minemas-treasury");
        assertFalse(MinemasRewardConfig.from(invalid).enabled());
    }

    @Test
    void rewardSourceMustBeASystemTreasury() {
        Properties properties = new Properties();
        properties.setProperty("enabled", "true");
        properties.setProperty("centavos-per-point", "10");
        properties.setProperty("max-centavos-per-player", "1000");
        properties.setProperty("funding-account", "player:00000000-0000-0000-0000-000000000000");
        assertFalse(MinemasRewardConfig.from(properties).enabled());
    }

    @Test
    void multiplicationOverflowCannotExceedConfiguredCap() {
        Properties properties = new Properties();
        properties.setProperty("enabled", "true");
        properties.setProperty("centavos-per-point", Long.toString(TomatLedger.MAX_BALANCE));
        properties.setProperty("max-centavos-per-player", "5000");
        properties.setProperty("funding-account", "system:minemas-treasury");
        MinemasRewardConfig config = MinemasRewardConfig.from(properties);
        assertEquals(5000, config.amountForScore(Integer.MAX_VALUE));
    }
}
