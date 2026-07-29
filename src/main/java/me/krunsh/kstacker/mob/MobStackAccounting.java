package me.krunsh.kstacker.mob;

/** Arithmetique pure du compteur de mobs. */
final class MobStackAccounting {

    private MobStackAccounting() {}

    static int mergedTotal(int target, int source, int maximum) {
        if (target <= 0 || source <= 0 || maximum <= 0) return target;
        long total = (long) target + (long) source;
        return total <= maximum ? (int) total : target;
    }

    static int remainingAfterKills(int current, int killed) {
        if (current <= 0) return 0;
        if (killed <= 0) return current;
        return Math.max(0, current - killed);
    }
}
