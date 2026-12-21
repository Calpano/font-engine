package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/**
 * The old table {@code kern}, for fonts without kerning in {@code GPOS}: pairs of glyphs, or of classes of
 * glyphs, which are its formats 0 and 2.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Kern {

    private Kern() {
    }

    /** @param leftwards whether the text goes from right to left: the pairs are as they are seen */
    static void apply(Bytes table, List<Glyph> line, boolean leftwards) {
        if (leftwards) {
            Glyph.reverse(line, 0, line.size());
        }
        for (Part part : parts(table)) {
            apply(part, line);
        }
        if (leftwards) {
            Glyph.reverse(line, 0, line.size());
        }
    }

    /**
     * One of its tables.
     *
     * @param in      where it starts
     * @param header  how long its header is
     * @param classes whether it is for classes of glyphs
     */
    record Part(Bytes in, int header, boolean classes) {

        int kern(int left, int right) {
            if (!classes) {
                return Kern.kern(in.from(header), left, right);
            }
            int at = classOf(left, in.u16(header + 2)) + classOf(right, in.u16(header + 4));
            return at < in.u16(header + 6) || at + 2 > in.length() ? 0 : in.i16(at);
        }

        private int classOf(int glyph, int at) {
            int i = glyph - in.u16(at);
            return i < 0 || i >= in.u16(at + 2) ? 0 : in.u16(at + 4 + 2 * i);
        }
    }

    /** Those for usual horizontal text. */
    static List<Part> parts(Bytes table) {
        List<Part> found = new ArrayList<>();
        boolean apple = table.u16(0) == 1;
        int n = apple ? table.u32(4) : table.u16(2);
        int at = apple ? 8 : 4;
        for (int i = 0; i < n; i++) {
            int size = apple ? table.u32(at) : table.u16(at + 2);
            int coverage = table.u16(at + 4);
            int header = apple ? 8 : 6;
            boolean classes = coverage == (apple ? 2 : 0x201);
            if (classes || coverage == (apple ? 0 : 1)) {
                found.add(new Part(table.from(at), header, classes));
            }
            at += size;
        }
        return found;
    }

    private static void apply(Part part, List<Glyph> line) {
        int first = 0;
        while (first < line.size()) {
            int second = first + 1;
            while (second < line.size() && (line.get(second).isMark() || line.get(second).isIgnorable())) {
                second++;
            }
            if (!line.get(first).isMark() && second < line.size()) {
                int kern = part.kern(line.get(first).id, line.get(second).id);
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
