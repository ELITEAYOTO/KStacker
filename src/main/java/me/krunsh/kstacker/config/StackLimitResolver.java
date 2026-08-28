package me.krunsh.kstacker.config;

import java.util.Locale;
import java.util.Map;

/**
 * Resolution pure des limites de stacks.
 *
 * Priorite item : identifiant CIT, MATERIAL:DATA, puis MATERIAL.
 * Les noms modernes les plus utiles en configuration 1.8 sont traduits vers
 * leur identite legacy (par exemple POPPY -> RED_ROSE:0).
 */
public final class StackLimitResolver {

    private StackLimitResolver() {}

    public static long itemLimit(long globalLimit,
                                 Map<String, Long> customLimits,
                                 String material,
                                 short data,
                                 String citId) {
        long fallback = sanitizeItemLimit(globalLimit);
        String key = itemLimitKey(customLimits, material, data, citId);
        if (key.isEmpty()) return fallback;
        Long custom = customLimits.get(key);
        return isPositive(custom) ? custom : fallback;
    }

    public static boolean hasItemLimit(Map<String, Long> customLimits,
                                       String material,
                                       short data,
                                       String citId) {
        return !itemLimitKey(customLimits, material, data, citId).isEmpty();
    }

    private static String itemLimitKey(Map<String, Long> customLimits,
                                       String material,
                                       short data,
                                       String citId) {
        if (customLimits == null || customLimits.isEmpty()) return "";

        String normalizedCit = normalize(citId);
        if (!normalizedCit.isEmpty()) {
            String explicitCitKey = "CIT:" + normalizedCit;
            if (isPositive(customLimits.get(explicitCitKey))) return explicitCitKey;

            if (isPositive(customLimits.get(normalizedCit))) return normalizedCit;
        }

        String normalizedMaterial = normalize(material);
        if (normalizedMaterial.isEmpty()) return "";

        String exactKey = normalizedMaterial + ":" + (data & 0xFFFF);
        if (isPositive(customLimits.get(exactKey))) return exactKey;

        if (isPositive(customLimits.get(normalizedMaterial))) return normalizedMaterial;

        String friendlyAlias = friendlyAlias(normalizedMaterial, data);
        return isPositive(customLimits.get(friendlyAlias)) ? friendlyAlias : "";
    }

    public static int mobLimit(int globalLimit,
                               Map<String, Integer> customLimits,
                               String entityType) {
        int fallback = Math.max(1, globalLimit);
        if (customLimits == null || customLimits.isEmpty()) return fallback;
        Integer custom = customLimits.get(normalize(entityType));
        return custom != null && custom > 0 ? custom : fallback;
    }

    public static boolean hasMobLimit(Map<String, Integer> customLimits,
                                      String entityType) {
        if (customLimits == null || customLimits.isEmpty()) return false;
        Integer custom = customLimits.get(normalize(entityType));
        return custom != null && custom > 0;
    }

    public static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static long sanitizeItemLimit(long limit) {
        return limit <= 0L ? Long.MAX_VALUE : limit;
    }

    private static boolean isPositive(Long value) {
        return value != null && value > 0L;
    }

    private static String friendlyAlias(String material, short data) {
        int legacyData = data & 0xFFFF;
        if ("RED_ROSE".equals(material) && legacyData == 0) return "POPPY";
        if ("YELLOW_FLOWER".equals(material) && legacyData == 0) return "DANDELION";
        return "";
    }
}
