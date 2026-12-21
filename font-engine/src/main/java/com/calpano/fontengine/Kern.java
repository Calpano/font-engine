package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/**
 * Moves glyphs by the old table {@code kern}, which both Microsoft and Apple have, or by Apple's {@code kerx}: pairs of
 * glyphs or of classes of glyphs, and walks over the line that can also put marks on letters.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Kern {

    private static final int PAIRS = 0;
    private static final int WALK = 1;
    private static final int CLASSES = 2;
    private static final int SMALL_CLASSES = 3;
    private static final int ATTACH = 4;
    private static final int LARGE_CLASSES = 6;
    /** Puts a glyph back on the baseline. */
    private static final int BACK = -0x8000;

    private Kern() {
    }

    /**
     * One of its tables.
     *
     * @param in        where it starts
     * @param header    how long its header is
     * @param wide      whether it is one of {@code kerx}
     * @param cross     whether it moves glyphs across the line, not along it
     * @param backwards whether it goes from the last glyph to the first
     * @param varying   whether it is only for some places on the axes, in a way that no program supports
     * @param tuples    more than 0 if its values are places of values for variable fonts, of which the first is the usual one
     */
    record Part(Bytes in, int header, boolean wide, int format, boolean vertical, boolean cross, boolean backwards, boolean varying,
                int tuples) {

        /** Whether it is only pairs, along a horizontal line: so another font can say the same. */
        boolean isPlain() {
            return !wide && !vertical && !cross && (format == PAIRS || format == CLASSES || format == SMALL_CLASSES);
        }

        private int offset(int i) {
            return wide ? in.u32(header + 4 * i) : in.u16(header + 2 * i);
        }

        /** How many pairs it has, if it has these. */
        int pairs() {
            return format == PAIRS ? offset(0) : 0;
        }

        /** Where the pair with this index is. */
        int pair(int i) {
            return header + (wide ? 16 : 8) + 6 * i;
        }

        /** How far apart two glyphs are moved. */
        int kern(int left, int right, int glyphCount) {
            return switch (format) {
                case PAIRS -> varied(search(left, right), in);
                case CLASSES -> classes(left, right, glyphCount);
                case SMALL_CLASSES -> smallClasses(left, right);
                case LARGE_CLASSES -> wide ? largeClasses(left, right, glyphCount) : 0;
                default -> 0;
            };
        }

        private int varied(int value, Bytes base) {
            return tuples == 0 ? value : value < 0 || value + 2 * tuples > base.length() ? 0 : base.i16(value);
        }

        private int search(int left, int right) {
            int low = 0;
            int high = pairs();
            while (low < high) {
                int mid = low + high >> 1;
                int l = in.u16(pair(mid));
                int r = in.u16(pair(mid) + 2);
                if (l == left && r == right) {
                    return in.i16(pair(mid) + 4);
                }
                if (l < left || l == left && r < right) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
            return 0;
        }

        private int classes(int left, int right, int glyphCount) {
            int a = classOf(left, offset(1), glyphCount);
            int b = classOf(right, offset(2), glyphCount);
            int at = wide ? offset(3) + 2 * (a + b) : a + b;
            return a < 0 || b < 0 || at < offset(3) || at + 2 > in.length() ? 0 : varied(in.i16(at), in);
        }

        private int classOf(int glyph, int at, int glyphCount) {
            if (wide) {
                return AppleLookup.value(in.from(at), glyph, 2, glyphCount, -1);
            }
            int i = glyph - in.u16(at);
            return i < 0 || i >= in.u16(at + 2) ? -1 : in.u16(at + 4 + 2 * i);
        }

        private int smallClasses(int left, int right) {
            int glyphs = in.u16(header);
            int values = in.u8(header + 2);
            int lefts = in.u8(header + 3);
            int rights = in.u8(header + 4);
            int start = header + 6 + 2 * values;
            if (left >= glyphs || right >= glyphs || in.u8(start + left) >= lefts || in.u8(start + glyphs + right) >= rights) {
                return 0;
            }
            int which = in.u8(start + 2 * glyphs + in.u8(start + left) * rights + in.u8(start + glyphs + right));
            return which < values ? in.i16(header + 6 + 2 * which) : 0;
        }

        private int largeClasses(int left, int right, int glyphCount) {
            int size = (in.u32(header) & 1) != 0 ? 4 : 2;
            Bytes rows = in.from(in.u32(header + 8));
            Bytes columns = in.from(in.u32(header + 12));
            if (!AppleLookup.has(rows, left, glyphCount) || !AppleLookup.has(columns, right, glyphCount)) {
                return 0;
            }
            int at = in.u32(header + 16) + size * (AppleLookup.value(rows, left, size, glyphCount, 0)
                    + AppleLookup.value(columns, right, size, glyphCount, 0));
            if (at < 0 || at + size > in.length()) {
                return 0;
            }
            int value = size == 4 ? in.i32(at) : in.i16(at);
            return tuples == 0 ? value : varied(value, in.from(in.u32(header + 20)));
        }

        /** Whether it may do something with this glyph. */
        private boolean concerns(int glyph, int glyphCount) {
            if (format == PAIRS) {
                for (int i = 0; i < pairs(); i++) {
                    if (in.u16(pair(i)) == glyph) {
                        return true;
                    }
                }
                return false;
            }
            return format == CLASSES ? classOf(glyph, offset(1), glyphCount) >= 0
                    : format == LARGE_CLASSES && wide ? AppleLookup.has(in.from(in.u32(header + 8)), glyph, glyphCount) : format == SMALL_CLASSES;
        }
    }

    /** Null if there is none, or it says nothing. The length of the last one does not count, as large ones have it wrong. */
    static List<Part> parts(Bytes table, boolean wide) {
        if (table == null || (wide ? table.u16(0) : table.i32(0)) == 0) {
            return null;
        }
        List<Part> parts = new ArrayList<>();
        boolean apple = wide || table.u16(0) == 1;
        int n = apple ? table.u32(4) : table.u16(0) == 0 ? table.u16(2) : 0;
        int at = apple ? 8 : 4;
        for (int i = 0; i < n; i++) {
            int size = apple ? table.u32(at) : table.u16(at + 2);
            Bytes in = i == n - 1 ? table.from(at) : table.part(at, size);
            int flags = wide ? in.u8(4) : in.u8(apple ? 4 : 5);
            if (wide) {
                parts.add(new Part(in, 12, true, in.u8(7), (flags & 0x80) != 0, (flags & 0x40) != 0, (flags & 0x10) != 0, false, in.u32(8)));
            } else if (apple) {
                parts.add(new Part(in, 8, false, in.u8(5), (flags & 0x80) != 0, (flags & 0x40) != 0, false, (flags & 0x20) != 0, 0));
            } else {
                parts.add(new Part(in, 6, false, in.u8(4), (flags & 1) == 0, (flags & 4) != 0, false, false, 0));
            }
            at += size;
        }
        return parts;
    }

    static boolean hasWalk(List<Part> parts) {
        for (Part part : parts) {
            if (part.format == WALK) {
                return true;
            }
        }
        return false;
    }

    static boolean hasCross(List<Part> parts) {
        for (Part part : parts) {
            if (part.cross) {
                return true;
            }
        }
        return false;
    }

    /**
     * Moves the glyphs of a line, which are in the order of the text.
     *
     * @param wanted whether kerning is on; marks are put on letters also without
     */
    static void apply(List<Part> parts, ShapedRun run, boolean wanted) {
        List<Glyph> line = run.line;
        boolean reversed = false;
        boolean chained = false;
        int glyphCount = run.font.glyphCount();
        for (Part part : parts) {
            if (part.varying || part.vertical != run.down) {
                continue;
            }
            boolean attaches = part.format == ATTACH && part.wide;
            StateMachine machine = part.format == WALK ? new Walk(part, run, wanted) : attaches ? new Attaching(part, run) : null;
            boolean concerned = false;
            for (int i = 0; machine == null && part.cross && i < line.size() && !concerned; i++) {
                concerned = part.concerns(line.get(i).id, glyphCount);
            }
            if (machine != null ? !machine.concerns() : part.cross && !concerned) {
                continue;
            }
            if (part.cross && !chained) {
                chained = true;
                for (Glyph g : line) {
                    g.cursive = true;
                    g.parent = run.leftwards ? 1 : -1;
                }
            }
            if (part.backwards != run.leftwards != reversed) {
                Glyph.reverse(line, 0, line.size());
                reversed = !reversed;
            }
            if (machine instanceof Attaching attaching) {
                attaching.reversed = reversed;
                attaching.run();
            } else if (machine != null && (wanted || part.cross)) {
                machine.run();
            } else if (machine == null && wanted && !part.backwards) {
                pairs(part, line, run.down, glyphCount);
            }
        }
        if (reversed) {
            Glyph.reverse(line, 0, line.size());
        }
    }

    private static void pairs(Part part, List<Glyph> line, boolean down, int glyphCount) {
        int first = 0;
        while (first < line.size()) {
            int second = first + 1;
            while (second < line.size() && (line.get(second).isMark() || line.get(second).isIgnorable())) {
                second++;
            }
            if (second >= line.size()) {
                return;
            }
            Glyph right = line.get(second);
            int kern = part.kern(line.get(first).id, right.id, glyphCount);
            if (kern != 0 && part.cross) {
                right.dx = down ? kern : right.dx;
                right.dy = down ? right.dy : kern;
            } else if (kern != 0) {
                int half = kern >> 1;
                line.get(first).advance += half;
                move(right, kern - half, down);
            }
            first = second;
        }
    }

    private static void move(Glyph g, int by, boolean down) {
        g.advance += by;
        g.dx += down ? 0 : by;
        g.dy += down ? by : 0;
    }

    /** Remembers glyphs, and moves the last ones of them. */
    private static final class Walk extends StateMachine {

        private final Part part;
        private final boolean down;
        private final boolean wanted;
        private final int[] stack = new int[8];
        private int size;

        Walk(Part part, ShapedRun run, boolean wanted) {
            super(part.in.from(part.header), part.wide, part.wide ? 2 : 0, run.font.glyphCount(), run.line);
            this.part = part;
            this.wanted = wanted;
            down = run.down;
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return wide ? in.u16(entry + 4) != 0xFFFF : (flags(entry) & 0x3FFF) != 0;
        }

        @Override
        void step(int entry) {
            if (wide && (flags(entry) & 0x2000) != 0) {
                size = 0;
            }
            if (starts(entry)) {
                if (size < stack.length) {
                    stack[size++] = at;
                } else {
                    size = 0;
                }
            }
            if (!acts(entry) || size == 0) {
                return;
            }
            int step = 2 * Math.max(1, part.tuples);
            int list = offset(4);
            int next = wide ? list + (in.u16(entry + 4) & ~1) : (flags(entry) & 0x3FFF);
            next -= wide ? 0 : (next - list) % 2;
            if (next < list || next + step * size > in.length()) {
                size = 0;
                return;
            }
            boolean last = false;
            while (!last && size > 0) {
                int i = stack[--size];
                int value = in.i16(next);
                next += step;
                if (i < line.size()) {
                    last = (value & 1) != 0;
                    kern(line.get(i), value & ~1);
                }
            }
        }

        private void kern(Glyph g, int by) {
            if (!part.cross) {
                if (wanted) {
                    move(g, by, down);
                }
                return;
            }
            boolean hangs = g.parent != 0 && by != BACK;
            g.parent = by == BACK ? 0 : g.parent;
            if (down) {
                g.dx = by == BACK ? 0 : g.dx + (hangs ? by : 0);
            } else {
                g.dy = by == BACK ? 0 : g.dy + (hangs ? by : 0);
            }
        }
    }

    /** Puts a glyph on one that was marked before, by points that belong together. */
    private static final class Attaching extends StateMachine {

        private final Font font;
        private final int kind;
        private final int actions;
        private boolean reversed;
        private int mark = -1;

        Attaching(Part part, ShapedRun run) {
            super(part.in.from(part.header), true, 2, run.font.glyphCount(), run.line);
            font = run.font;
            kind = in.i32(16) >>> 30;
            actions = in.i32(16) & 0xFFFFFF;
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return in.u16(entry + 4) != 0xFFFF;
        }

        @Override
        void step(int entry) {
            if (mark >= 0 && acts(entry) && at < line.size()) {
                int place = actions + (kind == 2 ? 8 : 4) * in.u16(entry + 4);
                if (kind == 0 || place + (kind == 2 ? 8 : 4) > in.length()) {
                    return;
                }
                Glyph g = line.get(at);
                if (kind == 1) {
                    int[] on = anchor(line.get(mark).id, in.u16(place));
                    int[] own = anchor(g.id, in.u16(place + 2));
                    g.dx = on[0] - own[0];
                    g.dy = on[1] - own[1];
                } else if (kind == 2) {
                    g.dx = in.i16(place) - in.i16(place + 4);
                    g.dy = in.i16(place + 2) - in.i16(place + 6);
                }
                g.cursive = false;
                g.parent = reversed ? at - mark : mark - at;
            }
            if (starts(entry) && at < line.size()) {
                mark = at;
            }
        }

        /** A point of a glyph, by the table {@code ankr}; the origin if it does not have it. */
        private int[] anchor(int glyph, int which) {
            Bytes ankr = font.table("ankr");
            int found = ankr == null || ankr.u16(0) != 0 || ankr.u32(4) == 0 ? -1
                    : AppleLookup.value(ankr.from(ankr.u32(4)), glyph, 2, glyphCount, -1);
            int at = found < 0 ? 0 : ankr.u32(8) + found;
            return found < 0 || which >= ankr.u32(at) ? new int[2]
                    : new int[]{ankr.i16(at + 4 + 4 * which), ankr.i16(at + 6 + 4 * which)};
        }
    }
}
