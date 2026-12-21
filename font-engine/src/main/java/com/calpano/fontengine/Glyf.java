package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

/** TrueType outlines: the tables {@code glyf} and {@code loca}, and {@code gvar}, which varies them. */
final class Glyf implements Outlines {

    private static final int DEEPEST = 16;
    private static final int LEFT = 4;

    private final Bytes glyf;
    private final Bytes loca;
    private final boolean longOffsets;
    private final Metrics metrics;
    private final Metrics heights;
    private final Gvar gvar;

    /**
     * @param heights as the metrics, for vertical text; or null
     * @param gvar    null if the outlines do not vary
     */
    Glyf(Bytes glyf, Bytes loca, boolean longOffsets, Metrics metrics, Metrics heights, Gvar gvar) {
        this.glyf = glyf;
        this.loca = loca;
        this.longOffsets = longOffsets;
        this.metrics = metrics;
        this.heights = heights;
        this.gvar = gvar;
    }

    /** Points of an outline. After those come four more, "phantom" ones: the first two are origin and advance, the others the same for vertical text. */
    static final class Points {
        final double[] x;
        final double[] y;
        final boolean[] on;
        /** The last point of each contour. */
        final int[] ends;

        Points(int n, int contours) {
            x = new double[n + LEFT];
            y = new double[n + LEFT];
            on = new boolean[n];
            ends = new int[contours];
        }

        int size() {
            return on.length;
        }
    }

    @Override
    public Path outline(int glyph) {
        return path(points(glyph, 0));
    }

    @Override
    public double advance(int glyph) {
        if (gvar == null) {
            return Double.NaN;
        }
        Points p = points(glyph, 0);
        return p.x[p.size() + 1] - p.x[p.size()];
    }

    /** Also points without a line between them count, such as anchors that some fonts have as contours. */
    @Override
    public int[] box(int glyph) {
        if (gvar == null) {
            Bytes in = data(glyph);
            if (in == null) {
                return new int[4];
            }
            int left = metrics.leftBearing(glyph);
            int width = Math.abs(in.i16(6) - in.i16(2));
            return new int[]{left, Math.max(in.i16(4), in.i16(8)), left + width, Math.min(in.i16(4), in.i16(8))};
        }
        Points p = points(glyph, 0);
        double left = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY;
        double top = Double.NEGATIVE_INFINITY;
        double bottom = Double.POSITIVE_INFINITY;
        for (int i = 0; i < p.size(); i++) {
            left = Math.min(left, p.x[i]);
            right = Math.max(right, p.x[i]);
            top = Math.max(top, p.y[i]);
            bottom = Math.min(bottom, p.y[i]);
        }
        double shift = -p.x[p.size()];
        return left >= right || bottom >= top ? new int[4]
                : new int[]{Variations.round(left + shift), Variations.round(top), Variations.round(right + shift), Variations.round(bottom)};
    }

    boolean varies() {
        return gvar != null;
    }

    /** For vertical text, after variation: how far above the baseline a glyph starts, and how high it is. */
    double[] height(int glyph) {
        Points p = points(glyph, 0);
        int n = p.size();
        return new double[]{p.y[n + 2], p.y[n + 2] - p.y[n + 3]};
    }

    private Bytes data(int glyph) {
        if (glyph < 0 || glyph >= metrics.glyphCount()) {
            throw new IllegalArgumentException("font has no glyph " + glyph);
        }
        return data(glyf, loca, longOffsets, glyph);
    }

    /** Null if the glyph has no outline. */
    static Bytes data(Bytes glyf, Bytes loca, boolean longOffsets, int glyph) {
        int from = longOffsets ? loca.u32(4 * glyph) : 2 * loca.u16(2 * glyph);
        int to = longOffsets ? loca.u32(4 * glyph + 4) : 2 * loca.u16(2 * glyph + 2);
        return to <= from || from >= glyf.length() ? null : glyf.part(from, Math.min(to, glyf.length()) - from);
    }

    private Points points(int glyph, int depth) {
        if (depth > DEEPEST) {
            throw new IllegalArgumentException("glyph " + glyph + " contains itself");
        }
        Bytes in = data(glyph);
        if (in == null) {
            Points none = new Points(0, 0);
            phantoms(none, glyph, 0, 0);
            if (gvar != null) {
                gvar.vary(glyph, none);
            }
            return none;
        }
        return in.i16(0) >= 0 ? simple(glyph, in) : composite(glyph, in, depth);
    }

