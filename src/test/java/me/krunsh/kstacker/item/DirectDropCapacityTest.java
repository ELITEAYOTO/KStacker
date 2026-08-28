package me.krunsh.kstacker.item;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.bukkit.Material;
import org.junit.Test;

public class DirectDropCapacityTest {

    @Test
    public void onlyMelonSlicesUseTheFastPath() {
        assertTrue(DirectDropCapacity.isSupportedMaterial(Material.MELON));
        assertFalse(DirectDropCapacity.isSupportedMaterial(Material.PUMPKIN));
        assertFalse(DirectDropCapacity.isSupportedMaterial(Material.AIR));
        assertFalse(DirectDropCapacity.isSupportedMaterial(null));
    }

    @Test
    public void exactCapacityUsesDirectPath() {
        assertEquals(1000L,
                DirectDropCapacity.afterIfFullyAbsorbed(993L, 7, 1000L));
    }

    @Test
    public void insufficientSingleTargetFallsBackWithoutPartialPlan() {
        assertEquals(-1L,
                DirectDropCapacity.afterIfFullyAbsorbed(998L, 7, 1000L));
    }

    @Test
    public void invalidAmountsAlwaysFallBack() {
        assertEquals(-1L,
                DirectDropCapacity.afterIfFullyAbsorbed(0L, 7, 1000L));
        assertEquals(-1L,
                DirectDropCapacity.afterIfFullyAbsorbed(993L, 0, 1000L));
        assertEquals(-1L,
                DirectDropCapacity.afterIfFullyAbsorbed(1000L, 1, 1000L));
    }
}
