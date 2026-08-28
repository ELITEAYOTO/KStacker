package me.krunsh.kstacker.task;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ChunkRestoreWorkBudgetTest {

    @Test
    public void entityLimitStopsTheCurrentTick() {
        assertTrue(ChunkRestoreWorkBudget.canProcess(47, 48, 1L, 2L));
        assertFalse(ChunkRestoreWorkBudget.canProcess(48, 48, 1L, 2L));
    }

    @Test
    public void timeLimitStopsTheCurrentTick() {
        assertTrue(ChunkRestoreWorkBudget.canProcess(0, 48, 1_999_999L, 2_000_000L));
        assertFalse(ChunkRestoreWorkBudget.canProcess(0, 48, 2_000_000L, 2_000_000L));
    }

    @Test
    public void invalidLimitsStillAllowOneSafeUnit() {
        assertTrue(ChunkRestoreWorkBudget.canProcess(0, 0, 0L, 0L));
        assertFalse(ChunkRestoreWorkBudget.canProcess(1, 0, 0L, 0L));
    }
}
