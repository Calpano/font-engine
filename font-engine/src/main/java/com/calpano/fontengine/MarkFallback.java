package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Bounds;
import com.calpano.vectorshapes.api.Path;

import java.util.List;

/**
 * Puts marks over and under their letters in fonts that do not say where they go, by the boxes of both, as HarfBuzz does.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class MarkFallback {

    private static final int DOUBLE_BELOW = 233;
    private static final int DOUBLE_ABOVE = 234;

    private MarkFallback() {
    }

    /** A box in whole units: left, top, width, and how far down from the top, as a negative number. */
    private static final class Box {
        int left;
        int top;
        int width;
        int height;

        static Box of(Font font, int glyph) {
            Box box = new Box();
            Path outline = font.outline(glyph);
            if (!outline.commands().isEmpty()) {
                Bounds b = outline.bounds(Affine.IDENTITY, Path.Curves.CONTROL_POINTS, Path.Arcs.EXACT);
                box.left = Variations.round(b.left());
                box.top = Variations.round(b.bottom());
                box.width = Variations.round(b.right() - b.left());
                box.height = Variations.round(b.top() - b.bottom());
            }
            return box;
        }
    }

    static void apply(Font font, List<Glyph> line) {
        int base = -1;
        Box start = null;
        Box box = null;
        int last = 255;
        double back = 0;
        for (int i = 0; i < line.size(); i++) {
            Glyph g = line.get(i);
            if (!Unicode.isMark(g.character)) {
                base = i;
                start = null;
                back = 0;
                last = 255;
                continue;
            }
            int order = Unicode.combiningClass(g.character);
            if (base < 0) {
                continue;
            }
            if (order == 0) {
                back -= g.advance;
                continue;
            }
            Glyph letter = line.get(base);
            if (start == null) {
                start = Box.of(font, letter.id);
                start.top += (int) letter.dy;
                start.left = 0;
                start.width = (int) font.advance(letter.id);
                back -= letter.advance;
            }
            if (order != last) {
                last = order;
                box = new Box();
                box.top = start.top;
                box.width = start.width;
                box.height = start.height;
            }
            place(font, g, order, box);
            g.dx += back;
            g.advance = 0;
        }
    }

    private static void place(Font font, Glyph g, int order, Box box) {
        Box mark = Box.of(font, g.id);
        int gap = font.unitsPerEm() / 16;
        g.dx = switch (order) {
            case DOUBLE_BELOW, DOUBLE_ABOVE -> box.width - mark.width / 2 - mark.left;
            case 200, 218, 228 -> -mark.left;
            case 216, 222, 232 -> box.width - mark.width - mark.left;
            default -> (box.width - mark.width) / 2 - mark.left;
        };
        g.dy = 0;
        switch (order) {
            case 200, 202, 218, 220, 222, DOUBLE_BELOW -> {
                box.height -= order > 202 ? gap : 0;
                int dy = box.top + box.height - mark.top;
                if (dy > 0) {
                    box.height -= dy;
                    dy = 0;
                }
                box.height += mark.height;
                g.dy = dy;
            }
            case 214, 216, 228, 230, 232, DOUBLE_ABOVE -> {
                box.top += order > 216 ? gap : 0;
                box.height -= order > 216 ? gap : 0;
                int dy = box.top - (mark.top + mark.height);
                if (dy <= 0) {
                    int correction = -dy / 2;
                    box.top += correction;
                    box.height -= correction;
                    dy += correction;
                }
                box.top -= mark.height;
                box.height += mark.height;
                g.dy = dy;
            }
            default -> {
            }
        }
    }
}
