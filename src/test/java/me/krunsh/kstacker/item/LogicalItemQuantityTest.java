package me.krunsh.kstacker.item;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LogicalItemQuantityTest {

    @Test
    public void creationUsesTotalIncludingRepresentative() {
        assertEquals(1L, LogicalItemQuantity.initialTotal(1, 0));
        assertEquals(37L, LogicalItemQuantity.initialTotal(37, 0));
    }

    @Test
    public void onePlusOneIsTwoNeverThree() {
        LogicalItemQuantity.MergePlan plan = LogicalItemQuantity.planMerge(1, 1, 1000);
        assertEquals(2L, plan.getTargetAfter());
        assertEquals(0L, plan.getSourceAfter());
        assertEquals(1L, plan.getMoved());
        assertTrue(plan.consumedSource());
    }

    @Test
    public void successiveSameTickAddsProduceOneThroughFive() {
        long total = 1;
        assertEquals(1L, total);
        for (long expected = 2; expected <= 5; expected++) {
            total = LogicalItemQuantity.planMerge(total, 1, 1000).getTargetAfter();
            assertEquals(expected, total);
        }
    }

    @Test
    public void existingStacksTwoAndThreeProduceFive() {
        LogicalItemQuantity.MergePlan plan = LogicalItemQuantity.planMerge(2, 3, 1000);
        assertEquals(5L, plan.getTargetAfter());
        assertEquals(0L, plan.getSourceAfter());
    }

    @Test
    public void limitKeepsExactSurplusAsSecondStack() {
        LogicalItemQuantity.MergePlan plan = LogicalItemQuantity.planMerge(900, 250, 1000);
        assertEquals(1000L, plan.getTargetAfter());
        assertEquals(150L, plan.getSourceAfter());
        assertEquals(100L, plan.getMoved());
        assertFalse(plan.consumedSource());
    }

    @Test
    public void pickupAndHopperKeepFullOrPartialRemainder() {
        assertEquals(0L, LogicalItemQuantity.remainingAfterTransfer(64, 64));
        assertEquals(44L, LogicalItemQuantity.remainingAfterTransfer(64, 20));
        assertEquals(999L, LogicalItemQuantity.remainingAfterTransfer(1000, 1));
    }

    @Test
    public void chunkReloadAndRestartTrustPersistedLogicalTotal() {
        assertEquals(5L, LogicalItemQuantity.initialTotal(1, 5));
        assertEquals(512L, LogicalItemQuantity.initialTotal(64, 512));
    }
}
