package me.krunsh.kstacker.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MergeWorkBudgetTest {

    @Test
    public void capacityCannotResetInsideTheSameTick() {
        MergeWorkBudget budget = new MergeWorkBudget();
        assertTrue(budget.hasCapacity(2));
        budget.recordMerge();
        assertTrue(budget.hasCapacity(2));
        budget.recordMerge();
        assertFalse(budget.hasCapacity(2));
        assertEquals(2, budget.getUsed());
    }

    @Test
    public void nextTickStartsWithACompleteBudget() {
        MergeWorkBudget budget = new MergeWorkBudget();
        budget.recordMerge();
        budget.beginTick();
        assertEquals(0, budget.getUsed());
        assertTrue(budget.hasCapacity(1));
    }
}
