package me.krunsh.kstacker.item;

/** Tick-based window used to reject stale creative inventory packets. */
public final class CreativeSyncWindow {

    private CreativeSyncWindow() {}

    public static long extend(long currentExpiry,
                              long currentTick,
                              int guardTicks) {
        long duration = Math.max(1L, (long) guardTicks);
        long requestedExpiry = currentTick + duration;
        return Math.max(currentExpiry, requestedExpiry);
    }

    public static boolean isActive(long currentTick, long expiryTick) {
        return currentTick <= expiryTick;
    }
}
