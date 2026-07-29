package me.krunsh.kstacker.item;

/**
 * Convention unique KStacker : toutes les valeurs sont des quantites logiques
 * totales, item representant inclus. L'ItemStack physique de l'entite vaut 1.
 */
public final class LogicalItemQuantity {

    private LogicalItemQuantity() {}

    /** Le NBT persistant prime au rechargement; sinon on capture l'amount physique. */
    public static long initialTotal(int physicalAmount, long persistedTotal) {
        if (persistedTotal > 0) return persistedTotal;
        return Math.max(1L, (long) physicalAmount);
    }

    /** Prepare une fusion sans jamais depasser la limite ni perdre le surplus. */
    public static MergePlan planMerge(long targetTotal, long sourceTotal, long maximumTotal) {
        if (targetTotal <= 0 || sourceTotal <= 0) {
            return new MergePlan(targetTotal, sourceTotal, 0L);
        }
        long maximum = maximumTotal <= 0 ? Long.MAX_VALUE : maximumTotal;
        if (targetTotal >= maximum) {
            return new MergePlan(targetTotal, sourceTotal, 0L);
        }
        long capacity = maximum - targetTotal;
        long moved = Math.min(sourceTotal, capacity);
        return new MergePlan(targetTotal + moved, sourceTotal - moved, moved);
    }

    public static long remainingAfterTransfer(long total, long inserted) {
        if (total <= 0) return 0L;
        if (inserted <= 0) return total;
        return Math.max(0L, total - inserted);
    }

    public static final class MergePlan {
        private final long targetAfter;
        private final long sourceAfter;
        private final long moved;

        private MergePlan(long targetAfter, long sourceAfter, long moved) {
            this.targetAfter = targetAfter;
            this.sourceAfter = sourceAfter;
            this.moved = moved;
        }

        public long getTargetAfter() { return targetAfter; }
        public long getSourceAfter() { return sourceAfter; }
        public long getMoved() { return moved; }
        public boolean changed() { return moved > 0; }
        public boolean consumedSource() { return changed() && sourceAfter == 0; }
    }
}
