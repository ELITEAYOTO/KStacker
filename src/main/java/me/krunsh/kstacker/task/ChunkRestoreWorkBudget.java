package me.krunsh.kstacker.task;

/** Pure decision helper for a bounded chunk restoration slice. */
public final class ChunkRestoreWorkBudget {

    private ChunkRestoreWorkBudget() {}

    public static boolean canProcess(int processedEntities,
                                     int maximumEntities,
                                     long elapsedNanos,
                                     long maximumNanos) {
        return processedEntities < Math.max(1, maximumEntities)
                && elapsedNanos < Math.max(1L, maximumNanos);
    }
}
