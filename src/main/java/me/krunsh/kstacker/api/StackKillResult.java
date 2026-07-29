package me.krunsh.kstacker.api;

import java.util.UUID;

/**
 * Résultat vérifié par KStacker pour une mort représentative de stack.
 * KJobs peut appliquer sa propre limite de récompense sans lire de metadata.
 */
public final class StackKillResult {
    private final int unitsConsumed;
    private final UUID originStackId;
    private final boolean legitimateStackKill;

    private StackKillResult(int unitsConsumed, UUID originStackId,
                            boolean legitimateStackKill) {
        this.unitsConsumed = Math.max(1, unitsConsumed);
        this.originStackId = originStackId;
        this.legitimateStackKill = legitimateStackKill;
    }

    public static StackKillResult evaluate(boolean ownedGhostMarker,
                                           Integer ownedUnitsConsumed,
                                           String originStackId) {
        if (!ownedGhostMarker) {
            return new StackKillResult(1, null, false);
        }
        int units = ownedUnitsConsumed == null ? 1 : ownedUnitsConsumed;
        return new StackKillResult(units, parseUuid(originStackId), true);
    }

    public int getUnitsConsumed() {
        return unitsConsumed;
    }

    public int getRewardMultiplier(int cap) {
        return Math.min(unitsConsumed, Math.max(1, cap));
    }

    public UUID getOriginStackId() {
        return originStackId;
    }

    public boolean isLegitimateStackKill() {
        return legitimateStackKill;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
