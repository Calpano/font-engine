package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

import java.util.HashMap;
import java.util.Map;

/** PostScript outlines: the tables {@code CFF} and {@code CFF2}, whose glyphs are little programs, called charstrings. */
final class Cff implements Outlines {

    private static final int CHAR_STRINGS = 17;
    private static final int PRIVATE = 18;
    private static final int LOCAL_SUBRS = 19;
    private static final int VARIATION_INDEX = 22;
    private static final int VARIATION_STORE = 24;
    private static final int FONT_MATRIX = 1207;
    private static final int FD_ARRAY = 1236;
    private static final int FD_SELECT = 1237;
    private static final int STACK = 513;

    private final Bytes cff;
    private final boolean two;
    private final Index glyphs;
    private final Index global;
    private final Bytes select;
    private final Index[] local;
    /** For each font dictionary, which part of the variation store its glyphs start with. */
    private final int[] variationIndex;
    private final VariationStore variations;

    /** @param at where in the space of the font; only {@code CFF2} varies */
    Cff(Bytes cff, double[] at) {
        this.cff = cff;
        two = cff.u8(0) == 2;
        Map<Integer, double[]> top;
        if (two) {
            int start = cff.u8(2);
            int size = cff.u16(3);
            top = dict(cff.part(start, size));
            global = new Index(cff, start + size, true);
        } else {
            Index names = new Index(cff, cff.u8(2), false);
            Index tops = new Index(cff, names.end, false);
            Index strings = new Index(cff, tops.end, false);
            global = new Index(cff, strings.end, false);
            top = dict(tops.get(0));
        }
        glyphs = new Index(cff, offset(top, CHAR_STRINGS), two);
        double[] matrix = top.get(FONT_MATRIX);
        if (matrix != null && (matrix.length != 6 || matrix[1] != 0 || matrix[2] != 0 || matrix[4] != 0 || matrix[5] != 0)) {
            throw new IllegalArgumentException("font has a skewed matrix in its table 'CFF ', which is not supported");
        }
        variations = two && top.containsKey(VARIATION_STORE)
                ? new VariationStore(cff.from(offset(top, VARIATION_STORE) + 2), at) : null;
        if (two || top.containsKey(FD_ARRAY)) {
            Index fonts = new Index(cff, offset(top, FD_ARRAY), two);
            local = new Index[fonts.count];
            variationIndex = new int[fonts.count];
            for (int i = 0; i < local.length; i++) {
                readPrivate(dict(fonts.get(i)), i);
            }
            select = two && !top.containsKey(FD_SELECT) ? null : cff.from(offset(top, FD_SELECT));
        } else {
            local = new Index[1];
            variationIndex = new int[1];
            readPrivate(top, 0);
            select = null;
        }
    }

    private static int offset(Map<Integer, double[]> dict, int key) {
        double[] value = dict.get(key);
        if (value == null || value.length == 0) {
            throw new IllegalArgumentException("table 'CFF ' has no entry " + key);
        }
        return (int) value[0];
    }

    private void readPrivate(Map<Integer, double[]> font, int i) {
        double[] range = font.get(PRIVATE);
        if (range == null || range.length < 2) {
            return;
        }
        Map<Integer, double[]> dict = dict(cff.part((int) range[1], (int) range[0]));
        double[] subrs = dict.get(LOCAL_SUBRS);
        local[i] = subrs == null || subrs.length == 0 ? null : new Index(cff, (int) range[1] + (int) subrs[0], two);
        double[] index = dict.get(VARIATION_INDEX);
        variationIndex[i] = index == null || index.length == 0 ? 0 : (int) index[0];
    }

    /** Pieces of different size, one after the other. */
    static final class Index {
        private final Bytes in;
        /** Where the offsets start, after the size of these. */
        private final int at;
        private final int size;
        final int count;
        final int end;

        /** @param wide whether the count has 4 bytes, as in {@code CFF2}, not 2 */
        Index(Bytes in, int start, boolean wide) {
            this.in = in;
            count = wide ? in.u32(start) : in.u16(start);
            int offsets = start + (wide ? 4 : 2);
            at = offsets + 1;
            size = count == 0 ? 0 : in.u8(offsets);
            if (count > in.length() / Math.max(1, size)) {
                throw new IllegalArgumentException("table 'CFF ' is broken");
            }
            end = count == 0 ? offsets : base() + offset(count);
        }

        private int base() {
            return at - 1 + size * (count + 1);
        }

        private int offset(int i) {
            return in.unsigned(at + size * i, size);
        }

