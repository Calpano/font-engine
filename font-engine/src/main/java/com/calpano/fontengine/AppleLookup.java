package com.calpano.fontengine;

/**
 * A number for each of some glyphs, as all of Apple's tables for shaping have it.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class AppleLookup {

    private AppleLookup() {
    }

    /**
     * Where the number of a glyph is in {@code in}, or -1 if it has none.
     *
     * @param size how many bytes each number has
     */
    static int find(Bytes in, int glyph, int size, int glyphCount) {
        switch (in.u16(0)) {
            case 0:
                return glyph < glyphCount ? 2 + size * glyph : -1;
            case 2: {
                int at = search(in, glyph, 2);
                return at < 0 ? -1 : at + 4;
            }
            case 4: {
                int at = search(in, glyph, 2);
                return at < 0 ? -1 : in.u16(at + 4) + size * (glyph - in.u16(at + 2));
            }
            case 6: {
                int at = search(in, glyph, 1);
                return at < 0 ? -1 : at + 2;
            }
            case 8: {
                int i = glyph - in.u16(2);
                return i < 0 || i >= in.u16(4) ? -1 : 6 + size * i;
            }
            case 10: {
                int i = glyph - in.u16(4);
                return i < 0 || i >= in.u16(6) ? -1 : 8 + in.u16(2) * i;
            }
            default:
                return -1;
        }
    }

    static boolean has(Bytes in, int glyph, int glyphCount) {
        return find(in, glyph, 2, glyphCount) >= 0;
    }

    /** The number of a glyph, of 2 or 4 bytes, or {@code none}. */
    static int value(Bytes in, int glyph, int size, int glyphCount, int none) {
        int at = find(in, glyph, size, glyphCount);
        return at < 0 ? none : in.unsigned(at, in.u16(0) == 10 ? Math.min(4, in.u16(2)) : size);
    }

    /** @param words 2 if an entry starts with the last and the first glyph it is for, 1 if with the only one */
    private static int search(Bytes in, int glyph, int words) {
        int size = in.u16(2);
        int high = in.u16(4) - 1;
        if (high >= 0 && in.u16(12 + size * high) == 0xFFFF && in.u16(12 + size * high + 2 * words - 2) == 0xFFFF) {
            high--;
        }
        int low = 0;
        while (low <= high) {
            int mid = low + high >> 1;
            int at = 12 + size * mid;
            if (glyph < in.u16(at + 2 * words - 2)) {
                high = mid - 1;
            } else if (glyph > in.u16(at)) {
                low = mid + 1;
            } else {
                return at;
            }
        }
        return -1;
    }
}
