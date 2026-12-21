package com.calpano.fontengine.svg;

/** Bytes as text, for {@code data:} addresses. J2CL has nothing for it. */
final class Base64 {

    private static final String DIGITS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    private Base64() {
    }

    static String of(byte[] data) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int left = data.length - i;
            int bits = (data[i] & 0xFF) << 16 | (left > 1 ? (data[i + 1] & 0xFF) << 8 : 0) | (left > 2 ? data[i + 2] & 0xFF : 0);
            b.append(DIGITS.charAt(bits >> 18)).append(DIGITS.charAt(bits >> 12 & 63))
                    .append(left > 1 ? DIGITS.charAt(bits >> 6 & 63) : '=').append(left > 2 ? DIGITS.charAt(bits & 63) : '=');
        }
        return b.toString();
    }
}
