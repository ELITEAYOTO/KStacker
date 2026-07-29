package me.krunsh.kstacker.mob;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.junit.Test;

public class MobMergePolicyTest {

    @Test
    public void refusesMixingKSpawnerAndClassicMobs() {
        assertFalse(MobMergePolicy.hasCompatibleProvenance(true, false));
        assertFalse(MobMergePolicy.hasCompatibleProvenance(false, true));
        assertTrue(MobMergePolicy.hasCompatibleProvenance(true, true));
        assertTrue(MobMergePolicy.hasCompatibleProvenance(false, false));
    }

    @Test
    public void refusesCreeperWhilePrimingOrForceIgnited() {
        assertTrue(MobMergePolicy.canStackCreeper(false, false));
        assertFalse(MobMergePolicy.canStackCreeper(true, false));
        assertFalse(MobMergePolicy.canStackCreeper(false, true));
        assertFalse(MobMergePolicy.canStackCreeper(true, true));
    }

    @Test
    public void equalPassiveStacksChooseOneDeterministicTarget() {
        UUID low = new UUID(0L, 1L);
        UUID high = new UUID(0L, 2L);
        assertTrue(MobMergePolicy.candidateIsPreferred(2, high, 2, low));
        assertFalse(MobMergePolicy.candidateIsPreferred(2, low, 2, high));
        assertTrue(MobMergePolicy.candidateIsPreferred(2, high, 3, low));
    }
}
