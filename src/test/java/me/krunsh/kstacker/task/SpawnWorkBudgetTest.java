package me.krunsh.kstacker.task;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpawnWorkBudgetTest {

    @Test
    public void inspectionLimitIncludesInvalidQueueEntries() {
        assertTrue(SpawnWorkBudget.canProcess(95, 96, 1L, 2L));
        assertFalse(SpawnWorkBudget.canProcess(96, 96, 1L, 2L));
    }

    @Test
    public void elapsedTimeStopsAHotSlice() {
        assertTrue(SpawnWorkBudget.canProcess(0, 96, 999_999L, 1_000_000L));
        assertFalse(SpawnWorkBudget.canProcess(0, 96, 1_000_000L, 1_000_000L));
    }
}
