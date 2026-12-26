package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.io.IOException;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MinemasRewardPayoutTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void rewardPayoutIsDurableAndIdempotentPerRoundAndPlayer() throws IOException {
        UUID player = UUID.randomUUID();
        Properties properties = new Properties();
        properties.setProperty("enabled", "true");
        properties.setProperty("centavos-per-point", "25");
        properties.setProperty("max-centavos-per-player", "1000");
        properties.setProperty("funding-account", "system:minemas-treasury");
        MinemasRewardConfig config = MinemasRewardConfig.from(properties);
        Path ledgerFile = temporaryDirectory.resolve("tomats.properties");

        TomatLedger firstLedger = fundedLedger(ledgerFile, 2000);
        MinemasRewardPayout.Distribution first = MinemasRewardPayout.distribute(
                firstLedger, "round-1", Map.of(player, 20), config);
        assertEquals(1, first.paid().size());
        assertEquals(500, firstLedger.balance(player));

        TomatLedger restoredLedger = new TomatLedger(ledgerFile);
        MinemasRewardPayout.Distribution retry = MinemasRewardPayout.distribute(
                restoredLedger, "round-1", Map.of(player, 20), config);
        assertTrue(retry.paid().isEmpty());
        assertTrue(retry.failed().isEmpty());
        assertEquals(500, restoredLedger.balance(player));
        assertEquals(1500, restoredLedger.balance("system:minemas-treasury"));

        MinemasRewardPayout.distribute(restoredLedger, "round-2", Map.of(player, 20), config);
        assertEquals(1000, restoredLedger.balance(player));
        assertEquals(1000, restoredLedger.balance("system:minemas-treasury"));
    }

    @Test
    void disabledRewardsDoNotWriteToTheLedger() throws IOException {
        UUID player = UUID.randomUUID();
        TomatLedger ledger = fundedLedger(temporaryDirectory.resolve("disabled.properties"), 1000);
        MinemasRewardPayout.Distribution result = MinemasRewardPayout.distribute(
                ledger, "round-1", Map.of(player, 100), MinemasRewardConfig.disabled());
        assertTrue(result.paid().isEmpty());
        assertTrue(result.failed().isEmpty());
        assertEquals(0, ledger.balance(player));
    }
    @Test
    void underfundedTreasuryCannotCreateTomats() throws IOException {
        UUID player = UUID.randomUUID();
        Properties properties = new Properties();
        properties.setProperty("enabled", "true");
        properties.setProperty("centavos-per-point", "25");
        properties.setProperty("max-centavos-per-player", "1000");
        properties.setProperty("funding-account", "system:minemas-treasury");
        MinemasRewardConfig config = MinemasRewardConfig.from(properties);
        TomatLedger ledger = fundedLedger(temporaryDirectory.resolve("underfunded.properties"), 100);

        MinemasRewardPayout.Distribution result = MinemasRewardPayout.distribute(
                ledger, "round-1", Map.of(player, 20), config);

        assertTrue(result.paid().isEmpty());
        assertTrue(result.failed().contains(player));
        assertEquals(0, ledger.balance(player));
        assertEquals(100, ledger.balance("system:minemas-treasury"));
    }

    private TomatLedger fundedLedger(Path file, long treasuryBalance) throws IOException {
        Properties seed = new Properties();
        seed.setProperty("totalDebits", Long.toString(treasuryBalance));
        seed.setProperty("totalCredits", Long.toString(treasuryBalance));
        seed.setProperty("balance.system:minemas-treasury", Long.toString(treasuryBalance));
        try (var out = java.nio.file.Files.newOutputStream(file)) {
            seed.store(out, "test fixture: previously funded treasury");
        }
        return new TomatLedger(file);
    }
}
