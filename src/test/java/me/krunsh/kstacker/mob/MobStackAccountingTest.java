package me.krunsh.kstacker.mob;

import static org.junit.Assert.assertEquals;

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
}
