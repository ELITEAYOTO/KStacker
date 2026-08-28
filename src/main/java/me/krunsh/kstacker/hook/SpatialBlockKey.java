package me.krunsh.kstacker.hook;

/** Empaquetage sans collision des coordonnées vanilla d'un bloc. */
public final class SpatialBlockKey {

    private SpatialBlockKey() {}

    public static long pack(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38
                | ((long) z & 0x3FFFFFFL) << 12
                | ((long) y & 0xFFFL);
    }
}
