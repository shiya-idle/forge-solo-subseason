package com.forgemagic.fabric;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Applies one score-based reward per player and round through TomatLedger's durable idempotency keys. */
final class MinemasRewardPayout {
    private MinemasRewardPayout() { }

    static Distribution distribute(TomatLedger ledger, String roundId, Map<UUID, Integer> scores,
                                   MinemasRewardConfig config) {
        Map<UUID, Long> paid = new HashMap<>();
        Set<UUID> failed = new HashSet<>();
        if (!config.enabled()) return new Distribution(paid, failed);

        for (Map.Entry<UUID, Integer> entry : scores.entrySet()) {
            long amount = config.amountForScore(entry.getValue());
            if (amount <= 0) continue;
            String key = "minemas:" + roundId + ":" + entry.getKey();
            if (ledger.hasCommitted(key)) continue;
            boolean committed = ledger.transfer(key, "MINEMAS_REWARD",
                    Map.of(config.fundingAccount(), amount),
                    Map.of(TomatLedger.account(entry.getKey()), amount));
            if (committed) paid.put(entry.getKey(), amount);
            else failed.add(entry.getKey());
        }
        return new Distribution(paid, failed);
    }

    record Distribution(Map<UUID, Long> paid, Set<UUID> failed) {
        Distribution {
            paid = Map.copyOf(paid);
            failed = Set.copyOf(failed);
        }
    }
}
