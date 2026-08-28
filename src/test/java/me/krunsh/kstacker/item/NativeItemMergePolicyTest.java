package me.krunsh.kstacker.item;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NativeItemMergePolicyTest {

    @Test
    public void eligibleRapidDropsAreOwnedOnlyByKStacker() {
        for (int drop = 0; drop < 36; drop++) {
            assertTrue(NativeItemMergePolicy.shouldCancel(
                    true, true, true, true, true));
        }
    }

    @Test
    public void nativeMergeRemainsAvailableOutsideKStackerScope() {
        assertFalse(NativeItemMergePolicy.shouldCancel(
                false, true, true, true, true));
        assertFalse(NativeItemMergePolicy.shouldCancel(
                true, false, true, true, true));
        assertFalse(NativeItemMergePolicy.shouldCancel(
                true, true, false, true, true));
        assertFalse(NativeItemMergePolicy.shouldCancel(
                true, true, true, false, true));
        assertFalse(NativeItemMergePolicy.shouldCancel(
                true, true, true, true, false));
    }
}
