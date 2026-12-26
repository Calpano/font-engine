package com.calpano.fontengine;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

/** With small fonts; {@code tools/conformance/subset.py} checks many more, with HarfBuzz. */
class SubsetterTest {

    private static byte[] file(String name) throws IOException {
        return Files.readAllBytes(Path.of("src/test/resources/fonts", name));
    }

    private static void drawsTheSame(Font whole, Font smaller, String language, String text) {
        GlyphRun a = whole.shaper().withLanguage(language).shape(text);
        GlyphRun b = smaller.shaper().withLanguage(language).shape(text);
        assertWithMessage(text).that(b.width(100)).isEqualTo(a.width(100));
        assertWithMessage(text).that(b.path(100).commands()).isEqualTo(a.path(100).commands());
    }

    @Test
    void drawsTheSameWithFewerGlyphs() throws IOException {
        String text = "AVATAR fi \u021ai\u0219ti x\u0323\u0301 e\u0301 \u0429\u0438\u0301";
        for (String name : List.of("variable.ttf", "variable.woff", "postscript.otf", "postscript-variable.otf")) {
            Font whole = Font.parse(file(name));
            byte[] file = whole.subsetter().withText(text).toBytes();
            Font smaller = Font.parse(file);
            assertThat(smaller.glyphCount()).isLessThan(whole.glyphCount());
            assertThat(smaller.glyph('W')).isEqualTo(0);
            assertThat(smaller.family()).isEqualTo(whole.family());
            assertThat(smaller.axes()).isEqualTo(whole.axes());
            for (double weight : new double[]{400, 612.5, 700}) {
                Map<String, Double> axes = Map.of("wght", weight);
                for (String language : List.of("en", "ro", "bg")) {
                    drawsTheSame(whole.withAxes(axes), smaller.withAxes(axes), language, text);
                }
            }
        }
    }

    /** With {@code avar} of version 2, also where nothing is set. */
    @Test
    void axesThatDependOnEachOtherStayTheSame() throws IOException {
        for (String name : List.of("avar2-parametric.ttf", "avar2-plain.ttf", "avar2-postscript.otf")) {
            Font whole = Font.parse(file(name));
            String text = name.endsWith("otf") ? "AVA" : "nn";
            Font smaller = Font.parse(whole.subsetter().withText(text).toBytes());
            assertThat(smaller.glyphCount()).isLessThan(whole.glyphCount());
            for (Map<String, Double> axes : List.of(Map.<String, Double>of(), Map.of("wght", 650.0), Map.of("wght", 900.0, "wdth", 60.0, "opsz", 99.0))) {
                drawsTheSame(whole.withAxes(axes), smaller.withAxes(axes), "en", text);
            }
        }
    }

    @Test
    void keepsOtherFeaturesOnlyIfAsked() throws IOException {
        Subsetter subsetter = Font.parse(file("postscript-variable.otf")).subsetter().withText("abc 123");
        int usual = Font.parse(subsetter.toBytes()).glyphCount();
        int all = Font.parse(subsetter.withAllFeatures().toBytes()).glyphCount();
        assertThat(usual).isLessThan(all);
    }

    @Test
    void colorGlyphsStayTheSame() throws IOException {
        Font whole = Font.parse(file("emoji.ttf"));
        String dna = "\ud83e\uddec";
        Font smaller = Font.parse(whole.subsetter().withText(dna).toBytes());
        assertThat(smaller.glyphCount()).isLessThan(whole.glyphCount());
        assertThat(paint(smaller, dna.codePointAt(0))).isEqualTo(paint(whole, dna.codePointAt(0)));
        Font paints = Font.parse(file("paints.ttf"));
        int compared = 0;
        for (int c = 0xF0000; c < 0xF2000; c++) {
            if (paints.glyph(c) != 0) {
                Font one = Font.parse(paints.subsetter().withText(Character.toString(c)).toBytes());
                Map<String, Double> axes = Map.of("GRX0", 70.0, "ROTA", 20.0);
                assertThat(paint(one, c)).isEqualTo(paint(paints, c));
                assertThat(paint(one.withAxes(axes), c)).isEqualTo(paint(paints.withAxes(axes), c));
                compared++;
            }
        }
        assertThat(compared).isGreaterThan(10);
    }

    /** As text, in which paths are written out. */
    private static String paint(Font font, int c) {
        return font.colorGlyph(font.glyph(c), 0).toString();
    }

    @Test
    void nothingIsAlsoAFont() throws IOException {
        Font font = Font.parse(Font.parse(file("variable.ttf")).subsetter().toBytes());
        assertThat(font.glyph('A')).isEqualTo(0);
        assertThat(font.shape("A").glyphs()).hasSize(1);
    }

    @Test
    void damagedFontsAreRefusedOrWork() throws IOException {
        Random random = new Random(7);
        for (String name : List.of("variable.ttf", "postscript.otf", "postscript-variable.otf", "emoji.ttf", "paints.ttf")) {
            byte[] whole = file(name);
            for (int i = 0; i < 500; i++) {
                byte[] file = whole.clone();
                for (int k = random.nextInt(8); k >= 0; k--) {
                    file[random.nextInt(file.length)] = (byte) random.nextInt(256);
                }
                try {
                    Font.parse(file).subsetter().withText("AVfi\u0219x\u0301\ud83e\uddec").withAllFeatures().toBytes();
                } catch (IllegalArgumentException e) {
                    assertThat(e.getMessage()).isNotNull();
                } catch (RuntimeException e) {
                    throw new AssertionError(name + " " + i, e);
                }
            }
        }
    }
}
