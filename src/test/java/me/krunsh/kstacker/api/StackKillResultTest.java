package me.krunsh.kstacker.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.junit.Test;

public class StackKillResultTest {

    @Test
    public void unownedMetadataIsNeverTrusted() {
        StackKillResult result = StackKillResult.evaluate(
                false, Integer.valueOf(500), UUID.randomUUID().toString());

        assertFalse(result.isLegitimateStackKill());
        assertEquals(1, result.getUnitsConsumed());
        assertNull(result.getOriginStackId());
    }

    @Test
    public void legitimateResultExposesConsumedUnitsAndStableOrigin() {
        UUID origin = UUID.randomUUID();
        StackKillResult result = StackKillResult.evaluate(
                true, Integer.valueOf(500), origin.toString());

        assertTrue(result.isLegitimateStackKill());
        assertEquals(500, result.getUnitsConsumed());
        assertEquals(3, result.getRewardMultiplier(3));
        assertEquals(origin, result.getOriginStackId());
    }

    @Test
    public void missingMultiplierMeansOneConsumedUnit() {
        StackKillResult result = StackKillResult.evaluate(true, null, null);

        assertTrue(result.isLegitimateStackKill());
        assertEquals(1, result.getUnitsConsumed());
        assertEquals(1, result.getRewardMultiplier(3));
    }
}
