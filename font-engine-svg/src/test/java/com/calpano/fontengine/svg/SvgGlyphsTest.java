package com.calpano.fontengine.svg;

import com.calpano.fontengine.Font;
import com.calpano.fontengine.Paint;
import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.element.SvgPath;
import com.calpano.vectorshapes.element.SvgUse;
import com.calpano.vectorshapes.trait.ICoreAttributes;
import com.calpano.vectorshapes.value.SvgColor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What the pictures look like is compared with Chrome by {@code tools/conformance/color.py}. */
class SvgGlyphsTest {

    private static final String GRIN = "\ud83d\ude00";
    private static final String DNA = "\ud83e\uddec";

    private static byte[] file(String name) throws IOException {
        return Files.readAllBytes(Path.of("../font-engine/src/test/resources/fonts", name));
    }

    private static List<String> ids(SvgG drawing) {
        List<String> ids = new ArrayList<>();
        drawing.find(e -> true).forEach(e -> {
            if (e instanceof ICoreAttributes<?> c && c.id() != null) {
                ids.add(c.id());
            }
        });
        return ids;
    }

    @Test
    void drawsTheSameEmojiOnce() throws IOException {
        Font font = Font.parse(file("emoji.ttf"));
        SvgG group = SvgGlyphs.DEFAULT.add(new SvgG(), font.shape(GRIN + DNA + GRIN), 100, 0, 100);
        List<?> uses = group.find(e -> e instanceof SvgUse);
        assertThat(uses).hasSize(1);
        assertThat(((SvgUse) uses.get(0)).x()).isWithin(0.01).of(2.0 * font.advance(font.shape(GRIN).glyphs().get(0).glyph()) * 100 / font.unitsPerEm());
        assertThat(group.toString()).contains("Gradient");
    }

    @Test
    void idsAreUniqueInTheDrawing() throws IOException {
        Font font = Font.parse(file("emoji.ttf"));
        SvgG drawing = new SvgG();
        SvgGlyphs.DEFAULT.add(drawing, font.shape(GRIN + DNA + GRIN), 100, 0, 100);
        SvgGlyphs.DEFAULT.add(drawing, font.shape(DNA + DNA + GRIN), 100, 0, 200);
        assertThat(ids(drawing)).isNotEmpty();
        assertThat(ids(drawing)).containsNoDuplicates();
    }

    @Test
    void plainTextIsOnePathInTheColorOfTheText() throws IOException {
        Font font = Font.parse(file("variable.ttf"));
        assertThat(font.palettes()).isEqualTo(0);
        assertThat(font.colorGlyph(font.glyph('A'), 0)).isNull();
        SvgG group = SvgGlyphs.DEFAULT.withTextColor(new SvgColor(1, 2, 3)).withPalette(5).add(new SvgG(), font.shape("AV"), 20, 5, 30);
        assertThat(group.fill()).isEqualTo(new SvgColor(1, 2, 3));
        assertThat(group.childElements()).hasSize(1);
        assertThat(((SvgPath) group.childElements().get(0)).d().commands()).isEqualTo(font.shape("AV").path(20, 5, 30).commands());
    }

    @Test
    void palettesAndTheColorOfTheText() throws IOException {
        Font font = Font.parse(file("paints.ttf"));
        assertThat(font.palettes()).isEqualTo(3);
        assertThrows(IllegalArgumentException.class, () -> font.colorGlyph(1, 3));
        boolean differs = false;
        boolean ofText = false;
        for (int glyph = 0; glyph < font.glyphCount(); glyph++) {
            if (font.isColored(glyph)) {
                differs |= !font.colorGlyph(glyph, 0).equals(font.colorGlyph(glyph, 1));
                ofText |= font.colorGlyph(glyph, 0).toString().contains("ofText=true");
            }
        }
        assertThat(differs).isTrue();
        assertThat(ofText).isTrue();
    }

