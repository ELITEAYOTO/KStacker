package me.krunsh.kstacker.mob;

import java.util.UUID;

/** Regles pures testables qui protegent les fusions sensibles. */
final class MobMergePolicy {

    private MobMergePolicy() {}

    static boolean hasCompatibleProvenance(boolean firstFromKSpawner, boolean secondFromKSpawner) {
        return firstFromKSpawner == secondFromKSpawner;
    }

    static boolean canStackCreeper(boolean activelyPriming, boolean forcedIgnition) {
        return !activelyPriming && !forcedIgnition;
    }

    /** Brise symetriquement l'egalite x2/x2 : un seul UUID devient la cible. */
    static boolean candidateIsPreferred(int sourceCount, UUID sourceId,
                                        int candidateCount, UUID candidateId) {
        if (sourceId == null || candidateId == null) return false;
        return candidateCount > sourceCount
                || (candidateCount == sourceCount && candidateId.compareTo(sourceId) < 0);
    }
}
