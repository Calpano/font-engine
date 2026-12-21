package com.calpano.fontengine.woff2;

/**
 * TrueType outlines, which WOFF2 stores by kind: all numbers of contours, then all numbers of points, and so on. This
 * writes them glyph by glyph again, as the tables {@code glyf} and {@code loca}.
 */
final class GlyphTables {

    private final Output glyf = new Output();
    private final Output loca = new Output();
    private final int[] left;

    GlyphTables(byte[] table) {
        Stream in = new Stream(table);
        in.skip(2);
        int options = in.u16();
        int n = in.u16();
        in.skip(2);
        int[] sizes = new int[7];
        for (int i = 0; i < 7; i++) {
            sizes[i] = in.size();
        }
        Stream[] streams = new Stream[7];
        for (int i = 0; i < 7; i++) {
            streams[i] = new Stream(table, in.at(sizes[i]), sizes[i]);
            in.skip(sizes[i]);
        }
        int bitmap = (n + 31 >> 5) * 4;
        boolean[] boxed = flags(new Stream(table, streams[5].at(bitmap), bitmap), n);
        streams[5].skip(bitmap);
        boolean[] overlaps = (options & 1) != 0 ? flags(in, n) : new boolean[n];
        left = new int[n];
        for (int glyph = 0; glyph < n; glyph++) {
            loca.i32(glyf.size());
            int contours = streams[0].i16();
            if (contours < 0) {
                composite(glyph, boxed[glyph], streams);
            } else if (contours > 0) {
                simple(glyph, contours, boxed[glyph], overlaps[glyph], streams);
            } else if (boxed[glyph]) {
                throw broken();
            }
            glyf.align();
        }
        loca.i32(glyf.size());
    }

    private static IllegalArgumentException broken() {
        return new IllegalArgumentException("WOFF2 font has broken outlines");
    }

    private static boolean[] flags(Stream in, int n) {
        boolean[] flags = new boolean[n];
        for (int i = 0, b = 0; i < n; i++, b <<= 1) {
            b = i % 8 == 0 ? in.u8() : b;
            flags[i] = (b & 0x80) != 0;
        }
        return flags;
    }

    private void box(int glyph, Stream in) {
        left[glyph] = in.i16();
        glyf.u16(left[glyph]);
        for (int i = 0; i < 3; i++) {
            glyf.u16(in.u16());
        }
    }

    private void composite(int glyph, boolean boxed, Stream[] streams) {
        if (!boxed) {
            throw broken();
        }
        glyf.u16(-1);
        box(glyph, streams[5]);
        Stream in = streams[4];
        int flags;
        boolean program = false;
        do {
            flags = in.u16();
            program |= (flags & 0x100) != 0;
            glyf.u16(flags);
            in.copy(2 + ((flags & 1) != 0 ? 4 : 2)
                    + ((flags & 8) != 0 ? 2 : (flags & 0x40) != 0 ? 4 : (flags & 0x80) != 0 ? 8 : 0), glyf);
        } while ((flags & 0x20) != 0);
        if (program) {
            int length = streams[3].short255();
            glyf.u16(length);
            streams[6].copy(length, glyf);
        }
    }

    private void simple(int glyph, int contours, boolean boxed, boolean overlap, Stream[] streams) {
        int[] ends = new int[contours];
        int n = 0;
        for (int i = 0; i < contours; i++) {
            n += streams[1].short255();
            ends[i] = n - 1;
        }
        if (n > 0xFFFF) {
            throw broken();
        }
        int[] dx = new int[n];
        int[] dy = new int[n];
        int[] flags = new int[n];
        int x = 0;
        int y = 0;
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i = 0; i < n; i++) {
            int flag = streams[2].u8();
            flags[i] = flag < 0x80 ? 1 : 0;
            step(flag & 0x7F, streams[3], dx, dy, i);
            x += dx[i];
            y += dy[i];
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], y);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], y);
        }
        glyf.u16(contours);
        if (boxed) {
            box(glyph, streams[5]);
        } else {
            left[glyph] = n == 0 ? 0 : box[0];
            for (int side : box) {
                glyf.u16(n == 0 ? 0 : side);
            }
        }
        for (int end : ends) {
            glyf.u16(end);
        }
        int length = streams[3].short255();
        glyf.u16(length);
        streams[6].copy(length, glyf);
        for (int i = 0; i < n; i++) {
            glyf.u8(flags[i] | kind(dx[i], 2, 16) | kind(dy[i], 4, 32) | (overlap && i == 0 ? 0x40 : 0));
        }
        for (int d : dx) {
            write(d);
        }
        for (int d : dy) {
            write(d);
        }
    }

    /** How far the next point is: one byte or up to four, by the flag. */
    private static void step(int flag, Stream in, int[] dx, int[] dy, int i) {
        int x;
        int y;
        int b = in.u8();
        if (flag < 10) {
            x = 0;
            y = ((flag & 14) << 7) + b;
        } else if (flag < 20) {
            x = ((flag - 10 & 14) << 7) + b;
            y = 0;
        } else if (flag < 84) {
            x = 1 + (flag - 20 & 0x30) + (b >> 4);
            y = 1 + ((flag - 20 & 0x0C) << 2) + (b & 15);
        } else if (flag < 120) {
            x = 1 + ((flag - 84) / 12 << 8) + b;
            y = 1 + ((flag - 84) % 12 >> 2 << 8) + in.u8();
        } else if (flag < 124) {
            int middle = in.u8();
            x = (b << 4) + (middle >> 4);
            y = ((middle & 15) << 8) + in.u8();
        } else {
            x = (b << 8) + in.u8();
            y = in.u16();
        }
        dx[i] = (flag & 1) != 0 ? x : -x;
        dy[i] = ((flag < 20 ? flag : flag >> 1) & 1) != 0 ? y : -y;
    }

    private static int kind(int d, int small, int same) {
        return d == 0 ? same : d > 0 && d < 256 ? small | same : d < 0 && d > -256 ? small : 0;
    }

    private void write(int d) {
        if (d > -256 && d < 256) {
            if (d != 0) {
                glyf.u8(Math.abs(d));
            }
        } else {
            glyf.u16(d);
        }
    }

    byte[] glyf() {
        return glyf.toBytes();
    }

    byte[] loca() {
        return loca.toBytes();
    }

    /** The table {@code hmtx}, from which left bearings may be missing that are where the outline starts. */
    byte[] hmtx(byte[] table, int full) {
        Stream in = new Stream(table);
        int flags = in.u8();
        int n = left.length;
        if ((flags & 0xFC) != 0 || full < 1 || full > n) {
            throw new IllegalArgumentException("WOFF2 font has a broken table 'hmtx'");
        }
        int[] advances = new int[full];
        for (int i = 0; i < full; i++) {
            advances[i] = in.u16();
        }
        Output out = new Output();
        for (int i = 0; i < n; i++) {
            if (i < full) {
                out.u16(advances[i]);
            }
            out.u16((flags & (i < full ? 1 : 2)) != 0 ? left[i] : in.i16());
        }
        return out.toBytes();
    }
}
