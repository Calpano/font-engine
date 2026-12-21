package com.calpano.fontengine;

/**
 * Sets all letters wider or closer, by how large the text is: Apple's table {@code trak}. As the size is not known while
 * text is shaped, it is that for 12 points, which is what macOS takes if nothing else is said.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Tracking {

    private static final double POINTS = 12;

    private Tracking() {
    }

    /** How much is added to each letter. Only newer fonts ask for that, those with a table {@code STAT}. */
    static int of(Font font, boolean down) {
        Bytes in = font.table("trak");
        if (in == null || font.table("STAT") == null || in.u16(0) != 1 || in.u16(down ? 8 : 6) == 0) {
            return 0;
        }
        Bytes data = in.ref16(down ? 8 : 6);
        int tracks = data.u16(0);
        if (tracks == 0) {
            return 0;
        }
        int below = 0;
        int above = tracks - 1;
        while (below + 1 < tracks && data.fixed(16 + 8 * below) <= 0) {
            below++;
        }
        while (above > 0 && data.fixed(8 * above) >= 0) {
            above--;
        }
        double low = value(in, data, below);
        if (tracks == 1 || below == above) {
            return Variations.round(low);
        }
        double from = data.fixed(8 + 8 * below);
        double to = data.fixed(8 + 8 * above);
        return Variations.round(low + (0 - from) / (to - from) * (value(in, data, above) - low));
    }

    private static double value(Bytes in, Bytes data, int track) {
        int n = data.u16(2);
        int sizes = data.u32(4);
        int values = data.u16(14 + 8 * track);
        int i = 0;
        while (i < n && in.fixed(sizes + 4 * i) < POINTS) {
            i++;
        }
        if (n == 0) {
            return 0;
        }
        if (n == 1 || i == 0 || i == n) {
            return in.i16(values + 2 * (i == n ? n - 1 : 0));
        }
        double from = in.fixed(sizes + 4 * i - 4);
        double to = in.fixed(sizes + 4 * i);
        double low = in.i16(values + 2 * i - 2);
        return low + (POINTS - from) / (to - from) * (in.i16(values + 2 * i) - low);
    }
}