    @Test
    void gradientsVary() throws IOException {
        Font font = Font.parse(file("paints.ttf"));
        Font other = font.withAxes(Map.of("GRX0", 100.0, "GRR1", 50.0));
        int changed = 0;
        for (int glyph = 0; glyph < font.glyphCount(); glyph++) {
            if (font.isColored(glyph) && radial(font.colorGlyph(glyph, 0).paint()) instanceof Paint.Radial a) {
                Paint.Radial b = radial(other.colorGlyph(glyph, 0).paint());
                assertThat(b.x0()).isWithin(0.1).of(a.x0() + 100);
                assertThat(b.r1()).isWithin(0.1).of(a.r1() + 50);
                changed++;
            }
        }
        assertThat(changed).isGreaterThan(0);
    }

    @Test
    void drawsPicturesAndSvgAlsoOfSmallerFonts() throws IOException {
        for (String name : List.of("emoji-sbix.ttf", "emoji-cbdt.ttf", "emoji-svg.ttf")) {
            Font font = Font.parse(file(name));
            List<String> texts = name.contains("svg") ? List.of("simple_linear", "radial_reflect", "gradient_stop_opacity")
                    : List.of("\ud83d\ude00", "\ud83e\uddec");
            for (String text : texts) {
                Font smaller = Font.parse(font.subsetter().withText(text).toBytes());
                String whole = SvgGlyphs.DEFAULT.withIdPrefix("x").add(new SvgG(), font.shape(text), 20, 0, 0).toString();
                assertThat(whole).contains(name.contains("svg") ? "url(#x" : "data:image/png;base64,iVBORw0KGgo");
                assertThat(SvgGlyphs.DEFAULT.withIdPrefix("x").add(new SvgG(), smaller.shape(text), 20, 0, 0).toString()).isEqualTo(whole);
                assertThat(smaller.glyphCount()).isAtMost(font.glyphCount());
            }
        }
    }

    @Test
    void styleSheetsStayInsideOfAnImage() {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg'><style>.a{fill:red}</style><g id='glyph1'><path class='a' d='M0 0h9v9z'/></g></svg>";
        SvgG to = new SvgG();
        new DocumentWriter(new SvgGlyphs.Ids("x", to), new SvgColor(1, 2, 3)).write(new Paint.Document(svg), Affine.IDENTITY, 1000, to);
        assertThat(to.toString()).contains("data:image/svg+xml;base64,");
        assertThat(to.toString()).doesNotContain("<style");
    }

    private static Paint.Radial radial(Paint paint) {
        if (paint instanceof Paint.Radial radial) {
            return radial;
        }
        return paint instanceof Paint.Clip clip ? radial(clip.paint()) : null;
    }

    @Test
    void damagedFontsAreRefusedOrWork() throws IOException {
        Random random = new Random(42);
        int refused = 0;
        for (String name : List.of("emoji.ttf", "paints.ttf", "emoji-sbix.ttf", "emoji-cbdt.ttf", "emoji-svg.ttf")) {
            byte[] whole = file(name);
            for (int i = 0; i < 600; i++) {
                byte[] file = whole.clone();
                for (int k = random.nextInt(8); k >= 0; k--) {
                    file[random.nextInt(file.length)] = (byte) random.nextInt(256);
                }
                try {
                    Font font = Font.parse(file);
                    for (int glyph = 0; glyph < Math.min(40, font.glyphCount()); glyph++) {
                        if (font.isColored(glyph)) {
                            font.colorGlyph(glyph, 0);
                        }
                    }
                    for (int c = 0xF0000; c < 0xF2000; c++) {
                        if (font.glyph(c) != 0) {
                            SvgGlyphs.DEFAULT.add(new SvgG(), font.shape(Character.toString(c)), 20, 0, 0);
                        }
                    }
                    SvgGlyphs.DEFAULT.add(new SvgG(), font.shape(GRIN + DNA), 20, 0, 0);
                } catch (IllegalArgumentException e) {
                    refused++;
                } catch (RuntimeException e) {
                    throw new AssertionError(name + " " + i, e);
                }
            }
        }
        assertWithMessage("refused").that(refused).isGreaterThan(50);
    }
}
