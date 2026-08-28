package me.krunsh.kstacker.item;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CreativeSyncWindowTest {

    @Test
    public void threeTickWindowIncludesItsExpiryTick() {
        long expiry = CreativeSyncWindow.extend(0L, 100L, 3);
        assertEquals(103L, expiry);
        assertTrue(CreativeSyncWindow.isActive(100L, expiry));
        assertTrue(CreativeSyncWindow.isActive(103L, expiry));
        assertFalse(CreativeSyncWindow.isActive(104L, expiry));
    }

    @Test
    public void aSecondPickupCanOnlyExtendTheWindow() {
        assertEquals(108L, CreativeSyncWindow.extend(103L, 105L, 3));
        assertEquals(108L, CreativeSyncWindow.extend(108L, 104L, 3));
    }
}
