package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/**
 * The old table {@code kern}, for fonts without kerning in {@code GPOS}: pairs of glyphs, its format 0.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Kern {

    private Kern() {
    }

    static void apply(Bytes table, List<Glyph> line) {
        for (Bytes pairs : tables(table)) {
            pairs(pairs, line);
        }
    }

    /** The lists of pairs for usual horizontal text, without their headers. */
    static List<Bytes> tables(Bytes table) {
        List<Bytes> found = new ArrayList<>();
        boolean apple = table.u16(0) == 1;
        int n = apple ? table.u32(4) : table.u16(2);
        int at = apple ? 8 : 4;
        for (int i = 0; i < n; i++) {
            int size = apple ? table.u32(at) : table.u16(at + 2);
            int coverage = table.u16(at + 4);
            int header = apple ? 8 : 6;
            boolean usual = apple ? coverage == 0 : coverage == 1;
            if (usual) {
                found.add(table.from(at + header));
            }
            at += size;
        }
        return found;
    }

    private static void pairs(Bytes in, List<Glyph> line) {
        int first = 0;
        while (first < line.size()) {
            int second = first + 1;
            while (second < line.size() && (line.get(second).isMark() || line.get(second).isIgnorable())) {
                second++;
            }
            if (!line.get(first).isMark() && second < line.size()) {
                int kern = kern(in, line.get(first).id, line.get(second).id);
                int half = kern >> 1;
                line.get(first).advance += half;
                line.get(second).advance += kern - half;
                line.get(second).dx += kern - half;
                first = second;
            } else {
                first++;
            }
        }
    }

    private static int kern(Bytes in, int left, int right) {
        int low = 0;
        int high = in.u16(0);
        while (low < high) {
            int mid = low + high >> 1;
            int entry = 8 + 6 * mid;
            int l = in.u16(entry);
            int r = in.u16(entry + 2);
            if (l == left && r == right) {
                return in.i16(entry + 4);
            }
            if (l < left || l == left && r < right) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return 0;
    }
}