    private void phantoms(Points p, int glyph, int xMin, int yMax) {
        int n = p.size();
        p.x[n] = xMin - metrics.leftBearing(glyph);
        p.x[n + 1] = p.x[n] + metrics.advance(glyph);
        if (heights != null) {
            p.y[n + 2] = yMax + heights.leftBearing(glyph);
            p.y[n + 3] = p.y[n + 2] - heights.advance(glyph);
        }
    }

    private Points simple(int glyph, Bytes in) {
        int contours = in.i16(0);
        int n = contours == 0 ? 0 : in.u16(8 + 2 * contours) + 1;
        Points p = new Points(n, contours);
        int previous = -1;
        for (int i = 0; i < contours; i++) {
            p.ends[i] = in.u16(10 + 2 * i);
            if (p.ends[i] < previous || p.ends[i] >= n) {
                throw new IllegalArgumentException("contours of glyph " + glyph + " are broken");
            }
            previous = p.ends[i];
        }
        int at = 10 + 2 * contours;
        at += 2 + in.u16(at);
        int[] flags = new int[n];
        for (int i = 0; i < n; ) {
            int flag = in.u8(at++);
            int repeat = (flag & 8) != 0 ? in.u8(at++) : 0;
            for (int r = 0; r <= repeat && i < n; r++) {
                p.on[i] = (flag & 1) != 0;
                flags[i++] = flag;
            }
        }
        at = coordinates(in, at, flags, 2, 16, p.x);
        coordinates(in, at, flags, 4, 32, p.y);
        phantoms(p, glyph, in.i16(2), in.i16(8));
        if (gvar != null) {
            gvar.vary(glyph, p);
        }
        return p;
    }

    private static int coordinates(Bytes in, int at, int[] flags, int small, int same, double[] target) {
        int value = 0;
        for (int i = 0; i < flags.length; i++) {
            if ((flags[i] & small) != 0) {
                value += (flags[i] & same) != 0 ? in.u8(at) : -in.u8(at);
                at++;
            } else if ((flags[i] & same) == 0) {
                value += in.i16(at);
                at += 2;
            }
            target[i] = value;
        }
        return at;
    }

    private Points composite(int glyph, Bytes in, int depth) {
        int n = 0;
        for (int at = 10, flags = 0x20; (flags & 0x20) != 0; n++) {
            flags = in.u16(at);
            at += size(flags);
        }
        Points offsets = new Points(n, 0);
        int[] starts = new int[n];
        for (int i = 0, at = 10; i < n; i++) {
            starts[i] = at;
            int flags = in.u16(at);
            if ((flags & 2) != 0) {
                offsets.x[i] = (flags & 1) != 0 ? in.i16(at + 4) : in.i8(at + 4);
                offsets.y[i] = (flags & 1) != 0 ? in.i16(at + 6) : in.i8(at + 5);
            }
            at += size(flags);
        }
        phantoms(offsets, glyph, in.i16(2), in.i16(8));
        if (gvar != null) {
            gvar.vary(glyph, offsets);
        }
        double[] frame = new double[2 * LEFT];
        for (int i = 0; i < LEFT; i++) {
            frame[2 * i] = offsets.x[n + i];
            frame[2 * i + 1] = offsets.y[n + i];
        }
        Points all = new Points(0, 0);
        for (int i = 0; i < n; i++) {
            int at = starts[i];
            int flags = in.u16(at);
            Points part = points(in.u16(at + 2), depth + 1);
            if ((flags & 0x200) != 0) {
                for (int k = 0; k < LEFT; k++) {
                    frame[2 * k] = part.x[part.size() + k];
                    frame[2 * k + 1] = part.y[part.size() + k];
                }
            }
            place(part, in, at, flags, offsets.x[i], offsets.y[i], all);
            all = joined(all, part);
        }
        for (int i = 0; i < LEFT; i++) {
            all.x[all.size() + i] = frame[2 * i];
            all.y[all.size() + i] = frame[2 * i + 1];
        }
        return all;
    }

