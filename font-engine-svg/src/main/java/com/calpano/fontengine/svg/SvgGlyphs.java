package com.calpano.fontengine.svg;

import com.calpano.fontengine.ColorGlyph;
import com.calpano.fontengine.Font;
import com.calpano.fontengine.GlyphRun;
import com.calpano.fontengine.PlacedGlyph;
import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Path;
import com.calpano.vectorshapes.element.SvgElement;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.trait.IContainer;
import com.calpano.vectorshapes.trait.ICoreAttributes;
import com.calpano.vectorshapes.value.IColor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Draws shaped text as SVG elements: plain glyphs as one path, and those of color fonts with their colors. Immutable.
 *
 * <p>Glyphs that are pictures become an {@code image}, and those that are SVG become elements of the drawing. Sweep gradients,
 * which SVG does not have, are drawn as many thin wedges. The modes of blending use the property {@code mix-blend-mode}.
 */
public final class SvgGlyphs {

    /** With the first palette, and text in the {@code currentColor}. */
    public static final SvgGlyphs DEFAULT = new SvgGlyphs(0, IColor.CURRENT_COLOR, "glyph");

    private final int palette;
    private final IColor textColor;
    private final String idPrefix;

    private SvgGlyphs(int palette, IColor textColor, String idPrefix) {
        this.palette = palette;
        this.textColor = textColor;
        this.idPrefix = idPrefix;
    }

    /** With another set of colors, if the font has that many, see {@link Font#palettes}; else with the first. */
    public SvgGlyphs withPalette(int palette) {
        return new SvgGlyphs(palette, textColor, idPrefix);
    }

    /** The color of plain glyphs, and of those parts of color glyphs that take the color of the text. */
    public SvgGlyphs withTextColor(IColor color) {
        return new SvgGlyphs(palette, color, idPrefix);
    }

    /** How the ids start that gradients and others get, followed by a number that is free in the drawing. */
    public SvgGlyphs withIdPrefix(String prefix) {
        return new SvgGlyphs(palette, textColor, prefix);
    }

    /**
     * Appends a group with the text and returns it.
     *
     * @param to       must be in its drawing already, if that has other text, so that no id is used twice
     * @param size     the font size
     * @param x        where the text starts; of vertical text, its middle
     * @param baseline the y of the line on which the letters stand; of vertical text, where it starts at the top
     */
    public SvgG add(IContainer<?> to, GlyphRun run, double size, double x, double baseline) throws IllegalArgumentException {
        Font font = run.font();
        int colors = palette < font.palettes() ? palette : 0;
        SvgG group = to.addG();
        group.fill(textColor);
        List<Affine> at = run.places(size, x, baseline);
        Ids ids = new Ids(idPrefix, group);
        Map<Integer, SvgG> drawn = new HashMap<>();
        Map<Integer, Affine> places = new HashMap<>();
        Path plain = new Path();
        for (int i = 0; i < at.size(); i++) {
            PlacedGlyph g = run.glyphs().get(i);
            int key = g.turned() ? -g.glyph() : g.glyph();
            if (!font.isColored(g.glyph())) {
                plain.append(font.outline(g.glyph()).transformed(at.get(i)));
                continue;
            }
            plain = flushed(plain, group);
            SvgG first = drawn.get(key);
            if (first == null) {
                ColorGlyph color = font.colorGlyph(g.glyph(), colors);
                SvgG glyph = group.addG();
                new PaintWriter(ids, textColor).write(color, at.get(i), font.unitsPerEm(), glyph);
                drawn.put(key, glyph);
                places.put(key, at.get(i));
            } else if (!first.childElements().isEmpty()) {
                if (first.id() == null) {
                    first.id(ids.next());
                }
                Affine place = places.get(key);
                group.addUse(first).x(at.get(i).e() - place.e()).y(at.get(i).f() - place.f());
            }
        }
        flushed(plain, group);
        return group;
    }

    private static Path flushed(Path plain, SvgG group) {
        if (!plain.commands().isEmpty()) {
            group.addPath(plain);
        }
        return new Path();
    }

    /** Gives ids that are not in the drawing yet. */
    static final class Ids {
        private final String prefix;
        private final Set<String> used = new HashSet<>();
        private int count;

        Ids(String prefix, SvgElement<?> in) {
            this.prefix = prefix;
            SvgElement<?> root = in;
            while (root.parent() != null) {
                root = root.parent();
            }
            for (SvgElement<?> e : root.find(e -> true)) {
                if (e instanceof ICoreAttributes<?> c && c.id() != null) {
                    used.add(c.id());
                }
            }
        }

        String next() {
            String id;
            do {
                id = prefix + ++count;
            } while (used.contains(id));
            return id;
        }
    }
}