        Bytes get(int i) {
            if (i < 0 || i >= count) {
                throw new IllegalArgumentException("no entry " + i + " in table 'CFF '");
            }
            return in.part(base() + offset(i), offset(i + 1) - offset(i));
        }
    }

    /** By operator; those of two bytes, 12 and another, are 1200 and that. */
    private static Map<Integer, double[]> dict(Bytes in) {
        Map<Integer, double[]> dict = new HashMap<>();
        double[] stack = new double[STACK];
        int n = 0;
        int at = 0;
        while (at < in.length()) {
            int b = in.u8(at++);
            if (b <= 24) {
                int key = b == 12 ? 1200 + in.u8(at++) : b;
                double[] values = new double[n];
                System.arraycopy(stack, 0, values, 0, n);
                dict.put(key, values);
                n = 0;
                continue;
            }
            double value;
            if (b == 28) {
                value = in.i16(at);
                at += 2;
            } else if (b == 29) {
                value = in.i32(at);
                at += 4;
            } else if (b == 30) {
                StringBuilder text = new StringBuilder();
                boolean more = true;
                while (more) {
                    int two = in.u8(at++);
                    more = nibble(two >> 4, text) && nibble(two & 15, text);
                }
                value = Double.parseDouble(text.toString());
            } else if (b >= 32 && b <= 246) {
                value = b - 139;
            } else if (b >= 247 && b <= 250) {
                value = (b - 247) * 256 + in.u8(at++) + 108;
            } else if (b >= 251 && b <= 254) {
                value = -(b - 251) * 256 - in.u8(at++) - 108;
            } else {
                throw new IllegalArgumentException("table 'CFF ' is broken");
            }
            if (n == stack.length) {
                throw new IllegalArgumentException("table 'CFF ' is broken");
            }
            stack[n++] = value;
        }
        return dict;
    }

    private static boolean nibble(int v, StringBuilder text) {
        if (v == 15) {
            return false;
        }
        text.append(v < 10 ? String.valueOf(v) : v == 10 ? "." : v == 11 ? "E" : v == 12 ? "E-" : "-");
        return true;
    }

    int fontOf(int glyph) {
        int font = 0;
        if (select != null) {
            int format = select.u8(0);
            if (format == 0) {
                font = select.u8(1 + glyph);
            } else if (format == 4) {
                int ranges = select.u32(1);
                for (int i = 0; i < ranges && select.u32(5 + 6 * i) <= glyph; i++) {
                    font = select.u16(9 + 6 * i);
                }
            } else {
                int ranges = select.u16(1);
                for (int i = 0; i < ranges && select.u16(3 + 3 * i) <= glyph; i++) {
                    font = select.u8(5 + 3 * i);
                }
            }
        }
        return font;
    }

    /** Which subroutines are used, by their index: those for all glyphs, and those of each font dictionary. */
    static final class Uses {
        final boolean[] global;
        final boolean[][] local;

        private Uses(Cff cff) {
            global = new boolean[cff.global.count];
            local = new boolean[cff.local.length][];
            for (int i = 0; i < local.length; i++) {
                local[i] = new boolean[cff.local[i] == null ? 0 : cff.local[i].count];
            }
        }
    }

    /** What the glyphs use. */
    Uses uses(int[] of) {
        Uses uses = new Uses(this);
        for (int glyph : of) {
            Program program = new Program(new Path(), fontOf(glyph));
            program.uses = uses;
            program.run(glyphs.get(glyph), 0);
        }
        return uses;
    }

    @Override
    public Path outline(int glyph) {
        Path path = new Path();
        Program program = new Program(path, fontOf(glyph));
        program.run(glyphs.get(glyph), 0);
        program.close();
        return path;
    }

    @Override
    public double advance(int glyph) {
        return Double.NaN;
    }

    /** Runs a charstring of type 2, or that of {@code CFF2}, which has no width, and numbers that vary. */
    private final class Program {
        private final Path path;
        private final int font;
        private final Index subrs;
        /** Where to note the subroutines, or null. */
        private Uses uses;
        private final double[] stack = new double[STACK];
        private int part;
        private final double[] store = new double[32];
        private int n;
        private double x;
        private double y;
        private int hints;
        private boolean open;
        private boolean widthSeen;

        Program(Path path, int font) {
            this.path = path;
            this.font = font;
            subrs = font < local.length ? local[font] : null;
            part = font < local.length ? variationIndex[font] : 0;
            widthSeen = two;
        }

