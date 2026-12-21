package com.calpano.fontengine;

/** The glyphs that stay in a smaller font. Once all are in, they are numbered anew, in the same order. */
final class GlyphSet {

    private final boolean[] in;
    private int count;
    private int[] now;

    GlyphSet(int glyphs) {
        in = new boolean[glyphs];
    }

    GlyphSet(GlyphSet other) {
        this(other.in.length);
        for (int i = 0; i < in.length; i++) {
            in[i] = other.in[i];
        }
        count = other.count;
    }

    /** A part of a set, with the numbers that its glyphs have in the whole set. */
    GlyphSet(GlyphSet whole, GlyphSet part) {
        this(part);
        whole.now(0);
        now = whole.now;
    }

    /** Glyphs that the font does not have are left out. */
    void add(int glyph) {
        if (glyph >= 0 && glyph < in.length && !in[glyph]) {
            in[glyph] = true;
            count++;
            now = null;
        }
    }

    boolean has(int glyph) {
        return glyph >= 0 && glyph < in.length && in[glyph];
    }

    int count() {
        return count;
    }

    /** By their old numbers, in order. */
    int[] all() {
        int[] all = new int[count];
        int n = 0;
        for (int i = 0; i < in.length; i++) {
            if (in[i]) {
                all[n++] = i;
            }
        }
        return all;
    }

    /** The new number of a glyph; 0 if it is not in the set. */
    int now(int glyph) {
        if (now == null) {
            now = new int[in.length];
            int n = 0;
            for (int i = 0; i < in.length; i++) {
                now[i] = in[i] ? n++ : 0;
            }
        }
        return has(glyph) ? now[glyph] : 0;
    }
}
