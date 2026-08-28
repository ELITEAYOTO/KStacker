package me.krunsh.kstacker.task;

/** Counter reset exactly once per server tick, never from wall-clock time. */
public final class MergeWorkBudget {

    private int used;

    public boolean hasCapacity(int maximum) {
        return used < Math.max(1, maximum);
    }

    public void recordMerge() {
        used++;
    }

    public void beginTick() {
        used = 0;
    }

    public int getUsed() {
        return used;
    }
}
