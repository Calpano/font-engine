package com.calpano.fontengine;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** With small fonts; {@code tools/conformance} compares many more. */
class FontTest {

    private static byte[] file(String name) throws IOException {
        return Files.readAllBytes(Path.of("src/test/resources/fonts", name));
    }

    private static Font font(String name) throws IOException {
        return Font.parse(file(name));
    }

    @Test
    void shapesAsHarfBuzzDoes() throws IOException {
        int lines = 0;
        for (String line : Files.readAllLines(Path.of("src/test/resources/fonts/expected.tsv"))) {
            if (line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t");
            Font font = font(f[0]);
            font = f[1].equals("0") ? font : font.withAxes(Map.of("wght", Double.parseDouble(f[1])));
            String got = font.shaper().withLanguage(f[2]).shape(f[3]).glyphs().stream()
                    .map(g -> g.glyph() + "," + g.cluster() + "," + (int) g.advance() + "," + (int) g.dx() + "," + (int) g.dy())
                    .collect(Collectors.joining(" "));
            assertWithMessage(line).that(got).isEqualTo(f[4]);
            lines++;
        }
        assertThat(lines).isEqualTo(49);
    }

    @Test
    void woffIsTheSameFont() throws IOException {
        Font ttf = font("variable.ttf");
        Font woff = font("variable.woff");
        assertThat(woff.axes()).isEqualTo(ttf.axes());
        for (int glyph = 0; glyph < ttf.glyphCount(); glyph++) {
            assertThat(woff.outline(glyph).commands()).isEqualTo(ttf.outline(glyph).commands());
        }
    }

    @Test
    void measuresWhatItDraws() throws IOException {
        Font font = font("variable.ttf");
        GlyphRun run = font.shape("mm");
        assertThat(run.width(10)).isWithin(1e-9).of(2 * font.advance(font.glyph('m')) * 10 / font.unitsPerEm());
        assertThat(run.path(10, 5, 20).bounds().bottom()).isLessThan(20.5);
        assertThat(run.path(10, 5, 20).bounds().top()).isGreaterThan(10.0);
        assertThat(font.shape("").glyphs()).isEmpty();
        assertThat(font.shape(" ").path(10).commands()).isEmpty();
    }

    @Test
    void axesAreClampedAndNotRelative() throws IOException {
        Font font = font("variable.ttf");
        Axis weight = font.axes().get(0);
        Font bold = font.withAxes(Map.of("wght", 5000.0));
        assertThat(bold.shape("mm").glyphs()).isEqualTo(font.withAxes(Map.of("wght", weight.max())).shape("mm").glyphs());
        assertThat(bold.shape("mm").glyphs()).isNotEqualTo(font.shape("mm").glyphs());
        assertThat(bold.withAxes(Map.of()).shape("mm").glyphs()).isEqualTo(font.shape("mm").glyphs());
    }

    @Test
    void saysWhatItIs() throws IOException {
        Font font = font("variable.ttf");
        assertThat(font.family()).isEqualTo("Brygada 1918");
        assertThat(font.italic()).isTrue();
        assertThat(font.weight()).isEqualTo(400);
        assertThat(font.axisValues()).isEmpty();
        Font bold = font.withAxes(Map.of("wght", 5000.0, "none", 1.0));
        assertThat(bold.axisValues()).containsExactly("wght", 700.0);
        assertThat(bold.weight()).isEqualTo(700);
        assertThat(font.withAxes(Map.of("wght", 400.0)).axisValues()).containsExactly("wght", 400.0);
        Font other = font("postscript.otf");
        assertThat(other.family()).isEqualTo("Open Runde");
        assertThat(other.italic()).isFalse();
    }

    @Test
    void saysWhatIsInIt() throws IOException {
        Font font = font("variable.ttf");
        assertThat(font.name(4)).isEqualTo("Brygada 1918 Italic");
        assertThat(font.name(5)).isEqualTo("Version 3.006");
        assertThat(font.name(13)).startsWith("This Font Software is licensed under the SIL Open Font License");
        assertThat(font.name(999)).isNull();
        assertThat(font.capHeight()).isEqualTo(670);
        assertThat(font.xHeight()).isEqualTo(460);
        assertThat(font.tables().keySet()).containsExactly("GDEF", "GPOS", "GSUB", "HVAR", "OS/2", "STAT", "avar", "cmap", "fvar",
                "gasp", "glyf", "gvar", "head", "hhea", "hmtx", "loca", "maxp", "name", "post").inOrder();
        assertThat(font.tables().get("head")).isEqualTo(54);
        Font other = font("postscript.otf");
        assertThat(other.name(13)).isNull();
        assertThat(other.capHeight()).isEqualTo(2048);
        assertThat(other.xHeight()).isEqualTo(1536);
    }

    /** For tests of fallback from one font to another. */
    @Test
    void oneFontHasOtherCharacters() throws IOException {
        Font other = font("other.ttf");
        Font usual = font("variable.ttf");
        for (int c : "QXZqyz€№".codePoints().toArray()) {
            assertThat(other.glyph(c)).isNotEqualTo(0);
            assertThat(usual.glyph(c)).isEqualTo(0);
        }
        assertThat(other.glyph('A')).isNotEqualTo(0);
        assertThat(other.glyph('m')).isEqualTo(0);
    }

    @Test
    void featuresCanBeTurnedOff() throws IOException {
        Font font = font("variable.ttf");
        assertThat(font.shaper().withFeature("kern", 0).shape("AV").width(1)).isGreaterThan(font.shape("AV").width(1));
    }

    /** Where it is cut or changed, it says so or works, but nothing else happens. */
    @Test
    void refusesBrokenFonts() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> Font.parse(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> Font.parse("<html></html>".getBytes()));
        for (String name : List.of("variable.ttf", "variable.woff", "postscript.otf")) {
            byte[] good = file(name);
            java.util.Random random = new java.util.Random(1);
            for (int i = 0; i < 1500; i++) {
                byte[] bad = i % 3 == 0 ? Arrays.copyOf(good, random.nextInt(good.length)) : good.clone();
                for (int k = 0; k < 8 && bad.length > 0; k++) {
                    bad[random.nextInt(bad.length)] = (byte) random.nextInt();
                }
                try {
                    Font font = Font.parse(bad);
                    font = font.axes().isEmpty() ? font : font.withAxes(Map.of("wght", 600.0));
                    font.shape("AV fi x\u0323\u0301 Ți").path(10);
                } catch (IllegalArgumentException expected) {
                    assertThat(expected).hasMessageThat().isNotEmpty();
                }
            }
        }
    }
}
