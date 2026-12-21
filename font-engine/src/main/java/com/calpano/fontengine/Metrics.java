package com.calpano.fontengine;

/** The widths of glyphs: the tables {@code hhea} and {@code hmtx}; or their heights, {@code vhea} and {@code vmtx}. */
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

    /** For vertical text; null if the font does not have it. */
    static Metrics heights(Tables tables, int glyphCount) {
        Bytes vhea = tables.get("vhea");
        Bytes vmtx = tables.get("vmtx");
        return vhea == null || vmtx == null || vhea.u16(34) == 0 || vmtx.length() < 4 ? null : new Metrics(vhea, vmtx, glyphCount);
    }

    int glyphCount() {
        return glyphCount;
    }

    /** Glyphs after the last with a width of its own share that. */
    int advance(int glyph) {
        return glyph >= glyphCount ? 0 : hmtx.u16(4 * Math.min(glyph, full - 1));
    }

    /** How far the outline is from where the glyph starts: at its left, or for vertical text above. */
    int leftBearing(int glyph) {
        int at = glyph < full ? 4 * glyph + 2 : 4 * full + 2 * (glyph - full);
        return at + 2 > hmtx.length() ? 0 : hmtx.i16(at);
    }

    /** Where a glyph starts in vertical text, by the table {@code VORG}. */
    static int origin(Bytes vorg, int glyph) {
        int low = 0;
        int high = vorg.u16(6);
        while (low < high) {
            int mid = low + high >> 1;
            int own = vorg.u16(8 + 4 * mid);
            if (own == glyph) {
                return vorg.i16(10 + 4 * mid);
            }
            if (own < glyph) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return vorg.i16(4);
    }
}
