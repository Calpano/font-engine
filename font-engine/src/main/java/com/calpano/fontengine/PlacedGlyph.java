package com.calpano.fontengine;

/**
 * A glyph in a line. All lengths are in units of the font, y upwards, also for a glyph that is turned.
 *
 * @param glyph   its number in the font; 0 is what the font shows for characters it does not have
 * @param cluster where in the text the characters start that it stands for, in {@code char}s; glyphs with the same one
 *                belong together, and characters without one of their own belong to the one before
 * @param advance how far the next glyph is: to the right, or in a vertical line down
 * @param dx      how far it is drawn to the right of where it is
 * @param dy      how far it is drawn above the baseline; in a vertical line, above where it is
 * @param turned  whether it is drawn turned by 90 degrees to the right, around its origin: such as Latin in vertical lines
 */
public record PlacedGlyph(int glyph, int cluster, double advance, double dx, double dy, boolean turned) {
}
