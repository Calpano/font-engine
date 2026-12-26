package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A font, whatever format its file has; a variable one at some place on its axes. Immutable. All lengths are in units of
 * the font, of which {@link #unitsPerEm} make the font size, with y upwards.
 */
public final class Font {

    /** How many setups to keep: a text rarely mixes more scripts, and features that change all the time must not fill the memory. */
    private static final int SETUPS = 16;

    /** How many outlines a font keeps: a power of 2, enough for text in most scripts. */
    private static final int DRAWN = 256;
    /** Outlines with more numbers are not kept, so that all together need 2 MB at most, and usually below 200 kB. */
    private static final int LARGE = 1000;
    private final Tables tables;
    private final List<Axis> axes;
    private final Map<String, Double> axisValues;
    private final int unitsPerEm;
    private final Cmap cmap;
    private final Metrics metrics;
    /** For vertical text, or null. */
    private final Metrics heights;
    private final VariationStore varyingHeights;
    private final Outlines outlines;
    private final VariationStore widths;
    private final VariationStore others;
    private final Colr colr;
    private final SvgTable svg;
    private final Pictures pictures;
    private final Gdef gdef;
    private final Layout gsub;
    private final Layout gpos;
    /** The newest first. The array is replaced, never changed, so that threads can share the font. */
    private volatile Setup[] setups = {};
    /**
     * Outlines that were drawn, or null before the first. Each glyph has one place, which it shares with others: the last one
     * stays. Threads that do not see what another has put there draw the glyph again.
     */
    private Drawn[] drawn;

    private Font(Tables tables, Map<String, Double> values) {
        this.tables = tables;
        axes = List.copyOf(Variations.axes(tables.get("fvar")));
        Map<String, Double> known = new TreeMap<>();
        for (Axis axis : axes) {
            Double value = values.get(axis.tag());
            if (value != null) {
                known.put(axis.tag(), Math.max(axis.min(), Math.min(axis.max(), value)));
            }
        }
        axisValues = Collections.unmodifiableMap(known);
        double[] at = Variations.normalized(axes, tables.get("avar"), values);
        Bytes head = tables.need("head");
        unitsPerEm = head.u16(18);
        if (unitsPerEm == 0) {
            throw new IllegalArgumentException("font has no size");
        }
        cmap = new Cmap(tables.need("cmap"));
        metrics = new Metrics(tables.need("hhea"), tables.need("hmtx"), tables.need("maxp").u16(4));
        boolean varies = at.length > 0;
        heights = Metrics.heights(tables, metrics.glyphCount());
        if (tables.get("glyf") != null) {
            Bytes gvar = varies ? tables.get("gvar") : null;
            outlines = new Glyf(tables.get("glyf"), tables.need("loca"), head.u16(50) != 0, metrics, heights,
                    gvar == null ? null : new Gvar(gvar, at));
        } else if (tables.get("CFF2") != null) {
            outlines = new Cff(tables.get("CFF2"), at);
        } else if (tables.get("CFF ") != null) {
            outlines = new Cff(tables.get("CFF "), at);
        } else if (tables.get("CBDT") != null || tables.get("SVG ") != null || tables.get("sbix") != null
                || tables.has("glyf")) {
            outlines = new NoOutlines();
        } else {
            throw new IllegalArgumentException("font has no outlines in a table 'glyf', 'CFF ' or 'CFF2'");
        }
        widths = varies && tables.get("HVAR") != null
                ? new VariationStore(tables.get("HVAR").ref32(4), at) : null;
        varyingHeights = varies && tables.get("VVAR") != null
                ? new VariationStore(tables.get("VVAR").ref32(4), at) : null;
        others = varies && tables.get("MVAR") != null && tables.get("MVAR").ref16(10) != null
                ? new VariationStore(tables.get("MVAR").ref16(10), at) : null;
        colr = tables.get("COLR") == null || tables.get("CPAL") == null ? null
                : new Colr(tables.get("COLR"), tables.get("CPAL"), outlines, at);
        svg = tables.get("SVG ") == null ? null : new SvgTable(tables.get("SVG "));
        pictures = pictures(tables, metrics.glyphCount(), unitsPerEm);
        boolean wrong = Gdef.isWrong(tables.get("GDEF"), tables.get("GSUB"), tables.get("GPOS"));
        gdef = new Gdef(wrong ? null : tables.get("GDEF"), at);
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

    /** Null if the font has none. */
    static Pictures pictures(Tables tables, int glyphCount, int unitsPerEm) {
        if (tables.get("CBDT") != null && tables.get("CBLC") != null) {
            return new Pictures.Cbdt(tables.get("CBDT"), tables.get("CBLC"), unitsPerEm);
        }
        return tables.get("sbix") == null ? null : new Pictures.Sbix(tables.get("sbix"), glyphCount, unitsPerEm);
    }

    /** Of fonts that have only pictures, or only glyphs that are empty. */
    private static final class NoOutlines implements Outlines {
        @Override
        public Shape shape(int glyph) {
            return Shape.EMPTY;
        }

        @Override
        public double advance(int glyph) {
            return Double.NaN;
        }
    }

    /** Those on which it varies; empty if it does not. */
    public List<Axis> axes() {
        return axes;
    }

    /** The font with these values on its axes, like {@code wght} 700, and the default on all others; not relative to this one. */
    public Font withAxes(Map<String, Double> values) {
        return new Font(tables, values);
    }

    /**
     * What {@link #withAxes} has set, by tag, within the limits of the axes, also where it is the default. Empty for a
     * font as it was read. Axes the font does not have are left out.
     */
    public Map<String, Double> axisValues() {
        return axisValues;
    }

    /** The value on an axis, set or default, or {@code otherwise} if there is no such axis. */
    private double valueOn(String tag, double otherwise) {
        for (Axis axis : axes) {
            if (axis.tag().equals(tag)) {
                Double value = axisValues.get(tag);
                return value == null ? axis.defaultValue() : value;
            }
        }
        return otherwise;
    }

    /** The name of the family, in English if there is one, without weight and style; or null if the font does not say it. */
    public String family() {
        Bytes name = tables.get("name");
        String family = name == null ? null : Names.find(name, 16);
        return name == null || family != null ? family : Names.find(name, 1);
    }

    /**
     * A text of the table {@code name}, in English if there is one, or null if the font has none: such as 0 copyright, 1 family,
     * 2 style, 4 full name, 5 version, 6 PostScript name, 8 maker, 9 designer, 11 web page of the maker, 13 license and 14 its web
     * page.
     */
    public String name(int id) {
        Bytes name = tables.get("name");
        return name == null ? null : Names.find(name, id);
    }

    /** The tags of its tables, sorted, with the size of each in bytes, unpacked. */
    public Map<String, Integer> tables() {
        return Collections.unmodifiableMap(tables.sizes());
    }

    /** How high capital letters are, by {@code OS/2}; for fonts that do not say it, the top of the letter H, or 0 if there is none. */
    public double capHeight() {
        return height("cpht", 88, 'H');
    }

    /** How high small letters without ascenders are, by {@code OS/2}; for fonts that do not say it, the top of the letter x, or 0. */
    public double xHeight() {
        return height("xhgt", 86, 'x');
    }

    private double height(String tag, int inOs2, int letter) {
        Bytes os2 = tables.get("OS/2");
        if (os2 != null && os2.u16(0) >= 2 && os2.length() >= 90 && os2.i16(inOs2) > 0) {
            return os2.i16(inOs2) + change(tag);
        }
        int glyph = glyph(letter);
        return glyph == 0 ? 0 : Math.max(0, box(glyph)[1]);
    }

    /** As in CSS, 400 is regular and 700 bold: of a variable font, where it is on its axis {@code wght}. Some thin fonts say 250. */
    public double weight() {
        Bytes os2 = tables.get("OS/2");
        int weight = os2 == null ? 0 : os2.u16(4);
        return valueOn("wght", weight == 0 ? 400 : weight);
    }

    /** Whether it is italic or oblique: of a variable font, where it is on its axes {@code ital} and {@code slnt}. */
    public boolean italic() {
        Bytes os2 = tables.get("OS/2");
        boolean own = os2 == null ? (tables.need("head").u16(44) & 2) != 0 : (os2.u16(62) & 0x201) != 0;
        return own || valueOn("ital", 0) >= 0.5 || valueOn("slnt", 0) != 0;
    }

    public int unitsPerEm() {
        return unitsPerEm;
    }

    /** How far lines of this font go up from the baseline, as browsers have it. */
    public double ascent() {
        return Math.abs(vertical("hasc", 4, 68));
    }

    /** How far lines of this font go down from the baseline, as a negative number, also where a font has it the other way around. */
    public double descent() {
        return -Math.abs(vertical("hdsc", 6, 70));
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
        if (glyph >= glyphCount()) {
            return 0;
        }
        int width = metrics.advance(glyph);
        if (widths != null) {
            return width + Variations.round(widths.mapped(tables.get("HVAR").ref32(8), glyph));
        }
        double varied = outlines.advance(glyph);
        return Double.isNaN(varied) ? width : Variations.round(varied);
    }

    /** How high a glyph is in vertical text; in whole units. */
    double verticalAdvance(int glyph) {
        if (heights == null) {
            return Math.abs(ascent()) + Math.abs(descent());
        }
        int height = heights.advance(glyph);
        if (varyingHeights != null) {
            return height + Variations.round(varyingHeights.mapped(tables.get("VVAR").ref32(8), glyph));
        }
        return outlines instanceof Glyf glyf && glyf.varies() && glyph < glyphCount() ? Math.max(0, Variations.round(glyf.height(glyph)[1])) : height;
    }

    /** How far above the baseline a glyph starts in vertical text; in whole units. */
    double verticalOrigin(int glyph) {
        Bytes vorg = tables.get("VORG");
        if (vorg != null) {
            Bytes map = varyingHeights == null ? null : tables.get("VVAR").ref32(20);
            return Variations.round(Metrics.origin(vorg, glyph) + (map == null ? 0 : varyingHeights.mapped(map, glyph)));
        }
        if (heights != null && outlines instanceof Glyf glyf) {
            return glyph < glyphCount() ? Variations.round(glyf.height(glyph)[0]) : 0;
        }
        int[] box = box(glyph);
        return box[1] + ((int) (Math.abs(ascent()) + Math.abs(descent())) + box[3] - box[1] >> 1);
    }

    /** The box around a glyph: left, top, right and bottom, rounded; all 0 if there is nothing in it. */
    int[] box(int glyph) {
        Paint paint = outlines instanceof NoOutlines && pictures != null ? pictures.paint(glyph) : null;
        if (paint instanceof Paint.Picture p) {
            return new int[]{Variations.round(p.x()), Variations.round(p.y() + p.height()), Variations.round(p.x() + p.width()), Variations.round(p.y())};
        }
        return glyph < glyphCount() ? outlines.box(glyph) : new int[4];
    }

    /** The outline of a glyph, to be filled by the rule {@code nonzero}; empty for a space. A new one each time. */
    public Path outline(int glyph) throws IllegalArgumentException {
        return shape(glyph).path();
    }

    /** The same outline, kept for the next time. */
    Shape shape(int glyph) {
        Drawn[] all = drawn;
        if (all == null) {
            all = new Drawn[DRAWN];
            drawn = all;
        }
        Drawn known = all[glyph & DRAWN - 1];
        if (known != null && known.glyph == glyph) {
            return known.shape;
        }
        Shape shape = outlines.shape(glyph);
        if (shape.size() <= LARGE) {
            all[glyph & DRAWN - 1] = new Drawn(glyph, shape);
        }
        return shape;
    }

    /** What a place in {@link #drawn} has: it must be immutable, as threads share it. */
    private static final class Drawn {
        final int glyph;
        final Shape shape;

        Drawn(int glyph, Shape shape) {
            this.glyph = glyph;
            this.shape = shape;
        }
    }

    /** How many sets of colors its color glyphs have to choose from; 0 if it has none. */
    public int palettes() {
        return tables.get("CPAL") == null ? 0 : tables.get("CPAL").u16(4);
    }

    /** Whether the glyph has colors of its own, which {@link #colorGlyph} gives. */
    public boolean isColored(int glyph) {
        return colorGlyph(glyph, 0) != null;
    }

    /**
     * How a glyph is painted that has colors of its own, or null if it has none; then {@link #outline} is all there is. If the
     * font has several kinds, it is the first of paints, SVG and pictures; of pictures it is the largest.
     *
     * @param palette from 0, the usual one, up to before {@link #palettes}; it does not matter if there is none
     */
    public ColorGlyph colorGlyph(int glyph, int palette) throws IllegalArgumentException {
        if (palette < 0 || palette > 0 && palette >= palettes()) {
            throw new IllegalArgumentException("font has no palette " + palette);
        }
        ColorGlyph color = colr == null ? null : colr.glyph(glyph, palette);
        if (color == null && svg != null && svg.has(glyph)) {
            String document = svg.document(glyph);
            color = document == null ? null
                    : new ColorGlyph(new Paint.Document(SvgTable.colored(document, tables.get("CPAL"), palette)), null);
        }
        if (color == null && pictures != null) {
            Paint picture = pictures.paint(glyph);
            color = picture == null ? null : new ColorGlyph(picture, null);
        }
        return color;
    }

    /** Shapes text in this font, with what it does by default. */
    public Shaper shaper() {
        return new Shaper(this, null, Shaper.Direction.BY_TEXT, false, Map.of());
    }

    /** To write a smaller font file. It has no characters yet, but knows the features that are on by default. */
    public Subsetter subsetter() {
        return new Subsetter(this, tables, Set.of(), Shaper.usualFeatures());
    }

    /** As {@link Shaper#shape}. */
    public GlyphRun shape(String text) {
        return shaper().shape(text);
    }

    /** What shaping needs to know before it sees the text, made once for as long as it is among the newest. */
    Setup setup(Script script, ShapedRun.Way way, String language, Map<String, Integer> features) {
        Setup[] known = setups;
        for (Setup setup : known) {
            if (setup.isFor(script, way, language, features)) {
                return setup;
            }
        }
        Setup setup = new Setup(this, script, way, language, features);
        Setup[] more = new Setup[Math.min(known.length + 1, SETUPS)];
        more[0] = setup;
        System.arraycopy(known, 0, more, 1, more.length - 1);
        setups = more;
        return setup;
    }

    Metrics metrics() {
        return metrics;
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

    /** Null if there is none. */
    Bytes table(String tag) {
        return tables.get(tag);
    }
}
