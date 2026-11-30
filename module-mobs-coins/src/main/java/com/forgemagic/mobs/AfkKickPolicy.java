package com.forgemagic.mobs;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Deterministic AFK policy; the platform adapter supplies timestamps and kicks players. */
public final class AfkKickPolicy {
    public static final long DEFAULT_TIMEOUT_MILLIS = 5L * 60L * 1_000L;
    public static final long DEFAULT_WARNING_MILLIS = 4L * 60L * 1_000L;

    public enum Decision { ACTIVE, WARN, KICK }

    private final long warningMillis;
    private final long timeoutMillis;
    private final Map<UUID, Long> lastActivity = new HashMap<>();
    private final Map<UUID, Boolean> warned = new HashMap<>();
    private final Map<UUID, Boolean> kicked = new HashMap<>();

    public AfkKickPolicy() { this(DEFAULT_WARNING_MILLIS, DEFAULT_TIMEOUT_MILLIS); }

    public AfkKickPolicy(long warningMillis, long timeoutMillis) {
        if (warningMillis < 0 || timeoutMillis <= warningMillis) throw new IllegalArgumentException("invalid AFK limits");
        this.warningMillis = warningMillis;
        this.timeoutMillis = timeoutMillis;
    }

    public synchronized void join(UUID player, long nowMillis) {
        lastActivity.put(player, nowMillis);
        warned.remove(player);
        kicked.remove(player);
    }

    public synchronized void activity(UUID player, long nowMillis) {
        if (!lastActivity.containsKey(player)) join(player, nowMillis);
        else {
            lastActivity.put(player, nowMillis);
            warned.remove(player);
        }
    }

    public synchronized Decision observe(UUID player, long nowMillis) {
        Long last = lastActivity.get(player);
        if (last == null) { join(player, nowMillis); return Decision.ACTIVE; }
        long idle = Math.max(0L, nowMillis - last);
        if (idle >= timeoutMillis) {
            if (kicked.put(player, true) == null) return Decision.KICK;
            return Decision.ACTIVE;
        }
        if (idle >= warningMillis && warned.put(player, true) == null) return Decision.WARN;
        return Decision.ACTIVE;
    }

    public synchronized void leave(UUID player) {
        lastActivity.remove(player);
        warned.remove(player);
        kicked.remove(player);
    }

    public long warningMillis() { return warningMillis; }
    public long timeoutMillis() { return timeoutMillis; }
}
