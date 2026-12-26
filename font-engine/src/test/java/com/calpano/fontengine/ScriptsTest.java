package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Bounds;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

/** Scripts with rules of their own, and text from right to left. */
class ScriptsTest {

    private static final Path FONTS = Path.of("src/test/resources/fonts");

    private static Font font(String name) throws IOException {
        return Font.parse(Files.readAllBytes(FONTS.resolve(name)));
    }

    private static String glyphs(GlyphRun run) {
        return run.glyphs().stream()
                .map(g -> g.glyph() + "," + g.cluster() + "," + (int) g.advance() + "," + (int) g.dx() + "," + (int) g.dy())
                .collect(Collectors.joining(" "));
    }

    private static List<String> lines(String name) throws IOException {
        return Files.readAllLines(FONTS.resolve(name)).stream().filter(l -> !l.startsWith("#")).toList();
    }

    /** What HarfBuzz says, in fonts with the tables of OpenType, and with those of Apple. */
    private static List<String> expected() throws IOException {
        List<String> all = new ArrayList<>(lines("expected-scripts.tsv"));
        all.addAll(lines("expected-apple.tsv"));
        return all;
    }

    /** Sets what a line of the expected results asks for: the language, and perhaps vertical text or a feature. */
    private static Shaper shaper(Font font, String[] fields) {
        Shaper shaper = font.shaper().withLanguage(fields[1]);
        if (fields.length <= 4) {
            return shaper;
        }
        return fields[4].equals("ttb") ? shaper.withVertical(true) : shaper.withFeature(fields[4].substring(1), fields[4].startsWith("+") ? 1 : 0);
    }

    @Test
    void shapesAsHarfBuzzDoes() throws IOException {
        List<String> lines = expected();
        for (String line : lines) {
            String[] f = line.split("\t");
            assertWithMessage(line).that(glyphs(shaper(font(f[0]), f).shape(f[2]))).isEqualTo(f[3]);
        }
        assertThat(lines).hasSize(54);
    }

    /** A font keeps what it knows about a script; no text may change what comes after it, on whatever thread. */
    @Test
    void textsWithTheSameFontDoNotChangeEachOther() throws IOException {
        List<String> lines = expected();
        Map<String, Font> fonts = new HashMap<>();
        for (String line : lines) {
            String name = line.split("\t")[0];
            if (!fonts.containsKey(name)) {
                fonts.put(name, font(name));
            }
        }
        IntStream.range(0, 200 * lines.size()).parallel().forEach(i -> {
            String line = lines.get(i * 31 % lines.size());
            String[] f = line.split("\t");
            Shaper shaper = shaper(fonts.get(f[0]), f);
            if (i % 7 == 0) {
                shaper.withFeature("none", i).shape(f[2]); // fills what the font keeps with others
            }
            assertWithMessage(line).that(glyphs(shaper.shape(f[2]))).isEqualTo(f[3]);
        });
    }

    @Test
    void smallerFontsShapeTheSame() throws IOException {
        for (String line : expected()) {
            String[] f = line.split("\t");
            Font whole = font(f[0]);
            Font part = Font.parse((f[0].startsWith("apple") ? whole.subsetter().withAllFeatures() : whole.subsetter()).withText(f[2]).toBytes());
            GlyphRun want = shaper(whole, f).shape(f[2]);
            GlyphRun got = shaper(part, f).shape(f[2]);
            assertWithMessage(line).that(got.path(1000).toString()).isEqualTo(want.path(1000).toString());
        }
    }

    /** Apple's tables are kept as they are, and so are the numbers of the glyphs, but not what cannot be reached. */
    @Test
    void smallerFontsKeepTablesOfApple() throws IOException {
        for (String name : List.of("apple.ttf", "apple-old.ttf")) {
            Font whole = font(name);
            Font part = Font.parse(whole.subsetter().withText("abc").toBytes());
            assertThat(part.glyphCount()).isEqualTo(whole.glyphCount());
            int joined = whole.shape("abc").glyphs().get(0).glyph();
            assertThat(part.shape("abc").glyphs()).hasSize(1);
            assertThat(part.outline(joined).toString()).isEqualTo(whole.outline(joined).toString());
            int other = whole.glyph('g');
            assertThat(whole.outline(other).toString()).isNotEmpty();
            assertThat(part.outline(other).toString()).isEmpty();
        }
    }

    @Test
    void ordersTextAsUnicodeSays() throws IOException {
        List<String> lines = lines("bidi.txt");
        for (String line : lines) {
            assertWithMessage(line).that(BidiFile.check(line)).isNull();
        }
        assertThat(lines.size()).isGreaterThan(400);
    }