    /** Of the entry for one part, in bytes. */
    static int size(int flags) {
        return 4 + ((flags & 1) != 0 ? 4 : 2) + ((flags & 8) != 0 ? 2 : (flags & 0x40) != 0 ? 4 : (flags & 0x80) != 0 ? 8 : 0);
    }

    private static void place(Points part, Bytes in, int at, int flags, double dx, double dy, Points before) {
        int m = at + ((flags & 1) != 0 ? 8 : 6);
        double a = 1;
        double b = 0;
        double c = 0;
        double d = 1;
        if ((flags & 8) != 0) {
            a = in.f2dot14(m);
            d = a;
        } else if ((flags & 0x40) != 0) {
            a = in.f2dot14(m);
            d = in.f2dot14(m + 2);
        } else if ((flags & 0x80) != 0) {
            a = in.f2dot14(m);
            b = in.f2dot14(m + 2);
            c = in.f2dot14(m + 4);
            d = in.f2dot14(m + 6);
        }
        for (int i = 0; i < part.size(); i++) {
            double x = part.x[i];
            part.x[i] = a * x + c * part.y[i];
            part.y[i] = b * x + d * part.y[i];
        }
        if ((flags & 2) == 0) {
            int to = (flags & 1) != 0 ? in.u16(at + 4) : in.u8(at + 4);
            int own = (flags & 1) != 0 ? in.u16(at + 6) : in.u8(at + 5);
            if (to >= before.size() || own >= part.size()) {
                throw new IllegalArgumentException("a glyph is joined at a point that is not there");
            }
            dx = before.x[to] - part.x[own];
            dy = before.y[to] - part.y[own];
        } else if ((flags & 0x1800) == 0x800) {
            dx *= Math.sqrt(a * a + b * b);
            dy *= Math.sqrt(c * c + d * d);
        }
        for (int i = 0; i < part.size(); i++) {
            part.x[i] += dx;
            part.y[i] += dy;
        }
    }

    private static Points joined(Points a, Points b) {
        int n = a.size();
        Points r = new Points(n + b.size(), a.ends.length + b.ends.length);
        System.arraycopy(a.x, 0, r.x, 0, n);
        System.arraycopy(a.y, 0, r.y, 0, n);
        System.arraycopy(a.on, 0, r.on, 0, n);
        System.arraycopy(b.x, 0, r.x, n, b.size());
        System.arraycopy(b.y, 0, r.y, n, b.size());
        System.arraycopy(b.on, 0, r.on, n, b.size());
        System.arraycopy(a.ends, 0, r.ends, 0, a.ends.length);
        for (int i = 0; i < b.ends.length; i++) {
            r.ends[a.ends.length + i] = n + b.ends[i];
        }
        return r;
    }

    /** Points off the curve are control points; between two of them, the middle is on the curve. */
    private static Path path(Points p) {
        Path path = new Path();
        double shift = -p.x[p.size()];
        int first = 0;
        for (int end : p.ends) {
            int n = end - first + 1;
            if (n >= 2) {
                contour(p, first, n, shift, path);
            }
            first = end + 1;
        }
        return path;
    }

    private static void contour(Points p, int first, int n, double shift, Path path) {
        int start = 0;
        while (start < n && !p.on[first + start]) {
            start++;
        }
        double x0;
        double y0;
        if (start == n) {
            start = n - 1;
            x0 = (p.x[first] + p.x[first + n - 1]) / 2 + shift;
            y0 = (p.y[first] + p.y[first + n - 1]) / 2;
        } else {
            x0 = p.x[first + start] + shift;
            y0 = p.y[first + start];
        }
        boolean allOff = !p.on[first + start];
        path.moveTo(x0, y0);
        boolean control = false;
        double cx = 0;
        double cy = 0;
        int steps = allOff ? n : n - 1;
        for (int i = 1; i <= steps; i++) {
            int k = first + (start + i) % n;
            double x = p.x[k] + shift;
            double y = p.y[k];
            if (p.on[k]) {
                if (control) {
                    path.quadraticTo(cx, cy, x, y);
                } else {
                    path.lineTo(x, y);
                }
                control = false;
            } else {
                if (control) {
                    path.quadraticTo(cx, cy, (cx + x) / 2, (cy + y) / 2);
                }
                control = true;
                cx = x;
                cy = y;
            }
        }
        if (control) {
            path.quadraticTo(cx, cy, x0, y0);
        }
        path.close();
    }
}
