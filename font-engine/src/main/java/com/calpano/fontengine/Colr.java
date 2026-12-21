package com.calpano.fontengine;

import com.calpano.fontengine.Paint.Color;
import com.calpano.fontengine.Paint.ColorLine;
import com.calpano.fontengine.Paint.Extend;
import com.calpano.fontengine.Paint.Mode;
import com.calpano.fontengine.Paint.Stop;
import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Bounds;
import com.calpano.vectorshapes.api.Path;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Color glyphs: the table {@code COLR}, versions 0 and 1, with the colors of {@code CPAL}. */
final class Colr {

    private static final int DEEPEST = 64;
    /** How many paints one glyph may have, against fonts whose paints multiply. */
    private static final int MOST = 50_000;
    private static final int TEXT_COLOR = 0xFFFF;
    private static final int NO_VARIATION = -1;

    private final Bytes colr;
    private final Bytes cpal;
    private final Outlines outlines;
    private final Bytes baseGlyphs;
    private final Bytes layers;
    private final Bytes clips;
    private final Bytes varMap;
    private final VariationStore variations;

    Colr(Bytes colr, Bytes cpal, Outlines outlines, double[] at) {
        this.colr = colr;
        this.cpal = cpal;
        this.outlines = outlines;
        boolean paints = colr.u16(0) >= 1;
        baseGlyphs = paints ? colr.ref32(14) : null;
        layers = paints ? colr.ref32(18) : null;
        clips = paints ? colr.ref32(22) : null;
        varMap = paints ? colr.ref32(26) : null;
        Bytes store = paints && at.length > 0 ? colr.ref32(30) : null;
        variations = store == null ? null : new VariationStore(store, at);
    }

    int palettes() {
        return cpal.u16(4);
    }

    /** Null if the glyph has no colors. */
    ColorGlyph glyph(int glyph, int palette) {
        if (palette < 0 || palette >= palettes()) {
            throw new IllegalArgumentException("font has no palette " + palette);
        }
        Reader reader = new Reader(palette);
        int at = paintOf(glyph);
        if (at >= 0) {
            return new ColorGlyph(reader.once(glyph, baseGlyphs.from(at), 0), clip(glyph));
        }
        int record = layered(glyph);
        return record < 0 ? null : new ColorGlyph(reader.layered(record), null);
    }

    boolean has(int glyph) {
        return paintOf(glyph) >= 0 || layered(glyph) >= 0;
    }

