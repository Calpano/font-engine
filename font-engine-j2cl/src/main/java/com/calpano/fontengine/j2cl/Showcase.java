package com.calpano.fontengine.j2cl;

import com.calpano.fontengine.Axis;
import com.calpano.fontengine.Font;
import com.calpano.fontengine.GlyphRun;
import com.calpano.fontengine.PlacedGlyph;
import com.calpano.fontengine.svg.SvgGlyphs;
import com.calpano.fontengine.woff2.Woff2;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.value.SvgColor;
import jsinterop.annotations.JsType;

import java.util.HashMap;
import java.util.Map;

/** Shapes and draws with a font, in the corners where Java and JavaScript differ. */
@JsType(namespace = "fontengine")
public final class Showcase {

    /** What one of the test fonts has a picture for. */
    private static final String PICTURE = "simple_radial";
    private static final String[] TEXTS = {"AVATAR fi ffi To, Te.", "x\u0323\u0301 m\u0301\u0302 e\u0301", "\u0386\u03ac\u03ad\u03c9\u03c2",
            "\u0429\u0438\u0301 \u0431\u0432\u0433\u0434\u0436", "f\u200ci s\u00ads 1234 \u2603 \ud83c\udf1e AV\u0416\u03a3"};

    private Showcase() {
    }

    /** @param file the bytes of a font, one in each {@code char} */
    public static String render(String file) {
        byte[] bytes = new byte[file.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) file.charAt(i);
        }
        Font font = Woff2.isWoff2(bytes) ? Woff2.parse(bytes) : Font.parse(bytes);
        StringBuilder b = new StringBuilder();
        Font smaller = Font.parse(font.subsetter().withText(TEXTS[1] + TEXTS[4] + "\ud83e\uddec" + PICTURE).withFeature("smcp").toBytes());
        if (font.palettes() > 0 || font.isColored(font.glyph(0x1f600)) || font.isColored(font.shape(PICTURE).glyphs().get(0).glyph())) {
            return colored(font) + colored(smaller);
        }
        draw(smaller, b);
        draw(font, b);
        if (!font.axes().isEmpty()) {
            draw(font.withAxes(Map.of("wght", 612.5)), b);
        }
        for (int cut = 1; cut < bytes.length; cut += bytes.length / 7) {
            byte[] part = new byte[cut];
            System.arraycopy(bytes, 0, part, 0, cut);
            try {
                (Woff2.isWoff2(part) ? Woff2.parse(part) : Font.parse(part)).shape(TEXTS[0]).path(10);
                b.append("accepted\n");
            } catch (IllegalArgumentException e) {
                b.append(e.getMessage()).append('\n');
            }
        }
        return b.toString();
    }

    /** All color glyphs, by the characters where the test fonts have them, with all axes a bit off. */
    private static String colored(Font font) {
        Map<String, Double> axes = new HashMap<>();
        for (Axis axis : font.axes()) {
            axes.put(axis.tag(), axis.defaultValue() + (axis.max() - axis.min()) / 30);
        }
        SvgG all = new SvgG();
        for (Font f : new Font[]{font, font.withAxes(axes)}) {
            for (int c = 0xF0000; c < 0x100000; c++) {
                if (f.glyph(c) != 0) {
                    SvgGlyphs.DEFAULT.withPalette(1).add(all, f.shape(Character.toString(c)), 50, 0, 0);
                }
            }
            SvgGlyphs.DEFAULT.withTextColor(SvgColor.BLACK)
                    .add(all, f.shape("\ud83d\ude00\ud83e\uddec\ud83d\ude00\ud83c\udf08" + PICTURE), 16.5, 1.0 / 3, 20);
        }
        return all.toString();
    }

    private static void draw(Font font, StringBuilder b) {
        b.append((int) font.ascent()).append(' ').append((int) font.descent()).append(' ').append((int) font.lineGap()).append('\n');
        for (String text : TEXTS) {
            for (String language : new String[]{"en", "bg", "ro"}) {
                GlyphRun run = font.shaper().withLanguage(language).withFeature("smcp", 1).shape(text);
                for (PlacedGlyph g : run.glyphs()) {
                    b.append(g.glyph()).append(',').append(g.cluster()).append(',').append((int) g.advance()).append(',')
                            .append((int) g.dx()).append(',').append((int) g.dy()).append(' ');
                }
                b.append('\n');
            }
            b.append(font.shape(text).path(16.5, 1.0 / 3, 20)).append('\n');
        }
    }
}
