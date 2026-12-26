package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Bounds;
import com.calpano.vectorshapes.api.Path;

/** Where the outlines of a font come from. */
interface Outlines {

    /** In units of the font, y upwards; empty if the glyph has none, such as a space. */
    Shape shape(int glyph);

    /** The {@link #shape} as a path, a new one each time. */
    default Path outline(int glyph) {
        return shape(glyph).path();
    }

    /** The box around a glyph: left, top, right and bottom, rounded; all 0 if there is nothing in it. */
    default int[] box(int glyph) {
        Path outline = outline(glyph);
        if (outline.commands().isEmpty()) {
            return new int[4];
        }
        Bounds b = outline.bounds(Affine.IDENTITY, Path.Curves.CONTROL_POINTS, Path.Arcs.EXACT);
        return new int[]{Variations.round(b.left()), Variations.round(b.bottom()), Variations.round(b.right()), Variations.round(b.top())};
    }

    /** The advance after variation, for fonts that say it only here; or NaN if this does not know. */
    double advance(int glyph);
}
