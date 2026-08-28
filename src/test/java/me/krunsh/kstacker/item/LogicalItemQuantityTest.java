package me.krunsh.kstacker.item;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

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
    public void rapidDropOfThirtySixFullStacksConservesEveryItem() {
        List<Long> representatives = new ArrayList<>();

        for (int droppedStack = 0; droppedStack < 36; droppedStack++) {
            long source = 64L;
            for (int index = 0;
                    index < representatives.size() && source > 0L;
                    index++) {
                LogicalItemQuantity.MergePlan plan =
                        LogicalItemQuantity.planMerge(
                                representatives.get(index),
                                source,
                                1000L);
                representatives.set(index, plan.getTargetAfter());
                source = plan.getSourceAfter();
            }
            if (source > 0L) {
                representatives.add(source);
            }
        }

        long total = 0L;
        for (long representative : representatives) {
            assertTrue(representative > 0L);
            assertTrue(representative <= 1000L);
            total += representative;
        }

        assertEquals(3, representatives.size());
        assertEquals(2304L, total);
        assertEquals(Long.valueOf(1000L), representatives.get(0));
        assertEquals(Long.valueOf(1000L), representatives.get(1));
        assertEquals(Long.valueOf(304L), representatives.get(2));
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
