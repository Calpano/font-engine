package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

import java.util.List;
import java.util.Map;

/**
 * A font, whatever format its file has; a variable one at some place on its axes. Immutable. All lengths are in units of
 * the font, of which {@link #unitsPerEm} make the font size, with y upwards.
 */
public final class Font {

    private final Tables tables;
    private final List<Axis> axes;
    private final int unitsPerEm;
    private final Cmap cmap;
    private final Metrics metrics;
    private final Outlines outlines;
    private final VariationStore widths;
    private final VariationStore others;
    private final Gdef gdef;
    private final Layout gsub;
    private final Layout gpos;

    private Font(Tables tables, Map<String, Double> values) {
        this.tables = tables;
        axes = List.copyOf(Variations.axes(tables.get("fvar")));
        double[] at = Variations.normalized(axes, tables.get("avar"), values);
        Bytes head = tables.need("head");
        unitsPerEm = head.u16(18);
        if (unitsPerEm == 0) {
            throw new IllegalArgumentException("font has no size");
        }
        cmap = new Cmap(tables.need("cmap"));
        metrics = new Metrics(tables.need("hhea"), tables.need("hmtx"), tables.need("maxp").u16(4));
        boolean varies = at.length > 0;
        if (tables.get("glyf") != null) {
            Bytes gvar = varies ? tables.get("gvar") : null;
            outlines = new Glyf(tables.get("glyf"), tables.need("loca"), head.u16(50) != 0, metrics,
                    gvar == null ? null : new Gvar(gvar, at));
        } else if (tables.get("CFF ") != null) {
            outlines = new Cff(tables.get("CFF "));
        } else {
            throw new IllegalArgumentException("font has no outlines in a table 'glyf' or 'CFF '");
        }
        widths = varies && tables.get("HVAR") != null
                ? new VariationStore(tables.get("HVAR").ref32(4), at) : null;
        others = varies && tables.get("MVAR") != null && tables.get("MVAR").ref16(10) != null
                ? new VariationStore(tables.get("MVAR").ref16(10), at) : null;
        gdef = new Gdef(tables.get("GDEF"), at);
        gsub = tables.get("GSUB") == null ? null : new Layout(tables.get("GSUB"), 7, at);
        gpos = tables.get("GPOS") == null ? null : new Layout(tables.get("GPOS"), 9, at);
    }

    /**
     * Reads a TTF, OTF or WOFF file, or the first font of a collection. The bytes must not be changed afterwards.
     *
     * @throws IllegalArgumentException if it is none of these, or broken. Tables are read when they are needed, so other
     *                                  methods throw it too, if the font is broken further inside
     */
    public static Font parse(byte[] file) throws IllegalArgumentException {
        return parse(file, 0);
    }

    /** As {@link #parse(byte[])}, for the font with this index in a collection. */
    public static Font parse(byte[] file, int index) throws IllegalArgumentException {
        return new Font(Tables.read(file, index), Map.of());
    }

    /** Those on which it varies; empty if it does not. */
    public List<Axis> axes() {
        return axes;
    }

    /** The font with these values on its axes, like {@code wght} 700, and the default on all others; not relative to this one. */
    public Font withAxes(Map<String, Double> values) {
        return new Font(tables, values);
    }

    public int unitsPerEm() {
        return unitsPerEm;
    }

    /** How far lines of this font go up from the baseline, as browsers have it. */
    public double ascent() {
        return vertical("hasc", 4, 68);
    }

    /** How far lines of this font go down from the baseline, usually negative. */
    public double descent() {
        return vertical("hdsc", 6, 70);
    }

    /** The space between lines that the font wants. */
    public double lineGap() {
        return vertical("hlgp", 8, 72);
    }

    /** From {@code hhea}, or {@code OS/2} if the font asks for that or has nothing in the other. */
    private double vertical(String tag, int inHhea, int inOs2) {
        Bytes hhea = tables.need("hhea");
        Bytes os2 = tables.get("OS/2");
        boolean typographic = os2 != null && os2.length() >= 74
                && ((os2.u16(62) & 0x80) != 0 || hhea.i16(4) == 0 && hhea.i16(6) == 0);
        return (typographic ? os2.i16(inOs2) : hhea.i16(inHhea)) + change(tag);
    }

    private double change(String tag) {
        if (others == null) {
            return 0;
        }
        Bytes mvar = tables.get("MVAR");
        int size = mvar.u16(6);
        int n = mvar.u16(8);
        for (int i = 0; i < n; i++) {
            int record = 12 + size * i;
            if (mvar.tag(record).equals(tag)) {
                return Variations.round(others.delta(mvar.u16(record + 4), mvar.u16(record + 6)));
            }
        }
        return 0;
    }

    public int glyphCount() {
        return metrics.glyphCount();
    }

    /** The glyph of a character, or 0 if it has none. */
    public int glyph(int character) {
        return cmap.glyph(character);
    }

    int glyph(int character, int selector) {
        return cmap.glyph(character, selector);
    }

    /** How wide a glyph is, without kerning; in whole units. */
    public double advance(int glyph) {
        int width = metrics.advance(glyph);
        if (widths != null) {
            return width + Variations.round(widths.mapped(tables.get("HVAR").ref32(8), glyph));
        }
        double varied = glyph < glyphCount() ? outlines.advance(glyph) : Double.NaN;
        return Double.isNaN(varied) ? width : Variations.round(varied);
    }

    /** The outline of a glyph, to be filled by the rule {@code nonzero}; empty for a space. A new one each time. */
    public Path outline(int glyph) throws IllegalArgumentException {
        return outlines.outline(glyph);
    }

    /** Shapes text in this font, with what it does by default. */
    public Shaper shaper() {
        return new Shaper(this, null, Map.of());
    }

    /** As {@link Shaper#shape}. */
    public GlyphRun shape(String text) {
        return shaper().shape(text);
    }

    Gdef gdef() {
        return gdef;
    }

    Layout gsub() {
        return gsub;
    }

    Layout gpos() {
        return gpos;
    }

    Bytes kern() {
        return tables.get("kern");
    }
}
