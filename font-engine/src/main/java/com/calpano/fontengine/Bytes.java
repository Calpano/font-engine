package com.calpano.fontengine;

/**
 * A part of a font file, read in its byte order, the highest byte first.
 * It checks each access itself, as JavaScript does not: beyond the end, all methods throw IllegalArgumentException.
 */
final class Bytes {

    private final byte[] data;
    private final int start;
    private final int length;

    Bytes(byte[] data) {
        this(data, 0, data.length);
    }

    private Bytes(byte[] data, int start, int length) {
        this.data = data;
        this.start = start;
        this.length = length;
    }

    int length() {
        return length;
    }

    /** From {@code offset} up to the end of this part. */
    Bytes from(int offset) {
        return part(offset, length - offset);
    }

    Bytes part(int offset, int size) {
        if (offset < 0 || size < 0 || offset > length - size) {
            throw new IllegalArgumentException("font is cut off: " + size + " bytes at " + offset + " of " + length);
        }
        return new Bytes(data, start + offset, size);
    }

    /** The part that a 16 bit offset at {@code at} points to, or null if that is 0. */
    Bytes ref16(int at) {
        int offset = u16(at);
        return offset == 0 ? null : from(offset);
    }

    /** The part that a 32 bit offset at {@code at} points to, or null if that is 0. */
    Bytes ref32(int at) {
        int offset = u32(at);
        return offset == 0 ? null : from(offset);
    }

    int u8(int at) {
        if (at < 0 || at >= length) {
            throw new IllegalArgumentException("font is cut off: byte " + at + " of " + length);
        }
        return data[start + at] & 0xFF;
    }

    int i8(int at) {
        return (u8(at) ^ 0x80) - 0x80;
    }

    int u16(int at) {
        return u8(at) << 8 | u8(at + 1);
    }

    int i16(int at) {
        return (u16(at) ^ 0x8000) - 0x8000;
    }

    int u24(int at) {
        return u16(at) << 8 | u8(at + 2);
    }

    int i32(int at) {
        return u16(at) << 16 | u16(at + 2);
    }

    /** A number or offset that has to fit in 31 bits, as all that point into a file here do. */
    int u32(int at) {
        int value = i32(at);
        if (value < 0) {
            throw new IllegalArgumentException("number too large at byte " + at);
        }
        return value;
    }

    /** A number of {@code size} bytes, 1 to 4. */
    int unsigned(int at, int size) {
        int value = 0;
        for (int i = 0; i < size; i++) {
            value = value << 8 | u8(at + i);
        }
        return value;
    }

    double fixed(int at) {
        return i32(at) / 65536.0;
    }

    double f2dot14(int at) {
        return i16(at) / 16384.0;
    }

    String tag(int at) {
        return "" + (char) u8(at) + (char) u8(at + 1) + (char) u8(at + 2) + (char) u8(at + 3);
    }

    void copyTo(byte[] target, int at) {
        System.arraycopy(data, start, target, at, length);
    }
}
