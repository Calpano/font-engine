package com.calpano.fontengine;

import java.util.List;

/**
 * With which glyphs a lookup can start, as one bit for each: most lookups of a font have nothing to do with most glyphs, and
 * this says so faster than its tables. Immutable, so that threads can share it.
 */
final class Starts {

    /** More glyphs than a font can have: then the table is broken, and is not worth the time. */
    private static final int MOST = 0x10000;

    /** For the lookup as a whole; null if that is not known. */
    private final int[] any;
    /** For each of its parts; null, or one of them null, if that is not known. */
    private final int[][] parts;

    /**
     * @param chained  the type of lookup for rules with a look around
     */
    Starts(int type, int chained, List<Bytes> tables) {
        int[][] each = new int[tables.size()][];
        int size = 0;
        boolean known = true;
        for (int i = 0; i < each.length; i++) {
            each[i] = bits(type, chained, tables.get(i));
            known &= each[i] != null;
            size = each[i] == null ? size : Math.max(size, each[i].length);
        }
        int[] all = each.length == 1 ? each[0] : known ? new int[size] : null;
        for (int i = 0; i < each.length && known && each.length > 1; i++) {
            for (int k = 0; k < each[i].length; k++) {
                all[k] |= each[i][k];
            }
        }
        any = all;
        parts = each;
    }

    /** Whether any part of the lookup may apply to the glyph. */
    boolean may(int glyph) {
        return has(any, glyph);
    }

    /** Whether this part may. */
    boolean may(int part, int glyph) {
        return has(parts[part], glyph);
    }

    private static boolean has(int[] bits, int glyph) {
        return bits == null || glyph >> 5 < bits.length && (bits[glyph >> 5] >>> (glyph & 31) & 1) != 0;
    }

    /** Null if the table is broken: then it is left to the rule itself to say so, when it is applied. */
    private static int[] bits(int type, int chained, Bytes in) {
        try {
            int at = 2;
            if (in.u16(0) == 3 && type == chained - 1) {
                at = 6;
            } else if (in.u16(0) == 3 && type == chained) {
                at = 6 + 2 * in.u16(2);
            }
            Bytes set = in.ref16(at);
            if (set == null) {
                return new int[0];
            }
            boolean list = set.u16(0) == 1;
            int n = set.u16(2);
            int last = -1;
            int total = 0;
            for (int i = 0; i < n; i++) {
                int from = set.u16(4 + (list ? 2 : 6) * i);
                int to = list ? from : set.u16(6 + 6 * i);
                last = Math.max(last, to);
                total += Math.max(0, to - from + 1);
                if (total > MOST) {
                    return null;
                }
            }
            int[] bits = new int[(last >> 5) + 1];
            for (int i = 0; i < n; i++) {
                int from = set.u16(4 + (list ? 2 : 6) * i);
                int to = list ? from : set.u16(6 + 6 * i);
                for (int glyph = from; glyph <= to; glyph++) {
                    bits[glyph >> 5] |= 1 << (glyph & 31);
                }
            }
            return bits;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
