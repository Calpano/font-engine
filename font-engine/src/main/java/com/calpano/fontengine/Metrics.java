package com.calpano.fontengine;

/** The widths of glyphs: the tables {@code hhea} and {@code hmtx}. */
final class Metrics {

    private final Bytes hmtx;
    private final int full;
    private final int glyphCount;

    Metrics(Bytes hhea, Bytes hmtx, int glyphCount) {
        this.hmtx = hmtx;
        this.full = Math.min(hhea.u16(34), hmtx.length() / 4);
        this.glyphCount = glyphCount;
        if (full == 0) {
            throw new IllegalArgumentException("font has no widths");
        }
    }

    int glyphCount() {
        return glyphCount;
    }

    /** Glyphs after the last with a width of its own share that. */
    int advance(int glyph) {
        return glyph >= glyphCount ? 0 : hmtx.u16(4 * Math.min(glyph, full - 1));
    }

    int leftBearing(int glyph) {
        int at = glyph < full ? 4 * glyph + 2 : 4 * full + 2 * (glyph - full);
        return at + 2 > hmtx.length() ? 0 : hmtx.i16(at);
    }
}
