package com.calpano.fontengine;

/** The two ways in which layout tables sort glyphs: into a numbered set, and into classes. */
final class Coverage {

    private Coverage() {
    }

    /** The number of the glyph in the set, or -1 if it is not in it. */
    static int index(Bytes set, int glyph) {
        if (set == null) {
            return -1;
        }
        boolean list = set.u16(0) == 1;
        int low = 0;
        int high = set.u16(2);
        while (low < high) {
            int mid = low + high >> 1;
            int at = 4 + (list ? 2 : 6) * mid;
            int first = set.u16(at);
            if (glyph < first) {
                high = mid;
            } else if (glyph > (list ? first : set.u16(at + 2))) {
                low = mid + 1;
            } else {
                return list ? mid : set.u16(at + 4) + glyph - first;
            }
        }
        return -1;
    }

    /** 0 for glyphs that are in no class. */
    static int classOf(Bytes classes, int glyph) {
        if (classes == null) {
            return 0;
        }
        if (classes.u16(0) == 1) {
            int i = glyph - classes.u16(2);
            return i >= 0 && i < classes.u16(4) ? classes.u16(6 + 2 * i) : 0;
        }
        int low = 0;
        int high = classes.u16(2);
        while (low < high) {
            int mid = low + high >> 1;
            int at = 4 + 6 * mid;
            if (glyph < classes.u16(at)) {
                high = mid;
            } else if (glyph > classes.u16(at + 2)) {
                low = mid + 1;
            } else {
                return classes.u16(at + 4);
            }
        }
        return 0;
    }
}
