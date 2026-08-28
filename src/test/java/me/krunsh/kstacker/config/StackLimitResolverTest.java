package me.krunsh.kstacker.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class StackLimitResolverTest {

    @Test
    public void citLimitHasPriorityOverMaterial() {
        Map<String, Long> limits = new HashMap<>();
        limits.put("DIAMOND_SWORD", 20L);
        limits.put("AZURITE_SWORD", 10L);

        assertEquals(10L, StackLimitResolver.itemLimit(
                2000L, limits, "DIAMOND_SWORD", (short) 0, "azurite_sword"));
    }

    @Test
    public void explicitCitPrefixIsSupported() {
        Map<String, Long> limits = new HashMap<>();
        limits.put("CIT:AZURITE_SWORD", 7L);

        assertEquals(7L, StackLimitResolver.itemLimit(
                2000L, limits, "DIAMOND_SWORD", (short) 0, "azurite_sword"));
    }

    @Test
    public void materialDataHasPriorityOverMaterial() {
        Map<String, Long> limits = new HashMap<>();
        limits.put("WOOL", 100L);
        limits.put("WOOL:14", 25L);

        assertEquals(25L, StackLimitResolver.itemLimit(
                2000L, limits, "WOOL", (short) 14, null));
    }

    @Test
    public void modernPoppyAliasWorksOnLegacyMaterial() {
        Map<String, Long> limits = new HashMap<>();
        limits.put("POPPY", 200L);

        assertEquals(200L, StackLimitResolver.itemLimit(
                2000L, limits, "RED_ROSE", (short) 0, null));
        assertTrue(StackLimitResolver.hasItemLimit(
                limits, "RED_ROSE", (short) 0, null));
    }

    @Test
    public void unknownItemFallsBackToGlobalLimit() {
        assertEquals(2000L, StackLimitResolver.itemLimit(
                2000L, new HashMap<String, Long>(), "STONE", (short) 0, null));
        assertEquals(Long.MAX_VALUE, StackLimitResolver.itemLimit(
                0L, new HashMap<String, Long>(), "STONE", (short) 0, null));
        assertFalse(StackLimitResolver.hasItemLimit(
                new HashMap<String, Long>(), "STONE", (short) 0, null));
    }

    @Test
    public void mobLimitIsCaseInsensitiveAfterNormalization() {
        Map<String, Integer> limits = new HashMap<>();
        limits.put(StackLimitResolver.normalize("Blaze"), 500);

        assertEquals(500, StackLimitResolver.mobLimit(2000, limits, "BLAZE"));
        assertEquals(2000, StackLimitResolver.mobLimit(2000, limits, "COW"));
        assertTrue(StackLimitResolver.hasMobLimit(limits, "blaze"));
        assertFalse(StackLimitResolver.hasMobLimit(limits, "cow"));
    }
}
