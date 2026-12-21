package com.calpano.fontengine.woff2;

/** Bytes that become more. */
final class Output {

    private byte[] data = new byte[1024];
    private int size;

    int size() {
        return size;
    }

    private void room(int n) {
        if (size + n > data.length) {
            byte[] more = new byte[Math.max(2 * data.length, size + n)];
            System.arraycopy(data, 0, more, 0, size);
            data = more;
        }
    }

    void u8(int value) {
        room(1);
        data[size++] = (byte) value;
    }

    void u16(int value) {
        u8(value >> 8);
        u8(value);
    }

    void i32(int value) {
        u16(value >> 16);
        u16(value);
    }

    void bytes(byte[] more) {
        room(more.length);
        System.arraycopy(more, 0, data, size, more.length);
        size += more.length;
    }

    /** Adds zeros up to a multiple of 4. */
    void align() {
        while (size % 4 != 0) {
            u8(0);
        }
    }

    byte[] toBytes() {
        byte[] result = new byte[size];
        System.arraycopy(data, 0, result, 0, size);
        return result;
    }
}