        /** Some numbers, and then for each of them its changes in all regions: puts these in. */
        private void blend() {
            int count = (int) pop();
            int regions = variations == null ? 0 : variations.regions(part);
            if (count < 0 || count > n || n < count * (regions + 1)) {
                throw broken();
            }
            int first = n - count * (regions + 1);
            for (int i = 0; i < count; i++) {
                for (int r = 0; r < regions; r++) {
                    stack[first + i] += stack[first + count + i * regions + r] * variations.share(part, r);
                }
            }
            n = first + count;
        }

        private void push(double v) {
            if (n == stack.length) {
                throw broken();
            }
            stack[n++] = v;
        }

        private double pop() {
            if (n == 0) {
                throw broken();
            }
            return stack[--n];
        }

        private IllegalArgumentException broken() {
            return new IllegalArgumentException("a glyph in table 'CFF ' is broken");
        }

        void close() {
            if (open) {
                path.close();
            }
            open = false;
        }

        /** The first operator may have the width before its own numbers; it is dropped, as {@code hmtx} has it too. */
        private int skipWidth(boolean there) {
            int from = !widthSeen && there ? 1 : 0;
            widthSeen = true;
            return from;
        }

        private void move(double dx, double dy) {
            close();
            x += dx;
            y += dy;
            path.moveTo(x, y);
            open = true;
        }

        private void line(double dx, double dy) {
            x += dx;
            y += dy;
            path.lineTo(x, y);
        }

        private void curve(double dx1, double dy1, double dx2, double dy2, double dx3, double dy3) {
            double x1 = x + dx1;
            double y1 = y + dy1;
            double x2 = x1 + dx2;
            double y2 = y1 + dy2;
            x = x2 + dx3;
            y = y2 + dy3;
            path.cubicTo(x1, y1, x2, y2, x, y);
        }

        private void need(int count) {
            if (n < count) {
                throw broken();
            }
        }

        private void needOpen() {
            if (!open) {
                throw broken();
            }
        }

        /** Whether the glyph has ended. */
        boolean run(Bytes in, int depth) {
            if (depth > 10) {
                throw broken();
            }
            double[] s = stack;
            int at = 0;
            while (at < in.length()) {
                int b = in.u8(at++);
                if (b >= 32 || b == 28) {
                    if (b == 28) {
                        push(in.i16(at));
                        at += 2;
                    } else if (b <= 246) {
                        push(b - 139);
                    } else if (b <= 250) {
                        push((b - 247) * 256 + in.u8(at++) + 108);
                    } else if (b <= 254) {
                        push(-(b - 251) * 256 - in.u8(at++) - 108);
                    } else {
                        push(in.fixed(at));
                        at += 4;
                    }
                    continue;
                }
                switch (b) {
                    case 1, 3, 18, 23 -> {
                        skipWidth(n % 2 == 1);
                        hints += n / 2;
                        n = 0;
                    }
                    case 19, 20 -> {
                        skipWidth(n % 2 == 1);
                        hints += n / 2;
                        n = 0;
                        at += (hints + 7) / 8;
                    }
                    case 21 -> {
                        need(2);
                        int from = skipWidth(n > 2);
                        move(s[from], s[from + 1]);
                        n = 0;
                    }
                    case 22 -> {
                        need(1);
                        move(s[skipWidth(n > 1)], 0);
                        n = 0;
                    }
                    case 4 -> {
                        need(1);
                        move(0, s[skipWidth(n > 1)]);
                        n = 0;
                    }
                    case 10, 29 -> {
                        Index index = b == 10 ? subrs : global;
                        if (index == null) {
                            throw broken();
                        }
                        int bias = index.count < 1240 ? 107 : index.count < 33900 ? 1131 : 32768;
                        int number = (int) pop() + bias;
                        Bytes subr = index.get(number);
                        if (uses != null) {
                            (b == 10 ? uses.local[font] : uses.global)[number] = true;
                        }
                        if (run(subr, depth + 1)) {
                            return true;
                        }
                    }
                    case 15 -> {
                        if (!two) {
                            throw broken();
                        }
                        part = (int) pop();
                    }
                    case 16 -> {
                        if (!two) {
                            throw broken();
                        }
                        blend();
                    }
                    case 11 -> {
                        return false;
                    }
                    case 14 -> {
                        int from = skipWidth(n == 1 || n == 5);
                        if (n - from >= 4) {
                            throw new IllegalArgumentException("a glyph is made of two others in the old way of table 'CFF ', which is not supported");
                        }
                        return true;
                    }
                    case 12 -> {
                        two(in.u8(at++));
                    }
                    default -> {
                        needOpen();
                        draw(b);
                        n = 0;
                    }
                }
            }
            return false;
        }

