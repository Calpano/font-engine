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

    /** For the test fonts of scripts with rules of their own; the first character says which font a text is for. */
    private static final String[] SCRIPTS = {
            "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0645 \u0628\u0650\u0633\u0652\u0645\u0650 "
                    + "\u0671\u0644\u0644\u064e\u0651\u0647\u0650 \u0644\u0627 \u0635 (\u0661\u0662\u0663) "
                    + "\u0645 \u06f1\u06f2\u06f3\u06f4\u06f5\u06f6\u06f7 \u0628\u200d\u062a\u200c\u062b",
            "\u05e9\u05b8\u05c1\u05dc\u05d5\u05b9\u05dd \u05e2\u05d5\u05dc\u05dd \u05d1\u05b0\u05bc\u05e8"
                    + "\u05b5\u05d0\u05e9\u05b4\u05c1\u05d9\u05ea (\u05d0)",
            "\u0939\u093f\u0928\u094d\u0926\u0940 \u0915\u094d\u0937\u0924\u094d\u0930\u093f\u092f \u0930"
                    + "\u094d\u0915\u093f \u0936\u094d\u0930\u0940\u092e\u093e\u0928\u094d \u0938\u094d\u0924"
                    + "\u094d\u0930\u0940 \u0930\u094d\u200d\u092f \u0915\u094d\u200c\u0937 \u093f \u094d "
                    + "\u0915\u0915\u093c",
            "\u0d2e\u0d32\u0d2f\u0d3e\u0d33\u0d02 \u0d15\u0d4d\u0d30\u0d3f\u0d38\u0d4d\u0d24\u0d4d\u0d2f"
                    + "\u0d7b \u0d15\u0d4a\u0d1f\u0d3f \u0d28\u0d4d\u0d31\u0d46 \u0d2a\u0d4d\u0d30\u0d4b",
            "\u1797\u17b6\u179f\u17b6\u1781\u17d2\u1798\u17c2\u179a \u179f\u17d2\u179a\u17bb\u1780 \u1780"
                    + "\u17be\u178f \u17d2\u1780",
            "\u1019\u103c\u1014\u103a\u1019\u102c\u1018\u102c\u101e\u102c \u1000\u103b\u1031\u102c\u1004\u103a"
                    + "\u1038 \u1021\u1004\u103a\u1039\u1002\u102b",
            "\u0e20\u0e32\u0e29\u0e32\u0e44\u0e17\u0e22 \u0e19\u0e49\u0e33 \u0e17\u0e35\u0e48\u0e19\u0e35"
                    + "\u0e48 \u0e1b\u0e31\u0e49\u0e19",
            "\u1b05\u1b13\u1b44\u1b31\u1b2d\u1b29\u1b2e\u1b36 \u1b13\u1b3e\u1b22\u1b40 \u1b44\u1b13",
            "\ud55c\uad6d\uc5b4 \u1112\u1161\u11ab\u1100\u116e\u11a8 \u1112\u119e\u11ab",
            "\u7e26\u66f8\u304d\u3001\u300c\u304d\u3087\u3046\u300d\u30fc\u30c3\u2026\u3002AB12 \u304b\u3099\u6771\u4eac",
            "jb fg fga de dd ab abc abd ha bb ia ei gja a\u0301 ab\u0301 cc ci \u05d0\u05d1 \u6771\u6771"};

    private Showcase() {
    }

    private static byte[] bytes(String file) {
        byte[] bytes = new byte[file.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) file.charAt(i);
        }
        return bytes;
    }

    /**
     * @param file       the bytes of a font, one in each {@code char}
     * @param dictionary the same for that of Brotli, or null to take the built-in one
     */
    public static String render(String file, String dictionary) {
        byte[] bytes = bytes(file);
        Font font = !Woff2.isWoff2(bytes) ? Font.parse(bytes) : dictionary == null ? Woff2.parse(bytes) : Woff2.parse(bytes, bytes(dictionary));
        StringBuilder b = new StringBuilder();
        Font smaller = Font.parse(font.subsetter().withText(TEXTS[1] + TEXTS[4] + "\ud83e\uddec" + PICTURE).withFeature("smcp").toBytes());
        if (font.palettes() > 0 || font.isColored(font.glyph(0x1f600)) || font.isColored(font.shape(PICTURE).glyphs().get(0).glyph())) {
            return colored(font) + colored(smaller);
        }
        draw(smaller, b);
        draw(font, b);
        for (String text : SCRIPTS) {
            if (font.glyph(text.codePointAt(0)) != 0) {
                Font part = Font.parse(font.subsetter().withText(text).toBytes());
                b.append(glyphs(font.shape(text + " abc 12"))).append('\n').append(part.shape(text).path(16.5)).append('\n')
                        .append(part.shaper().withVertical(true).shape(text + " abc").path(16.5)).append('\n');
            }
        }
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
                b.append(glyphs(run)).append('\n');
            }
            b.append(font.shape(text).path(16.5, 1.0 / 3, 20)).append('\n');
        }
    }

    private static String glyphs(GlyphRun run) {
        StringBuilder b = new StringBuilder();
        for (PlacedGlyph g : run.glyphs()) {
            b.append(g.glyph()).append(',').append(g.cluster()).append(',').append((int) g.advance()).append(',')
                    .append((int) g.dx()).append(',').append((int) g.dy()).append(' ');
        }
        return b.toString();
    }
}
