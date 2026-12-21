package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Path;

import java.util.List;

/**
 * A line of text as glyphs of one font, from left to right. It has the width that is drawn, so who measures with it and
 * who draws with it agree.
 *
 * @param font   the font, at the axes it was shaped with
 * @param text   what was shaped
 * @param glyphs in the order in which they are drawn
 */
public record GlyphRun(Font font, String text, List<PlacedGlyph> glyphs) {

    public GlyphRun {
        glyphs = List.copyOf(glyphs);
    }

    /** At a font size, in units of that. */
    public double width(double size) {
        double sum = 0;
        for (PlacedGlyph g : glyphs) {
            sum += g.advance();
        }
        return sum * size / font.unitsPerEm();
    }

    /** All glyphs as one outline, y downwards as in SVG, to be filled by the rule {@code nonzero}. */
    public Path path(double size) {
        return path(size, 0, 0);
    }

    /**
     * As {@link #path(double)}, at a place.
     *
     * @param x        where the line starts
     * @param baseline the y of the line on which the letters stand
     */
    public Path path(double size, double x, double baseline) {
        Path all = new Path();
        double scale = size / font.unitsPerEm();
        double pen = 0;
        for (PlacedGlyph g : glyphs) {
            Path outline = font.outline(g.glyph());
            if (!outline.commands().isEmpty()) {
                all.append(outline.transformed(new Affine(scale, 0, 0, -scale,
                        x + (pen + g.dx()) * scale, baseline - g.dy() * scale)));
            }
            pen += g.advance();
        }
        return all;
    }
}