        private void draw(int b) {
            double[] s = stack;
            int i = 0;
            switch (b) {
                case 5 -> {
                    for (; i + 2 <= n; i += 2) {
                        line(s[i], s[i + 1]);
                    }
                }
                case 6, 7 -> {
                    for (boolean horizontal = b == 6; i < n; i++, horizontal = !horizontal) {
                        line(horizontal ? s[i] : 0, horizontal ? 0 : s[i]);
                    }
                }
                case 8, 24 -> {
                    for (; i + 6 <= n; i += 6) {
                        curve(s[i], s[i + 1], s[i + 2], s[i + 3], s[i + 4], s[i + 5]);
                    }
                    if (b == 24) {
                        need(i + 2);
                        line(s[i], s[i + 1]);
                    }
                }
                case 25 -> {
                    for (; i + 8 <= n; i += 2) {
                        line(s[i], s[i + 1]);
                    }
                    need(i + 6);
                    curve(s[i], s[i + 1], s[i + 2], s[i + 3], s[i + 4], s[i + 5]);
                }
                case 26 -> {
                    double dx = n % 4 == 1 ? s[i++] : 0;
                    for (; i + 4 <= n; i += 4) {
                        curve(dx, s[i], s[i + 1], s[i + 2], 0, s[i + 3]);
                        dx = 0;
                    }
                }
                case 27 -> {
                    double dy = n % 4 == 1 ? s[i++] : 0;
                    for (; i + 4 <= n; i += 4) {
                        curve(s[i], dy, s[i + 1], s[i + 2], s[i + 3], 0);
                        dy = 0;
                    }
                }
                case 30, 31 -> {
                    for (boolean horizontal = b == 31; i + 4 <= n; i += 4, horizontal = !horizontal) {
                        double last = n - i == 5 ? s[i + 4] : 0;
                        if (horizontal) {
                            curve(s[i], 0, s[i + 1], s[i + 2], last, s[i + 3]);
                        } else {
                            curve(0, s[i], s[i + 1], s[i + 2], s[i + 3], last);
                        }
                    }
                }
                default -> throw broken();
            }
        }

        /** Operators of two bytes: flat curves, and arithmetic. */
        private void two(int b) {
            double[] s = stack;
            switch (b) {
                case 34 -> {
                    need(7);
                    needOpen();
                    curve(s[0], 0, s[1], s[2], s[3], 0);
                    curve(s[4], 0, s[5], -s[2], s[6], 0);
                    n = 0;
                }
                case 35 -> {
                    need(12);
                    needOpen();
                    curve(s[0], s[1], s[2], s[3], s[4], s[5]);
                    curve(s[6], s[7], s[8], s[9], s[10], s[11]);
                    n = 0;
                }
                case 36 -> {
                    need(9);
                    needOpen();
                    curve(s[0], s[1], s[2], s[3], s[4], 0);
                    curve(s[5], 0, s[6], s[7], s[8], -(s[1] + s[3] + s[7]));
                    n = 0;
                }
                case 37 -> {
                    need(11);
                    needOpen();
                    double dx = s[0] + s[2] + s[4] + s[6] + s[8];
                    double dy = s[1] + s[3] + s[5] + s[7] + s[9];
                    boolean flat = Math.abs(dx) > Math.abs(dy);
                    curve(s[0], s[1], s[2], s[3], s[4], s[5]);
                    curve(s[6], s[7], s[8], s[9], flat ? s[10] : -dx, flat ? -dy : s[10]);
                    n = 0;
                }
                case 9 -> push(Math.abs(pop()));
                case 10 -> push(pop() + pop());
                case 11 -> push(-pop() + pop());
                case 12 -> {
                    double divisor = pop();
                    push(pop() / divisor);
                }
                case 14 -> push(-pop());
                case 18 -> pop();
                case 20 -> {
                    int slot = slot();
                    store[slot] = pop();
                }
                case 21 -> push(store[slot()]);
                case 24 -> push(pop() * pop());
                case 26 -> push(Math.sqrt(pop()));
                case 27 -> {
                    double v = pop();
                    push(v);
                    push(v);
                }
                case 28 -> {
                    double b2 = pop();
                    double a = pop();
                    push(b2);
                    push(a);
                }
                default -> throw broken();
            }
        }

        private int slot() {
            int slot = (int) pop();
            if (slot < 0 || slot >= store.length) {
                throw broken();
            }
            return slot;
        }
    }
}
