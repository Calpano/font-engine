package com.calpano.fontengine;

/**
 * An axis of a variable font.
 *
 * @param tag          such as {@code wght}
 * @param min          the smallest value
 * @param defaultValue the value of the font as it is without a choice
 * @param max          the largest value
 */
public record Axis(String tag, double min, double defaultValue, double max) {
}
