package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Path;

import java.util.List;

/**
 * How a color glyph is painted: a tree, whose leaves fill all there is, and whose {@link Clip}s say where. All lengths are
 * in units of the font, y upwards, and angles are in degrees counter-clockwise from the right.
 */
public sealed interface Paint {

    /**
     * A color in sRGB, each part from 0 to 255.
     *
     * @param ofText whether it is the color of the text around, whatever that is; the parts are 0 then
     * @param alpha  0 to 1, also counts for the color of the text
     */
    record Color(boolean ofText, int red, int green, int blue, double alpha) {
    }

    /** One after the other, each over those before. */
    record Layers(List<Paint> paints) implements Paint {
        public Layers {
            paints = List.copyOf(paints);
        }
    }

    /** What is inside of an outline, by the rule {@code nonzero}. The path must not be changed. */
    record Clip(Path outline, Paint paint) implements Paint {
    }

    /** All that is in {@code paint}, outlines too, moved by a matrix. */
    record Moved(Affine affine, Paint paint) implements Paint {
    }

    /** Two pictures mixed, the source over the backdrop. */
    record Mix(Mode mode, Paint source, Paint backdrop) implements Paint {
    }

    /** One color. */
    record Solid(Color color) implements Paint {
    }

    /** Colors along the line from the first point to the second, and across it all the same. */
    record Linear(double x0, double y0, double x1, double y1, ColorLine colors) implements Paint {
    }

    /** Colors from one circle to another. */
    record Radial(double x0, double y0, double r0, double x1, double y1, double r1, ColorLine colors) implements Paint {
    }

    /** Colors around a point, from one angle to another. */
    record Sweep(double x, double y, double start, double end, ColorLine colors) implements Paint {
    }

    /**
     * A picture, upright in the given box.
     *
     * @param type {@code image/png} or {@code image/jpeg}
     * @param data the file; must not be changed
     * @param y    of its lower side
     */
    record Picture(String type, byte[] data, double x, double y, double width, double height) implements Paint {
    }

    /**
     * An SVG file of its own. Its units are those of the font, but with y downwards from the baseline, and its
     * {@code currentColor} is the color of the text. Without a color, it paints black.
     */
    record Document(String svg) implements Paint {

        /** Whether it has rules of CSS, which would count for all of a page it is put into. */
        public boolean hasStyle() {
            return SvgDocument.hasStyle(svg);
        }
    }

    /**
     * The colors of a gradient.
     *
     * @param stops by offset; they may start before 0, and end before or after 1
     */
    record ColorLine(Extend extend, List<Stop> stops) {
        public ColorLine {
            stops = List.copyOf(stops);
        }
    }

    /** A color at a place on the line from 0 to 1. */
    record Stop(double offset, Color color) {
    }

    /** What is before the first stop and after the last. */
    enum Extend {
        /** The color of that stop. */
        PAD,
        /** The same colors again. */
        REPEAT,
        /** The same colors back and forth. */
        REFLECT
    }

    /** The modes of Porter and Duff, and those of blending, as in CSS. The order is that of OpenType. */
    enum Mode {
        CLEAR, SOURCE, BACKDROP, SOURCE_OVER, BACKDROP_OVER, SOURCE_IN, BACKDROP_IN, SOURCE_OUT, BACKDROP_OUT, SOURCE_ATOP,
        BACKDROP_ATOP, XOR, PLUS, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT, DIFFERENCE,
        EXCLUSION, MULTIPLY, HUE, SATURATION, COLOR, LUMINOSITY
    }
}
