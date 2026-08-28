package me.krunsh.kstacker.task;

/** Décision pure pour une tranche bornée de la file de spawns. */
public final class SpawnWorkBudget {

    private SpawnWorkBudget() {}

    public static boolean canProcess(int inspected,
                                     int maximumInspections,
                                     long elapsedNanos,
                                     long maximumNanos) {
        return inspected < Math.max(1, maximumInspections)
                && elapsedNanos < Math.max(1L, maximumNanos);
    }
}
