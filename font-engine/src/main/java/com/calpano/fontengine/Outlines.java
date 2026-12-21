package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

/** Where the outlines of a font come from. */
interface Outlines {

    /** In units of the font, y upwards; empty if the glyph has none, such as a space. */
    Path outline(int glyph);

    /** The advance after variation, for fonts that say it only here; or NaN if this does not know. */
    double advance(int glyph);
}
