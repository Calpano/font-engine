package com.calpano.fontengine;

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

        Box copy() {
            Box box = new Box();
            box.left = left;
            box.top = top;
            box.width = width;
            box.height = height;
            return box;
        }

        static Box of(Font font, int glyph) {
            Box box = new Box();
            int[] sides = font.box(glyph);
            box.left = sides[0];
            box.top = sides[1];
            box.width = sides[2] - sides[0];
            box.height = sides[3] - sides[1];
            return box;
        }
    }

    /** Fonts without rules for marks need simpler classes: which side of the letter each goes on. */
    static void simplify(List<Glyph> line) {
        for (Glyph g : line) {
            if (g.category == Unicode.NONSPACING_MARK) {
                g.order = simplified(g.character, g.order);
            }
        }
    }

    private static int simplified(int c, int order) {
        if (order >= 200) {
            return order;
        }
        if (order == 0) {
            return switch (c) {
                case 0xE31, 0xE34, 0xE35, 0xE36, 0xE37, 0xE47, 0xE4C, 0xE4D, 0xE4E -> 232;
                case 0xEB1, 0xEB4, 0xEB5, 0xEB6, 0xEB7, 0xEBB, 0xECC, 0xECD -> 230;
                case 0xEBC -> 220;
                default -> 0;
            };
        }
        if (c == 0xE3A) {
            return 222;
        }
        return switch (order) {
            case 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 30, 33, 118, 129, 131 -> 220;
            case 13 -> 214;
            case 10, 107 -> 232;
            case 11, 14 -> 228;
            case 26, 27, 28, 29, 31, 32, 34, 35, 36, 122, 132 -> 230;
            case 3 -> 222;
            default -> order;
        };
    }

    /** @param way which way the text goes */
    static void apply(Font font, List<Glyph> line, ShapedRun.Way way) {
        for (int i = 0; i < line.size(); ) {
            int next = i + 1;
            while (next < line.size() && (line.get(next).isMarkCharacter() || line.get(next).hidden || line.get(next).isIgnorable())) {
                next++;
            }
            if (!line.get(i).isMarkCharacter()) {
                around(font, line, i, next, way);
            } else if (next > i + 1) {
                int base = i;
                while (base < next && line.get(base).isMarkCharacter()) {
                    base++;
                }
                around(font, line, base, next, way);
            }
            i = next;
        }
    }

    private static void around(Font font, List<Glyph> line, int base, int end, ShapedRun.Way way) {
        if (end - base < 2) {
            return;
        }
        Glyph letter = line.get(base);
        if (letter.id >= font.glyphCount()) {
            for (Glyph g : line.subList(base + 1, end)) {
                g.advance = g.category == Unicode.NONSPACING_MARK ? 0 : g.advance;
            }
            return;
        }
        Box whole = Box.of(font, letter.id);
        whole.top += (int) letter.dy;
        whole.left = 0;
        whole.width = (int) font.advance(letter.id);
        boolean leftwards = way == ShapedRun.Way.LEFT;
        boolean down = way == ShapedRun.Way.DOWN;
        int parts = letter.parts();
        double back = leftwards ? 0 : -letter.advance;
        Box part = whole;
        Box box = whole;
        int lastPart = -1;
        int last = 255;
        for (int i = base + 1; i < end; i++) {
            Glyph g = line.get(i);
            if (g.order == 0) {
                back += leftwards ? g.advance : -g.advance;
                continue;
            }
            if (parts > 1) {
                int own = letter.ligature == 0 || letter.ligature != g.ligature || g.component > parts || g.component == 0 ? parts - 1 : g.component - 1;
                if (own != lastPart) {
                    lastPart = own;
                    last = 255;
                    part = whole.copy();
                    part.left += (leftwards ? parts - 1 - own : own) * part.width / parts;
                    part.width /= parts;
                }
            }
            if (g.order != last) {
                last = g.order;
                box = part.copy();
            }
            place(font, g, box, way);
            g.dx += down ? 0 : back;
            g.dy += down ? back : 0;
            g.advance = 0;
        }
    }

    private static void place(Font font, Glyph g, Box box, ShapedRun.Way way) {
        int order = g.order;
        Box mark = Box.of(font, g.id);
        int gap = font.unitsPerEm() / 16;
        g.dx = switch (order) {
            case DOUBLE_BELOW, DOUBLE_ABOVE -> way == ShapedRun.Way.DOWN ? box.left + (box.width - mark.width) / 2 - mark.left
                    : box.left + (way == ShapedRun.Way.LEFT ? 0 : box.width) - mark.width / 2 - mark.left;
            case 200, 218, 228 -> box.left - mark.left;
            case 216, 222, 232 -> box.left + box.width - mark.width - mark.left;
            default -> box.left + (box.width - mark.width) / 2 - mark.left;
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
