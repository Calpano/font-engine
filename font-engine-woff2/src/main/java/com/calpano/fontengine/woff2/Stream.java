package com.calpano.fontengine.woff2;

/** Reads bytes one after the other, and checks for the end itself, as JavaScript does not. */
final class Stream {

    private final byte[] data;
    private final int end;
    private int at;

    Stream(byte[] data) {
        this(data, 0, data.length);
    }

    Stream(byte[] data, int from, int length) {
        if (from < 0 || length < 0 || from > data.length - length) {
            throw cutOff();
        }
        this.data = data;
        this.at = from;
        this.end = from + length;
    }

    private static IllegalArgumentException cutOff() {
        return new IllegalArgumentException("WOFF2 font is cut off");
    }

    /** Where we are, if there are {@code n} more bytes. */
    int at(int n) {
        if (n < 0 || n > end - at) {
            throw cutOff();
        }
        return at;
    }

    Stream skip(int n) {
        at = at(n) + n;
        return this;
    }

    int u8() {
        at(1);
        return data[at++] & 0xFF;
    }

    int u16() {
        int high = u8();
        return high << 8 | u8();
    }

    int i16() {
        return (u16() ^ 0x8000) - 0x8000;
    }

    int i32() {
        int high = u16();
        return high << 16 | u16();
    }

    int size() {
        int size = i32();
        if (size < 0) {
            throw cutOff();
        }
        return size;
    }

    String tag() {
        return "" + (char) u8() + (char) u8() + (char) u8() + (char) u8();
    }

    /** A number in 1 to 5 bytes. */
    int base128() {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = u8();
            if (i == 0 && b == 0x80 || value >> 24 != 0) {
                break;
            }
            value = value << 7 | b & 0x7F;
            if (b < 0x80) {
                return value;
            }
        }
        throw new IllegalArgumentException("WOFF2 font has a malformed number");
    }

    /** A number in 1 to 3 bytes. */
    int short255() {
        int b = u8();
        return b == 253 ? u16() : b == 255 ? u8() + 253 : b == 254 ? u8() + 506 : b;
    }

    /** Appends {@code n} bytes to the output. */
    void copy(int n, Output out) {
        int from = at(n);
        for (int i = 0; i < n; i++) {
            out.u8(data[from + i]);
        }
        at += n;
    }
}
