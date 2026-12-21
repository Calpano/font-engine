package com.calpano.fontengine;

import java.util.List;

/**
 * Spaces that a font does not have are its usual space, in the width they are said to have.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Spaces {

    private static final int USUAL = 100;
    private static final int DIGIT = 101;
    private static final int POINT = 102;
    private static final int NARROW = 103;
    private static final int MATHEMATICAL = 104;

    private Spaces() {
    }

    /** What kind of space it is: a number of up to 16 is for that part of the font size; 0 if it is none. */
    static int kind(int c) {
        return switch (c) {
            case ' ', 0xA0 -> USUAL;
            case 0x2001, 0x2003, 0x3000 -> 1;
            case 0x2000, 0x2002 -> 2;
            case 0x2004 -> 3;
            case 0x2005 -> 4;
            case 0x2009 -> 5;
            case 0x2006 -> 6;
            case 0x200A -> 16;
            case 0x2007 -> DIGIT;
            case 0x2008 -> POINT;
            case 0x202F -> NARROW;
            case 0x205F -> MATHEMATICAL;
            default -> 0;
        };
    }

    /** @param down whether the line goes down, where advances are negative */
    static void widen(Font font, List<Glyph> line, boolean down) {
        for (Glyph g : line) {
            if (g.space != 0 && !g.ligated) {
                g.advance = width(font, g, down);
            }
        }
    }

    private static double width(Font font, Glyph g, boolean down) {
        int em = down ? -font.unitsPerEm() : font.unitsPerEm();
        return switch (g.space) {
            case USUAL -> g.advance;
            case DIGIT -> of(font, "0123456789", g.advance, down);
            case POINT -> of(font, ".,", g.advance, down);
            case NARROW -> (int) g.advance / 2;
            case MATHEMATICAL -> em * 4 / 18;
            default -> (em + (down ? -1 : 1) * (g.space / 2)) / g.space;
        };
    }

    /** The width of the first of the characters that the font has. */
    private static double of(Font font, String characters, double otherwise, boolean down) {
        for (int i = 0; i < characters.length(); i++) {
            int glyph = font.glyph(characters.charAt(i));
            if (glyph != 0) {
                return down ? -font.verticalAdvance(glyph) : font.advance(glyph);
            }
        }
        return otherwise;
    }
}
