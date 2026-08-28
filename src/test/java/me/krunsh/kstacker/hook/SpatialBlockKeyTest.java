package me.krunsh.kstacker.hook;

import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class SpatialBlockKeyTest {

    @Test
    public void adjacentBlocksAndHeightsNeverShareAKey() {
        long origin = SpatialBlockKey.pack(100, 64, -100);
        assertNotEquals(origin, SpatialBlockKey.pack(101, 64, -100));
        assertNotEquals(origin, SpatialBlockKey.pack(100, 65, -100));
        assertNotEquals(origin, SpatialBlockKey.pack(100, 64, -99));
    }

    @Test
    public void oppositeSignedCoordinatesRemainDistinct() {
        assertNotEquals(
                SpatialBlockKey.pack(-20000, 0, -20000),
                SpatialBlockKey.pack(20000, 0, 20000));
    }
}