    private static String pieces(Font font, Shaper.Direction direction, String text) {
        return font.shaper().withDirection(direction).pieces(text).stream()
                .map(p -> text.substring(p.start(), p.end()) + ":" + p.level() + ":" + (p.script() == null ? "" : p.script().tag()))
                .collect(Collectors.joining("|"));
    }

    @Test
    void cutsTextByScriptAndDirection() throws IOException {
        Font font = font("hebrew.ttf");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "")).isEmpty();
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "12, 3")).isEqualTo("12, 3:0:");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "1 ab (я) c.")).isEqualTo("1 ab (:0:latn|я:0:cyrl|) c.:0:latn");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "ab אב 12 c")).isEqualTo("ab :0:latn|אב :1:hebr|12:2:hebr| :0:hebr|c:0:latn");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "אב 12 c")).isEqualTo("אב :1:hebr|12:2:hebr| :1:hebr|c:2:latn");
        assertThat(pieces(font, Shaper.Direction.RIGHT_TO_LEFT, "ab.")).isEqualTo("ab:2:latn|.:1:latn");
        assertThat(pieces(font, Shaper.Direction.LEFT_TO_RIGHT, "אב.")).isEqualTo("אב:1:hebr|.:0:hebr");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "日本のカナ")).isEqualTo("日本:0:hani|のカナ:0:kana");
        assertThat(pieces(font, Shaper.Direction.BY_TEXT, "س ١٢")).isEqualTo("س :1:arab|١٢:2:arab");
    }

    @Test
    void glyphsAreInTheOrderInWhichTheyAreSeen() throws IOException {
        Font font = font("hebrew.ttf");
        assertThat(font.shape("ע א").glyphs().stream().map(PlacedGlyph::cluster).toList()).containsExactly(2, 1, 0).inOrder();
        GlyphRun run = font.shape("(א");
        assertThat(run.glyphs().get(1).glyph()).isEqualTo(font.glyph(')'));
    }

    @Test
    void verticalLinesTurnWhatDoesNotStand() throws IOException {
        Font font = font("japanese.ttf");
        GlyphRun run = font.shaper().withVertical(true).shape("東A1「京」…");
        assertThat(run.vertical()).isTrue();
        assertThat(run.glyphs().stream().map(PlacedGlyph::turned).toList())
                .containsExactly(false, true, true, false, false, false, true).inOrder();
        PlacedGlyph a = run.glyphs().get(1);
        assertThat(a.advance()).isEqualTo(font.advance(a.glyph()));
        assertThat(a.dx()).isEqualTo(-(font.ascent() + font.descent()) / 2);
        assertThat(run.glyphs().get(0).advance()).isEqualTo(1000);
        assertThat(run.glyphs().get(3).glyph()).isNotEqualTo(font.glyph('「'));
        Bounds box = run.path(10, 100, 20).bounds(Affine.IDENTITY, com.calpano.vectorshapes.api.Path.Curves.EXACT, com.calpano.vectorshapes.api.Path.Arcs.EXACT);
        assertThat(box.left()).isAtLeast(94);
        assertThat(box.right()).isAtMost(106);
        assertThat(box.top()).isAtLeast(20);
        assertThat(box.bottom()).isAtMost(20 + run.width(10));
        assertThat(font.shape("東A").vertical()).isFalse();
        assertThat(font("hebrew.ttf").shaper().withVertical(true).shape("א").glyphs().get(0).turned()).isTrue();
    }

    /** Whatever is in a font, and in a text, shaping ends, and says so if it cannot go on. */
    @Test
    void refusesBrokenFonts() throws IOException {
        java.util.Random random = new java.util.Random(2);
        for (String line : expected()) {
            String[] f = line.split("\t");
            byte[] good = Files.readAllBytes(FONTS.resolve(f[0]));
            for (int i = 0; i < 250; i++) {
                byte[] bad = Arrays.copyOf(good, good.length);
                for (int k = 0; k < 12; k++) {
                    bad[random.nextInt(bad.length)] = (byte) random.nextInt();
                }
                StringBuilder text = new StringBuilder(f[2]);
                for (int k = 0; k < 4; k++) {
                    text.insert(random.nextInt(text.length()), f[2].charAt(random.nextInt(f[2].length())));
                }
                try {
                    Font.parse(bad).shaper().withVertical(i % 2 == 1).shape(text.toString()).path(10);
                } catch (IllegalArgumentException expected) {
                    assertThat(expected).hasMessageThat().isNotEmpty();
                }
            }
        }
    }
}
