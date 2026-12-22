package com.calpano.fontengine.j2cl;

import com.calpano.fontengine.Axis;
import com.calpano.fontengine.Font;
import com.calpano.fontengine.GlyphRun;
import com.calpano.fontengine.PlacedGlyph;
import com.calpano.fontengine.Shaper;
import com.calpano.fontengine.woff2.Woff2;
import com.calpano.vectorshapes.api.Bounds;
import com.calpano.vectorshapes.api.Path;
import com.calpano.vectorshapes.api.PathCommand;
import jsinterop.annotations.JsType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the demo page asks of a font: facts as JSON, drawings as SVG, with the helper lines in pink. */
@JsType(namespace = "fontengine")
public final class Demo {

    private static final String LINE = "rgb(236 72 153 / 0.45)";
    private static final String BASE = "rgb(236 72 153 / 0.8)";
    private static final String LABEL = "rgb(219 39 119)";
    private static final String UI = "system-ui, sans-serif";
    private static final double LABELS = 130;
    private static final String[] NAMES = {"copyright", "0", "family", "1", "style", "2", "uniqueId", "3", "fullName", "4", "version",
            "5", "postScriptName", "6", "trademark", "7", "manufacturer", "8", "designer", "9", "description", "10", "vendorUrl", "11",
            "designerUrl", "12", "license", "13", "licenseUrl", "14", "sampleText", "19"};

    private final Font font;
    private final String format;
    private final Map<String, Double> axes;

    private Demo(Font font, String format, Map<String, Double> axes) {
        this.font = font;
        this.format = format;
        this.axes = axes;
    }

    /**
     * @param file       the bytes of a font, one in each {@code char}
     * @param dictionary the same for that of Brotli, or null to take the built-in one
     * @throws IllegalArgumentException if the font is broken
     */
    public static Demo open(String file, String dictionary) throws IllegalArgumentException {
        byte[] bytes = bytes(file);
        if (Woff2.isWoff2(bytes)) {
            return new Demo(dictionary == null ? Woff2.parse(bytes) : Woff2.parse(bytes, bytes(dictionary)), "WOFF2", Map.of());
        }
        String format = bytes.length < 4 ? "?" : bytes[0] == 'w' && bytes[3] == 'F' ? "WOFF" : bytes[0] == 'O' ? "OTF"
                : bytes[0] == 't' && bytes[1] == 't' ? "TTC" : "TTF";
        return new Demo(Font.parse(bytes), format, Map.of());
    }

    /** The message of what {@link #open} or another method threw, for the page to show. */
    public static String message(Object thrown) {
        return thrown instanceof Throwable t && t.getMessage() != null ? t.getMessage() : String.valueOf(thrown);
    }

