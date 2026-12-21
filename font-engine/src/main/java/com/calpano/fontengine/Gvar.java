package com.calpano.fontengine;

/** How the points of TrueType outlines move in a variable font: the table {@code gvar}. */
final class Gvar {

    private final Bytes table;
    private final double[] at;

    Gvar(Bytes table, double[] at) {
        this.table = table;
        this.at = at;
    }

    void vary(int glyph, Glyf.Points p) {
        if (glyph >= table.u16(12)) {
            return;
        }
        boolean wide = (table.u16(14) & 1) != 0;
        int from = wide ? table.u32(20 + 4 * glyph) : 2 * table.u16(20 + 2 * glyph);
        int to = wide ? table.u32(24 + 4 * glyph) : 2 * table.u16(22 + 2 * glyph);
        if (to <= from) {
            return;
        }
        Bytes in = table.part(table.u32(16) + from, to - from);
        int axes = table.u16(4);
        int n = p.x.length;
        double[] sumX = new double[n];
        double[] sumY = new double[n];
        Packed data = new Packed(in, in.u16(2));
        int[] shared = (in.u16(0) & 0x8000) != 0 ? data.points() : null;
        int tuples = in.u16(0) & 0xFFF;
        int start = data.at;
        int header = 4;
        for (int t = 0; t < tuples; t++) {
            int size = in.u16(header);
            int index = in.u16(header + 2);
            header += 4;
            Bytes peak = table;
            int peakAt = table.u32(8) + 2 * axes * (index & 0xFFF);
            if ((index & 0x8000) != 0) {
                peak = in;
                peakAt = header;
                header += 2 * axes;
            }
            boolean between = (index & 0x4000) != 0;
            double share = 1;
            for (int a = 0; a < axes && share != 0; a++) {
                double v = peak.f2dot14(peakAt + 2 * a);
                double low = between ? in.f2dot14(header + 2 * a) : Math.min(v, 0);
                double high = between ? in.f2dot14(header + 2 * axes + 2 * a) : Math.max(v, 0);
                share *= share(a < at.length ? at[a] : 0, low, v, high, between);
            }
            if (between) {
                header += 4 * axes;
            }
            if (share != 0) {
                data.at = start;
                int[] points = (index & 0x2000) != 0 ? data.points() : shared;
                int count = points == null ? n : points.length;
                double[] dx = data.deltas(count);
                double[] dy = data.deltas(count);
                add(p, points, dx, dy, share, sumX, sumY);
            }
            start += size;
        }
        for (int i = 0; i < n; i++) {
            p.x[i] += sumX[i];
            p.y[i] += sumY[i];
        }
    }

    /** Without a start and an end, the change grows from 0 to the peak, and is gone beyond it. */
    private static double share(double v, double low, double peak, double high, boolean between) {
        if (between || peak == 0 || v == peak) {
            return Variations.share(v, low, peak, high);
        }
        return v == 0 || v < low || v > high ? 0 : v / peak;
    }

    /** @param points null if all points are given */
    private static void add(Glyf.Points p, int[] points, double[] dx, double[] dy, double share, double[] sumX, double[] sumY) {
        int n = p.x.length;
        if (points == null) {
            for (int i = 0; i < n; i++) {
                sumX[i] += share * dx[i];
                sumY[i] += share * dy[i];
            }
            return;
        }
        double[] allX = new double[n];
        double[] allY = new double[n];
        boolean[] given = new boolean[n];
        for (int i = 0; i < points.length; i++) {
            if (points[i] < n) {
                given[points[i]] = true;
                allX[points[i]] = dx[i];
                allY[points[i]] = dy[i];
            }
        }
        int first = 0;
        for (int end : p.ends) {
            fill(p.x, allX, given, first, end);
            fill(p.y, allY, given, first, end);
            first = end + 1;
        }
        for (int i = 0; i < n; i++) {
            sumX[i] += share * allX[i];
            sumY[i] += share * allY[i];
        }
    }

    /** Points of a contour without a change get one from their neighbours that have one. */
    private static void fill(double[] v, double[] d, boolean[] given, int first, int last) {
        int start = first;
        while (start <= last && !given[start]) {
            start++;
        }
        if (start > last) {
            return;
        }
        int size = last - first + 1;
        int before = start;
        for (int step = 1; step <= size; step++) {
            int i = first + (start - first + step) % size;
            if (!given[i]) {
                continue;
            }
            for (int k = first + (before - first + 1) % size; k != i; k = first + (k - first + 1) % size) {
                d[k] = between(v[k], v[before], v[i], d[before], d[i]);
            }
            before = i;
        }
    }

    private static double between(double v, double v1, double v2, double d1, double d2) {
        if (v1 == v2) {
            return d1 == d2 ? d1 : 0;
        }
        if (v1 > v2) {
            return between(v, v2, v1, d2, d1);
        }
        return v <= v1 ? d1 : v >= v2 ? d2 : d1 + (d2 - d1) * (v - v1) / (v2 - v1);
    }

    /** Numbers in runs of bytes or words. */
    private static final class Packed {
        private final Bytes in;
        private int at;

        Packed(Bytes in, int at) {
            this.in = in;
            this.at = at;
        }

        /** Null for all points. */
        int[] points() {
            int n = in.u8(at++);
            if (n == 0) {
                return null;
            }
            if ((n & 0x80) != 0) {
                n = (n & 0x7F) << 8 | in.u8(at++);
            }
            int[] points = new int[n];
            int value = 0;
            for (int i = 0; i < n; ) {
                int control = in.u8(at++);
                for (int run = (control & 0x7F) + 1; run > 0 && i < n; run--) {
                    if ((control & 0x80) != 0) {
                        value += in.u16(at);
                        at += 2;
                    } else {
                        value += in.u8(at++);
                    }
                    points[i++] = value;
                }
            }
            return points;
        }

        double[] deltas(int n) {
            double[] deltas = new double[n];
            for (int i = 0; i < n; ) {
                int control = in.u8(at++);
                int size = switch (control >> 6) {
                    case 0 -> 1;
                    case 1 -> 2;
                    case 2 -> 0;
                    default -> 4;
                };
                for (int run = (control & 0x3F) + 1; run > 0 && i < n; run--) {
                    deltas[i++] = size == 0 ? 0 : size == 1 ? in.i8(at) : size == 2 ? in.i16(at) : in.i32(at);
                    at += size;
                }
            }
            return deltas;
        }
    }
}
