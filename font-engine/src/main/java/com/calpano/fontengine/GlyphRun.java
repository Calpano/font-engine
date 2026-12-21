package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Path;

import java.util.ArrayList;
import java.util.List;

/**
 * A line of text as glyphs of one font, from left to right, or from top to bottom. It has the width that is drawn, so who
 * measures with it and who draws with it agree.
 *
 * @param font     the font, at the axes it was shaped with
 * @param text     what was shaped
 * @param vertical whether the line goes from top to bottom, see {@link Shaper#withVertical}
 * @param glyphs   in the order in which they are drawn
 */
public record GlyphRun(Font font, String text, boolean vertical, List<PlacedGlyph> glyphs) {

    public GlyphRun {
        glyphs = List.copyOf(glyphs);
    }

    /** How long the line is at a font size, in units of that: of a vertical line, this is its height. */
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
     * @param x        where the line starts; of a vertical line, its middle
     * @param baseline the y of the line on which the letters stand; of a vertical line, where it starts at the top
     */
    public Path path(double size, double x, double baseline) {
        Path all = new Path();
        List<Affine> places = places(size, x, baseline);
        for (int i = 0; i < places.size(); i++) {
            Path outline = font.outline(glyphs.get(i).glyph());
            if (!outline.commands().isEmpty()) {
                all.append(outline.transformed(places.get(i)));
            }
        }
        return all;
    }

    /** For each glyph, what brings its {@link Font#outline} to where {@link #path(double, double, double)} has it. */
    public List<Affine> places(double size, double x, double baseline) {
        List<Affine> places = new ArrayList<>();
        double scale = size / font.unitsPerEm();
        double pen = 0;
        for (PlacedGlyph g : glyphs) {
            double left = x + ((vertical ? 0 : pen) + g.dx()) * scale;
            double foot = vertical ? baseline + (pen - g.dy()) * scale : baseline - g.dy() * scale;
            places.add(g.turned() ? new Affine(0, scale, scale, 0, left, foot) : new Affine(scale, 0, 0, -scale, left, foot));
            pen += g.advance();
        }
        return places;
    }
}
