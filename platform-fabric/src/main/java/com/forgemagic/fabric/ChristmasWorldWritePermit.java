package com.forgemagic.fabric;

public final class ChristmasWorldWritePermit {
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);
    private ChristmasWorldWritePermit() { }
    public static boolean isActive() { return ACTIVE.get(); }
    public static void run(Runnable action) {
        boolean previous = ACTIVE.get();
        ACTIVE.set(true);
        try { action.run(); }
        finally { if (previous) ACTIVE.set(true); else ACTIVE.remove(); }
    }
}