    private int paintOf(int glyph) {
        int low = 0;
        int high = baseGlyphs == null ? 0 : baseGlyphs.u32(0);
        while (low < high) {
            int mid = low + high >>> 1;
            int id = baseGlyphs.u16(4 + 6 * mid);
            if (id == glyph) {
                return baseGlyphs.u32(6 + 6 * mid);
            }
            if (id < glyph) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return -1;
    }

    /** Where the record of a glyph of version 0 is, or -1. */
    private int layered(int glyph) {
        int records = colr.u32(4);
        int low = 0;
        int high = records == 0 ? 0 : colr.u16(2);
        while (low < high) {
            int mid = low + high >>> 1;
            int id = colr.u16(records + 6 * mid);
            if (id == glyph) {
                return records + 6 * mid;
            }
            if (id < glyph) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return -1;
    }

    private Bounds clip(int glyph) {
        int n = clips == null ? 0 : clips.u32(1);
        for (int i = 0; i < n; i++) {
            int record = 5 + 7 * i;
            if (glyph >= clips.u16(record) && glyph <= clips.u16(record + 2)) {
                Bytes box = clips.from(clips.u24(record + 4));
                int variation = box.u8(0) == 2 ? box.i32(9) : NO_VARIATION;
                return new Bounds(box.i16(1) + delta(variation, 0), box.i16(3) + delta(variation, 1),
                        box.i16(5) + delta(variation, 2), box.i16(7) + delta(variation, 3));
            }
        }
        return null;
    }

    /** The change of the number that is {@code i} after the first of a paint. */
    private double delta(int variation, int i) {
        if (variations == null || variation == NO_VARIATION) {
            return 0;
        }
        int index = variation + i;
        return varMap == null ? variations.delta(index >>> 16, index & 0xFFFF) : variations.mapped(varMap, index);
    }

    private Color color(int palette, int index, double alpha) {
        double a = Math.max(0, Math.min(1, alpha));
        if (index == TEXT_COLOR) {
            return new Color(true, 0, 0, 0, a);
        }
        if (index >= cpal.u16(2)) {
            throw new IllegalArgumentException("font has no color " + index);
        }
        int record = cpal.u32(8) + 4 * (cpal.u16(12 + 2 * palette) + index);
        return new Color(false, cpal.u8(record + 2), cpal.u8(record + 1), cpal.u8(record), a * cpal.u8(record + 3) / 255);
    }

    private final class Reader {
        private final int palette;
        private int count;
        /** The glyphs that are being read, and the layers, those as -1 and below. */
        private final Set<Integer> inside = new HashSet<>();

        Reader(int palette) {
            this.palette = palette;
        }

        Paint layered(int record) {
            List<Paint> list = new ArrayList<>();
            int first = colr.u16(record + 2);
            int n = colr.u16(record + 4);
            for (int i = 0; i < n; i++) {
                int layer = colr.u32(8) + 4 * (first + i);
                list.add(new Paint.Clip(outlines.outline(colr.u16(layer)),
                        new Paint.Solid(color(palette, colr.u16(layer + 2), 1))));
            }
            return new Paint.Layers(list);
        }

        /** What is there again inside of itself paints nothing. */
        private Paint once(int key, Bytes in, int depth) {
            if (!inside.add(key)) {
                return new Paint.Layers(List.of());
            }
            Paint paint = paint(in, depth);
            inside.remove(key);
            return paint;
        }

        /** An odd format, but for 1 and 11, is the one before it with a variation at the end. */
        Paint paint(Bytes in, int depth) {
            if (depth > DEEPEST || ++count > MOST) {
                throw new IllegalArgumentException("a color glyph has too many paints");
            }
            int format = in.u8(0);
            return switch (format) {
                case 1 -> layers(in, depth);
                case 2 -> new Paint.Solid(color(palette, in.u16(1), in.f2dot14(3)));
                case 3 -> new Paint.Solid(color(palette, in.u16(1), in.f2dot14(3) + delta(in.i32(5), 0) / 16384));
                case 4, 5 -> linear(in, format == 5, format == 5 ? in.i32(16) : NO_VARIATION);
                case 6, 7 -> radial(in, format == 7, format == 7 ? in.i32(16) : NO_VARIATION);
                case 8, 9 -> sweep(in, format == 9, format == 9 ? in.i32(12) : NO_VARIATION);
                case 10 -> new Paint.Clip(outlines.outline(in.u16(4)), paint(in.from(in.u24(1)), depth + 1));
                case 11 -> glyph(in.u16(1), depth);
                case 12, 13 -> {
                    Bytes m = in.from(in.u24(4));
                    int v = format == 13 ? m.i32(24) : NO_VARIATION;
                    double[] n = new double[6];
                    for (int i = 0; i < 6; i++) {
                        n[i] = m.fixed(4 * i) + delta(v, i) / 65536;
                    }
                    yield moved(in, depth, new Affine(n[0], n[1], n[2], n[3], n[4], n[5]));
                }
                case 14, 15 -> {
                    int v = format == 15 ? in.i32(8) : NO_VARIATION;
                    yield moved(in, depth, Affine.translate(in.i16(4) + delta(v, 0), in.i16(6) + delta(v, 1)));
                }
                case 16, 17, 18, 19 -> {
                    boolean centered = format >= 18;
                    int v = format % 2 == 0 ? NO_VARIATION : in.i32(centered ? 12 : 8);
                    Affine scale = Affine.scale(fraction(in, 4, v, 0), fraction(in, 6, v, 1));
                    yield moved(in, depth, centered ? around(scale, in, 8, v, 2) : scale);
                }
                case 20, 21, 22, 23 -> {
                    boolean centered = format >= 22;
                    int v = format % 2 == 0 ? NO_VARIATION : in.i32(centered ? 10 : 6);
                    double s = fraction(in, 4, v, 0);
                    yield moved(in, depth, centered ? around(Affine.scale(s, s), in, 6, v, 1) : Affine.scale(s, s));
                }
                case 24, 25, 26, 27 -> {
                    boolean centered = format >= 26;
                    int v = format % 2 == 0 ? NO_VARIATION : in.i32(centered ? 10 : 6);
                    Affine turn = Affine.rotate(180 * fraction(in, 4, v, 0));
                    yield moved(in, depth, centered ? around(turn, in, 6, v, 1) : turn);
                }
                case 28, 29, 30, 31 -> {
                    boolean centered = format >= 30;
                    int v = format % 2 == 0 ? NO_VARIATION : in.i32(centered ? 12 : 8);
                    Affine skew = new Affine(1, Math.tan(Math.toRadians(180 * fraction(in, 6, v, 1))),
                            -Math.tan(Math.toRadians(180 * fraction(in, 4, v, 0))), 1, 0, 0);
                    yield moved(in, depth, centered ? around(skew, in, 8, v, 2) : skew);
                }
                case 32 -> {
                    int mode = in.u8(4);
                    if (mode >= Mode.values().length) {
                        throw new IllegalArgumentException("a color glyph has the unknown mode " + mode);
                    }
                    yield new Paint.Mix(Mode.values()[mode], paint(in.from(in.u24(1)), depth + 1),
                            paint(in.from(in.u24(5)), depth + 1));
                }
                default -> throw new IllegalArgumentException("a color glyph has the unknown paint " + format);
            };
        }

        private Paint layers(Bytes in, int depth) {
            int n = in.u8(1);
            int first = in.u32(2);
            if (layers == null || first > layers.u32(0) - n) {
                throw new IllegalArgumentException("a color glyph has layers that are not there");
            }
            List<Paint> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                list.add(once(-1 - first - i, layers.from(layers.u32(4 + 4 * (first + i))), depth + 1));
            }
            return new Paint.Layers(list);
        }

        private Paint glyph(int glyph, int depth) {
            int at = paintOf(glyph);
            if (at < 0) {
                return new Paint.Layers(List.of());
            }
            Paint paint = once(glyph, baseGlyphs.from(at), depth + 1);
            Bounds clip = clip(glyph);
            if (clip == null) {
                return paint;
            }
            return new Paint.Clip(new Path().moveTo(clip.left(), clip.top())
                    .lineTo(clip.right(), clip.top()).lineTo(clip.right(), clip.bottom()).lineTo(clip.left(), clip.bottom())
                    .close(), paint);
        }

        private Paint moved(Bytes in, int depth, Affine affine) {
            return new Paint.Moved(affine, paint(in.from(in.u24(1)), depth + 1));
        }

        private double fraction(Bytes in, int at, int variation, int i) {
            return in.f2dot14(at) + delta(variation, i) / 16384;
        }

        private Affine around(Affine affine, Bytes in, int center, int variation, int i) {
            double x = in.i16(center) + delta(variation, i);
            double y = in.i16(center + 2) + delta(variation, i + 1);
            return Affine.translate(x, y).times(affine).times(Affine.translate(-x, -y));
        }

        private double length(Bytes in, int at, int variation, int i) {
            return in.i16(at) + delta(variation, i);
        }

        /** The third point turns the lines of the same color; they are put across the line from the first to the second. */
        private Paint linear(Bytes in, boolean varies, int v) {
            double x0 = length(in, 4, v, 0);
            double y0 = length(in, 6, v, 1);
            double x1 = length(in, 8, v, 2) - x0;
            double y1 = length(in, 10, v, 3) - y0;
            double acrossX = -(length(in, 14, v, 5) - y0);
            double acrossY = length(in, 12, v, 4) - x0;
            double square = acrossX * acrossX + acrossY * acrossY;
            double share = square == 0 ? 0 : (x1 * acrossX + y1 * acrossY) / square;
            if (share == 0) {
                return new Paint.Layers(List.of());
            }
            return new Paint.Linear(x0, y0, x0 + share * acrossX, y0 + share * acrossY, colors(in, varies));
        }

        private Paint radial(Bytes in, boolean varies, int v) {
            return new Paint.Radial(length(in, 4, v, 0), length(in, 6, v, 1), Math.max(0, in.u16(8) + delta(v, 2)),
                    length(in, 10, v, 3), length(in, 12, v, 4), Math.max(0, in.u16(14) + delta(v, 5)),
                    colors(in, varies));
        }

        private Paint sweep(Bytes in, boolean varies, int v) {
            return new Paint.Sweep(length(in, 4, v, 0), length(in, 6, v, 1), 180 * (fraction(in, 8, v, 2) + 1),
                    180 * (fraction(in, 10, v, 3) + 1), colors(in, varies));
        }

        private ColorLine colors(Bytes paint, boolean varies) {
            Bytes in = paint.from(paint.u24(1));
            int n = in.u16(1);
            int size = varies ? 10 : 6;
            List<Stop> stops = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int at = 3 + size * i;
                int v = varies ? in.i32(at + 6) : NO_VARIATION;
                stops.add(new Stop(fraction(in, at, v, 0), color(palette, in.u16(at + 2), fraction(in, at + 4, v, 1))));
            }
            stops.sort((a, b) -> Double.compare(a.offset(), b.offset()));
            int extend = in.u8(0);
            return new ColorLine(extend == 1 ? Extend.REPEAT : extend == 2 ? Extend.REFLECT : Extend.PAD, stops);
        }
    }
}
