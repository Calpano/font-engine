package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Bounds;

/**
 * A glyph with colors of its own.
 *
 * @param paint how it is painted
 * @param clip  nothing is painted outside of this box, y upwards, so that {@code top} is the lower side; null for no limit
 */
public record ColorGlyph(Paint paint, Bounds clip) {
}
