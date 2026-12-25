package com.forgemagic.fabric;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Optional score-based Minemas payout. Disabled and zero-funded until explicitly configured. */
record MinemasRewardConfig(boolean enabled, long centavosPerPoint, long maxCentavosPerPlayer, String fundingAccount) {
    static MinemasRewardConfig disabled() {
        return new MinemasRewardConfig(false, 0, 0, "system:minemas-treasury");
    }

    static MinemasRewardConfig load(Path path) throws IOException {
        if (!Files.exists(path)) {
            Files.createDirectories(path.toAbsolutePath().getParent());
            Properties defaults = new Properties();
            defaults.setProperty("enabled", "false");
            defaults.setProperty("centavos-per-point", "0");
            defaults.setProperty("max-centavos-per-player", "0");
            defaults.setProperty("funding-account", "system:minemas-treasury");
            try (var out = Files.newOutputStream(path)) {
                defaults.store(out, "Minemas rewards: edit only after approving the event reward schedule");
            }
            return disabled();
        }
        Properties properties = new Properties();
        try (var in = Files.newInputStream(path)) {
            properties.load(in);
        }
        return from(properties);
    }

    static MinemasRewardConfig from(Properties properties) {
        try {
            boolean enabled = Boolean.parseBoolean(properties.getProperty("enabled", "false"));
            long rate = Long.parseLong(properties.getProperty("centavos-per-point", "0"));
            long cap = Long.parseLong(properties.getProperty("max-centavos-per-player", "0"));
            String fundingAccount = properties.getProperty("funding-account", "").trim();
            if (rate < 0 || cap < 0 || rate > TomatLedger.MAX_BALANCE || cap > TomatLedger.MAX_BALANCE) {
                return disabled();
            }
            if (!fundingAccount.matches("system:[a-z0-9_-]{1,64}")) return disabled();
            return new MinemasRewardConfig(enabled && rate > 0 && cap > 0, rate, cap, fundingAccount);
        } catch (RuntimeException invalid) {
            return disabled();
        }
    }

    long amountForScore(int score) {
        if (!enabled || score <= 0 || centavosPerPoint <= 0 || maxCentavosPerPlayer <= 0) return 0;
        long amount;
        try {
            amount = Math.multiplyExact((long) score, centavosPerPoint);
        } catch (ArithmeticException overflow) {
            amount = Long.MAX_VALUE;
        }
        return Math.min(amount, maxCentavosPerPlayer);
    }
}
