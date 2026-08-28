package me.krunsh.kstacker.mob;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MobStackAccountingTest {

    @Test
    public void twoPassiveStacksOfTwoBecomeFour() {
        assertEquals(4, MobStackAccounting.mergedTotal(2, 2, 2000));
    }

    @Test
    public void normalKillDecrementsExactlyOneRepresentativeCount() {
        assertEquals(4, MobStackAccounting.remainingAfterKills(5, 1));
        assertEquals(1, MobStackAccounting.remainingAfterKills(2, 1));
        assertEquals(0, MobStackAccounting.remainingAfterKills(2, 2));
    }

    @Test
    public void overLimitMergeIsRefusedWithoutChangingEitherCount() {
        assertEquals(1900, MobStackAccounting.mergedTotal(1900, 200, 2000));
    }

    @Test
    public void directAbsorptionIsStrictlyAllOrNothing() {
        assertTrue(MobStackAccounting.canAbsorbAll(499, 1, 500));
        assertFalse(MobStackAccounting.canAbsorbAll(500, 1, 500));
        assertFalse(MobStackAccounting.canAbsorbAll(499, 2, 500));
        assertFalse(MobStackAccounting.canAbsorbAll(0, 1, 500));
        assertFalse(MobStackAccounting.canAbsorbAll(1, 0, 500));
    }

    @Test
    public void ordinaryHitAlwaysRemovesExactlyOneMob() {
        assertEquals(1, MobKillPolicy.killsForHit(2, 0, 0));
        assertEquals(1, MobKillPolicy.killsForHit(2000, 0, 0));
    }

    @Test
    public void extraKillLevelsRemoveLevelPlusOne() {
        assertEquals(2, MobKillPolicy.killsForHit(50, 1, 0));
        assertEquals(3, MobKillPolicy.killsForHit(50, 2, 0));
    }

    @Test
    public void extraKillIsClampedToRemainingUnits() {
        assertEquals(2, MobKillPolicy.killsForHit(2, 2, 0));
        assertEquals(0, MobKillPolicy.killsForHit(0, 2, 0));
    }

    @Test
    public void configuredFixedCountOnlyOverridesAnActiveExtraKill() {
        assertEquals(1, MobKillPolicy.killsForHit(50, 0, 7));
        assertEquals(7, MobKillPolicy.killsForHit(50, 1, 7));
    }
}
