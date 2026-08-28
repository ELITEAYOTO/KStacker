package me.krunsh.kstacker.mob;

/**
 * Règle pure du nombre d'unités retirées lors d'un coup létal.
 *
 * <p>La posture du joueur n'entre volontairement pas dans ce contrat :
 * s'accroupir ne doit jamais vider un stack. Seul ExtraKill peut demander
 * plusieurs unités.</p>
 */
public final class MobKillPolicy {

    private MobKillPolicy() {}

    public static int killsForHit(int currentCount, int extraKillLevel, int fixedKillsPerHit) {
        if (currentCount <= 0) {
            return 0;
        }

        long requested = 1L;
        if (extraKillLevel > 0) {
            requested = fixedKillsPerHit > 0
                    ? fixedKillsPerHit
                    : (long) extraKillLevel + 1L;
        }

        return (int) Math.min((long) currentCount, Math.max(1L, requested));
    }
}
