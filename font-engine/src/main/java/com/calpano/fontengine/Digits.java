package com.calpano.fontengine;

/**
 * Reads numbers written in base 64 by {@code tools/gen-unicode.py}: each digit has 5 bits, the lowest first, and one that
 * says whether there is more.
 */
final class Digits {

    private final String text;
    private int at;

    Digits(String text) {
        this.text = text;
    }

    boolean more() {
        return at < text.length();
    }

    int next() {
        int value = 0;
        int shift = 0;
        int digit;
        do {
            char c = text.charAt(at++);
            digit = c >= 'a' ? c - 'a' + 26 : c >= 'A' ? c - 'A' : c >= '0' ? c - '0' + 52 : c == '+' ? 62 : 63;
            value |= (digit & 31) << shift;
            shift += 5;
        } while (digit >= 32);
        return value;
    }

    /** One that may be negative: these are the odd ones. */
    int signed() {
        int n = next();
        return (n & 1) == 0 ? n >> 1 : -(n + 1 >> 1);
    }
}
