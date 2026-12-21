package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Path;

import java.util.HashMap;
import java.util.Map;

/** PostScript outlines: the table {@code CFF}, whose glyphs are little programs, called charstrings. */
final class Cff implements Outlines {

    private static final int CHAR_STRINGS = 17;
    private static final int PRIVATE = 18;
    private static final int LOCAL_SUBRS = 19;
    private static final int FONT_MATRIX = 1207;
    private static final int FD_ARRAY = 1236;
    private static final int FD_SELECT = 1237;

    private final Bytes cff;
    private final Index glyphs;
    private final Index global;
    private final Bytes select;
    private final Index[] local;

    Cff(Bytes cff) {
        this.cff = cff;
        Index names = new Index(cff, cff.u8(2));
        Index tops = new Index(cff, names.end);
        Index strings = new Index(cff, tops.end);
        global = new Index(cff, strings.end);
        Map<Integer, double[]> top = dict(tops.get(0));
        glyphs = new Index(cff, offset(top, CHAR_STRINGS));
        double[] matrix = top.get(FONT_MATRIX);
        if (matrix != null && (matrix.length != 6 || matrix[1] != 0 || matrix[2] != 0 || matrix[4] != 0 || matrix[5] != 0)) {
            throw new IllegalArgumentException("font has a skewed matrix in its table 'CFF ', which is not supported");
        }
        if (top.containsKey(FD_ARRAY)) {
            Index fonts = new Index(cff, offset(top, FD_ARRAY));
            local = new Index[fonts.count];
            for (int i = 0; i < local.length; i++) {
                local[i] = subrs(dict(fonts.get(i)));
            }
            select = cff.from(offset(top, FD_SELECT));
        } else {
            local = new Index[]{subrs(top)};
            select = null;
        }
    }

    private static int offset(Map<Integer, double[]> dict, int key) {
        double[] value = dict.get(key);
        if (value == null || value.length == 0) {
            throw new IllegalArgumentException("table 'CFF ' is not complete");
        }
        return (int) value[0];
    }

    private Index subrs(Map<Integer, double[]> dict) {
        double[] range = dict.get(PRIVATE);
        if (range == null || range.length < 2) {
            return null;
        }
        double[] subrs = dict(cff.part((int) range[1], (int) range[0])).get(LOCAL_SUBRS);
        return subrs == null || subrs.length == 0 ? null : new Index(cff, (int) range[1] + (int) subrs[0]);
    }

    /** Pieces of different size, one after the other. */
    private static final class Index {
        private final Bytes in;
        private final int at;
        private final int size;
        final int count;
        final int end;

        Index(Bytes in, int at) {
            this.in = in;
            this.at = at;
            count = in.u16(at);
            size = count == 0 ? 0 : in.u8(at + 2);
            end = count == 0 ? at + 2 : base() + offset(count);
        }

        private int base() {
            return at + 2 + size * (count + 1);
        }

        private int offset(int i) {
            return in.unsigned(at + 3 + size * i, size);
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
        double[] stack = new double[64];
        int n = 0;
        int at = 0;
        while (at < in.length()) {
            int b = in.u8(at++);
            if (b <= 21) {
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

    private Index subrsOf(int glyph) {
        int font = 0;
        if (select != null) {
            if (select.u8(0) == 0) {
                font = select.u8(1 + glyph);
            } else {
                int ranges = select.u16(1);
                for (int i = 0; i < ranges && select.u16(3 + 3 * i) <= glyph; i++) {
                    font = select.u8(5 + 3 * i);
                }
            }
        }
        return font < local.length ? local[font] : null;
    }

    @Override
    public Path outline(int glyph) {
        Path path = new Path();
        Program program = new Program(path, subrsOf(glyph));
        program.run(glyphs.get(glyph), 0);
        program.close();
        return path;
    }

    @Override
    public double advance(int glyph) {
        return Double.NaN;
    }

    /** Runs a charstring of type 2. */
    private final class Program {
        private final Path path;
        private final Index subrs;
        private final double[] stack = new double[64];
        private final double[] store = new double[32];
        private int n;
        private double x;
        private double y;
        private int hints;
        private boolean open;
        private boolean widthSeen;

        Program(Path path, Index subrs) {
            this.path = path;
            this.subrs = subrs;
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
                        if (run(index.get((int) pop() + bias), depth + 1)) {
                            return true;
                        }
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