    private static byte[] bytes(String file) {
        byte[] bytes = new byte[file.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) file.charAt(i);
        }
        return bytes;
    }

    /** The same font with this value on an axis, and the values set before on the others. */
    public Demo withAxis(String tag, double value) {
        Map<String, Double> values = new HashMap<>(axes);
        values.put(tag, value);
        return new Demo(font.withAxes(values), format, values);
    }

    /** What the font says of itself, its metrics, axes and tables, as JSON. */
    public String info() {
        Json j = new Json().open('{');
        j.key("format").string(format);
        for (int i = 0; i < NAMES.length; i += 2) {
            String text = font.name(Integer.parseInt(NAMES[i + 1]));
            if (text != null) {
                j.key(NAMES[i]).string(text);
            }
        }
        j.key("weight").number(font.weight()).key("italic").raw(font.italic() ? "true" : "false");
        j.key("unitsPerEm").number(font.unitsPerEm()).key("ascent").number(font.ascent()).key("descent").number(font.descent());
        j.key("lineGap").number(font.lineGap()).key("capHeight").number(font.capHeight()).key("xHeight").number(font.xHeight());
        j.key("glyphCount").number(font.glyphCount()).key("palettes").number(font.palettes());
        j.key("axes").open('[');
        for (Axis axis : font.axes()) {
            Double value = axes.get(axis.tag());
            j.open('{').key("tag").string(axis.tag()).key("min").number(axis.min()).key("default").number(axis.defaultValue())
                    .key("max").number(axis.max()).key("value").number(value == null ? axis.defaultValue() : value).close('}');
        }
        j.close(']').key("tables").open('{');
        for (Map.Entry<String, Integer> table : font.tables().entrySet()) {
            j.key(table.getKey()).number(table.getValue());
        }
        return j.close('}').close('}').toString();
    }

    /** The glyph of a character, or 0 if the font has none. */
    public int glyphOf(int character) {
        return font.glyph(character);
    }

    public int glyphCount() {
        return font.glyphCount();
    }

    /** A line of text with all vertical metrics of the font, labelled on the right. */
    public String metrics(String text, double size) {
        GlyphRun run = font.shape(text);
        double s = size / font.unitsPerEm();
        double gap = Math.max(0, font.lineGap());
        double top = Math.max(font.ascent(), font.capHeight()) * s + 12;
        double width = run.width(size) + 24 + LABELS;
        double height = top + (gap - font.descent()) * s + 12;
        Svg svg = new Svg(width, height);
        double right = width - LABELS;
        svg.line(0, top, right, top, BASE, 1.5).label(right + 6, top, "baseline 0");
        metric(svg, right, top - font.ascent() * s, "ascent", font.ascent());
        metric(svg, right, top - font.capHeight() * s, "cap height", font.capHeight());
        metric(svg, right, top - font.xHeight() * s, "x-height", font.xHeight());
        metric(svg, right, top - font.descent() * s, "descent", font.descent());
        if (gap > 0) {
            metric(svg, right, top + (gap - font.descent()) * s, "line gap", gap);
        }
        svg.path(run.path(size, 12, top).toString(), null);
        return svg.toString();
    }

    private void metric(Svg svg, double right, double y, String name, double value) {
        if (value != 0 || "descent".equals(name)) {
            svg.line(0, y, right, y, LINE, 1).label(right + 6, y, name + " " + number(value));
        }
    }

    /**
     * One glyph in its box: the vertical metrics, where it starts and where the next one does; in detail also the points of its outline and
     * labels.
     */
    public String glyph(int glyph, double size, boolean detail) {
        double s = size / font.unitsPerEm();
        Path outline = font.outline(glyph);
        double advance = font.advance(glyph);
        double left = 0;
        double right = advance;
        double up = Math.max(font.ascent(), font.capHeight());
        double down = font.descent();
        if (!outline.commands().isEmpty()) {
            Bounds b = outline.bounds();
            left = Math.min(left, b.left());
            right = Math.max(right, b.right());
            up = Math.max(up, Math.max(b.top(), b.bottom()));
            down = Math.min(down, Math.min(b.top(), b.bottom()));
        }
        if (right - left < font.unitsPerEm() / 4.0) {
            right = left + font.unitsPerEm() / 4.0;
        }
        double pad = detail ? 24 : 8;
        double x0 = pad - left * s;
        double base = pad + up * s;
        Svg svg = new Svg((right - left) * s + 2 * pad + (detail ? LABELS : 0), (up - down) * s + 2 * pad);
        double end = (right - left) * s + 2 * pad;
        double[] heights = {font.ascent(), font.capHeight(), font.xHeight(), font.descent()};
        String[] names = {"ascent", "cap height", "x-height", "descent"};
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] != 0) {
                svg.line(0, base - heights[i] * s, end, base - heights[i] * s, LINE, 1);
                if (detail) {
                    svg.label(end + 6, base - heights[i] * s, names[i] + " " + number(heights[i]));
                }
            }
        }
        svg.line(0, base, end, base, BASE, 1.5);
        svg.line(x0, 0, x0, svg.height, LINE, 1);
        svg.line(x0 + advance * s, 0, x0 + advance * s, svg.height, LINE, 1);
        if (detail) {
            svg.label(end + 6, base, "baseline 0");
            svg.label(x0 + advance * s + 4, svg.height - 8, "advance " + number(advance));
            svg.label(x0 + 4, 8, "origin 0");
        }
        svg.raw("<path transform=\"matrix(" + scale(s) + " 0 0 " + scale(-s) + " " + number(x0) + " " + number(base) + ")\" d=\""
                + outline + "\" fill=\"currentColor\"" + (detail ? " fill-opacity=\"0.25\" stroke=\"currentColor\" stroke-width=\""
                + scale(1 / s) + "\"" : "") + "/>");
        if (detail) {
            points(svg, outline, s, x0, base);
        }
        return svg.toString();
    }

    /** Points on the outline filled, control points hollow, with lines to the points they belong to. */
    private static void points(Svg svg, Path outline, double s, double x0, double base) {
        double x = 0;
        double y = 0;
        double startX = 0;
        double startY = 0;
        for (PathCommand c : outline.commands()) {
            List<Double> a = c.arguments();
            double dx = c.relative() ? x : 0;
            double dy = c.relative() ? y : 0;
            switch (c.type()) {
                case CLOSE -> {
                    x = startX;
                    y = startY;
                    continue;
                }
                case HORIZONTAL -> x = a.get(0) + dx;
                case VERTICAL -> y = a.get(0) + dy;
                default -> {
                    for (int i = 0; i + 3 < a.size() && c.type() != PathCommand.Type.ARC; i += 2) {
                        double cx = x0 + (a.get(i) + dx) * s;
                        double cy = base - (a.get(i + 1) + dy) * s;
                        if (i == 0) {
                            svg.line(x0 + x * s, base - y * s, cx, cy, BASE, 0.75);
                        }
                        svg.raw("<circle cx=\"" + number(cx) + "\" cy=\"" + number(cy) + "\" r=\"2.5\" style=\"fill:var(--bg,#fff)\" stroke=\""
                                + LABEL + "\"/>");
                    }
                    int n = a.size();
                    if (n >= 4 && c.type() != PathCommand.Type.ARC) {
                        svg.line(x0 + (a.get(n - 4) + dx) * s, base - (a.get(n - 3) + dy) * s, x0 + (a.get(n - 2) + dx) * s,
                                base - (a.get(n - 1) + dy) * s, BASE, 0.75);
                    }
                    x = a.get(n - 2) + dx;
                    y = a.get(n - 1) + dy;
                }
            }
            if (c.type() == PathCommand.Type.MOVE) {
                startX = x;
                startY = y;
            }
            svg.raw("<circle cx=\"" + number(x0 + x * s) + "\" cy=\"" + number(base - y * s) + "\" r=\"3\" fill=\"" + LABEL + "\"/>");
        }
    }

    /**
     * Shapes a text and draws it, with the baseline, ascent and descent, and where each glyph starts. As JSON: {@code svg},
     * {@code width} and {@code glyphs}, each as glyph, cluster, advance, dx and dy.
     *
     * @param features such as {@code smcp,-liga}
     */
    public String text(String text, double size, String language, String features, boolean vertical) {
        Shaper shaper = font.shaper().withVertical(vertical);
        if (language != null && !language.isEmpty()) {
            shaper = shaper.withLanguage(language);
        }
        int from = 0;
        while (features != null && from < features.length()) {
            int comma = features.indexOf(',', from);
            String feature = features.substring(from, comma < 0 ? features.length() : comma).trim();
            from = comma < 0 ? features.length() : comma + 1;
            boolean off = feature.startsWith("-");
            String tag = off ? feature.substring(1) : feature;
            if (tag.length() == 4) {
                shaper = shaper.withFeature(tag, off ? 0 : 1);
            }
        }
        GlyphRun run = shaper.shape(text);
        double s = size / font.unitsPerEm();
        double length = run.width(size);
        Svg svg;
        if (vertical) {
            double across = (font.ascent() - font.descent()) * s;
            svg = new Svg(across + 24, length + 24);
            double middle = 12 + across / 2;
            svg.line(middle, 0, middle, svg.height, BASE, 1.5);
            double y = 12;
            for (PlacedGlyph g : run.glyphs()) {
                svg.line(0, y, svg.width, y, LINE, 1);
                y += g.advance() * s;
            }
            svg.line(0, y, svg.width, y, LINE, 1);
            svg.path(run.path(size, middle, 12).toString(), null);
        } else {
            double top = 12 + font.ascent() * s;
            svg = new Svg(length + 24, (font.ascent() - font.descent()) * s + 24);
            svg.line(0, top - font.ascent() * s, svg.width, top - font.ascent() * s, LINE, 1);
            svg.line(0, top - font.descent() * s, svg.width, top - font.descent() * s, LINE, 1);
            svg.line(0, top, svg.width, top, BASE, 1.5);
            double x = 12;
            for (PlacedGlyph g : run.glyphs()) {
                svg.line(x, 4, x, svg.height - 4, LINE, 1);
                x += g.advance() * s;
            }
            svg.line(x, 4, x, svg.height - 4, LINE, 1);
            svg.path(run.path(size, 12, top).toString(), null);
        }
        Json j = new Json().open('{').key("svg").string(svg.toString()).key("width").number(length).key("glyphs").open('[');
        for (PlacedGlyph g : run.glyphs()) {
            j.open('[').number(g.glyph()).number(g.cluster()).number(g.advance()).number(g.dx()).number(g.dy()).close(']');
        }
        return j.close(']').close('}').toString();
    }

    /** Whole numbers without decimals, others with up to two. */
    static String number(double value) {
        double rounded = Math.round(value * 100) / 100.0;
        if (rounded == Math.rint(rounded) && Math.abs(rounded) < 1e9) {
            return Integer.toString((int) rounded);
        }
        return Double.toString(rounded);
    }

    /** A scale, with up to seven decimals: two would move outlines far from their points. */
    static String scale(double value) {
        double rounded = Math.round(value * 1e7) / 1e7;
        if (rounded == Math.rint(rounded) && Math.abs(rounded) < 1e9) {
            return Integer.toString((int) rounded);
        }
        String text = Double.toString(rounded);
        int e = text.indexOf('E');
        if (e < 0) {
            return text;
        }
        int exponent = Integer.parseInt(text.substring(e + 1));
        String digits = text.substring(0, e).replace(".", "").replace("-", "");
        StringBuilder b = new StringBuilder(rounded < 0 ? "-0." : "0.");
        for (int i = -1; i > exponent; i--) {
            b.append('0');
        }
        return b.append(digits).toString();
    }

    /** Writes SVG elements into a root of a size. */
    private static final class Svg {
        private final double width;
        private final double height;
        private final StringBuilder b = new StringBuilder();

        Svg(double width, double height) {
            this.width = Math.ceil(width);
            this.height = Math.ceil(height);
        }

        Svg line(double x1, double y1, double x2, double y2, String color, double strokeWidth) {
            b.append("<line x1=\"").append(number(x1)).append("\" y1=\"").append(number(y1)).append("\" x2=\"").append(number(x2))
                    .append("\" y2=\"").append(number(y2)).append("\" stroke=\"").append(color).append("\" stroke-width=\"")
                    .append(number(strokeWidth)).append("\"/>");
            return this;
        }

        Svg label(double x, double y, String text) {
            b.append("<text x=\"").append(number(x)).append("\" y=\"").append(number(y + 4)).append("\" font-family=\"").append(UI)
                    .append("\" font-size=\"11\" fill=\"").append(LABEL).append("\">").append(text).append("</text>");
            return this;
        }

        Svg path(String d, String fill) {
            b.append("<path d=\"").append(d).append("\" fill=\"").append(fill == null ? "currentColor" : fill).append("\"/>");
            return this;
        }

        Svg raw(String element) {
            b.append(element);
            return this;
        }

        @Override
        public String toString() {
            return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + number(width) + "\" height=\"" + number(height)
                    + "\" viewBox=\"0 0 " + number(width) + " " + number(height) + "\">" + b + "</svg>";
        }
    }

    /** Writes JSON, with commas where they belong. */
    private static final class Json {
        private final StringBuilder b = new StringBuilder();
        private boolean first = true;

        Json open(char bracket) {
            comma();
            b.append(bracket);
            first = true;
            return this;
        }

        Json close(char bracket) {
            b.append(bracket);
            first = false;
            return this;
        }

        Json key(String key) {
            string(key);
            b.append(':');
            first = true;
            return this;
        }

        Json number(double value) {
            return raw(Demo.number(value));
        }

        Json raw(String value) {
            comma();
            b.append(value);
            return this;
        }

        Json string(String value) {
            comma();
            b.append('"');
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c == '"' || c == '\\') {
                    b.append('\\').append(c);
                } else if (c < 0x20) {
                    String hex = Integer.toHexString(c);
                    b.append("\\u00").append(hex.length() < 2 ? "0" : "").append(hex);
                } else {
                    b.append(c);
                }
            }
            b.append('"');
            return this;
        }

        private void comma() {
            if (!first) {
                b.append(',');
            }
            first = false;
        }

        @Override
        public String toString() {
            return b.toString();
        }
    }
}
