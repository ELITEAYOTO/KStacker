package me.krunsh.kstacker.item;

import org.bukkit.Material;

/** Regles arithmetiques pures du direct-drop single-target. */
final class DirectDropCapacity {

    private DirectDropCapacity() {
    }

    static boolean isSupportedMaterial(Material material) {
        return material == Material.MELON;
    }

    /**
     * Retourne la quantite finale si une cible peut absorber tout le drop, ou
     * -1 si le fallback normal doit etre conserve.
     */
    static long afterIfFullyAbsorbed(long before,
                                     int incoming,
                                     long maximum) {
        if (before <= 0L || incoming <= 0 || maximum <= 0L || before >= maximum) {
            return -1L;
        }
        if ((long) incoming > maximum - before) {
            return -1L;
        }
        return before + incoming;
    }
}
