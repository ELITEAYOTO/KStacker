package me.krunsh.kstacker.item;

import java.util.Map;
import java.util.Objects;

/** Comparaison pure de l'identite d'un item, independante de sa quantite logique. */
public final class ItemMergeIdentity {

    private ItemMergeIdentity() {}

    public static boolean compatible(String materialA, short dataA, Map<String, String> nbtA,
                                     String materialB, short dataB, Map<String, String> nbtB) {
        return Objects.equals(materialA, materialB)
                && dataA == dataB
                && Objects.equals(nbtA, nbtB);
    }
}
