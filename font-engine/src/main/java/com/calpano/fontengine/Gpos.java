package com.calpano.fontengine;

/**
 * Moves glyphs, such as marks onto their letters, and letters closer together: the table {@code GPOS}.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Gpos extends Rules {

    private static final int RIGHT_TO_LEFT = 1;

    private final boolean leftwards;
    private final boolean down;

    /** @param way which way the text goes */
    Gpos(Layout layout, Gdef gdef, ShapedRun.Way way) {
        super(layout, gdef);
        leftwards = way == ShapedRun.Way.LEFT;
        down = way == ShapedRun.Way.DOWN;
    }

    @Override
    boolean isBackwards(int type) {
        return false;
    }

    @Override
    boolean positions() {
        return true;
    }

    @Override
    boolean apply(int type, Bytes in) {
        return switch (type) {
            case 1 -> single(in);
            case 2 -> pair(in);
            case 3 -> cursive(in);
            case 4 -> markToBase(in);
            case 5 -> markToLigature(in);
            case 6 -> markToMark(in);
            case 7 -> contextual(in, false);
            case 8 -> contextual(in, true);
            default -> false;
        };
    }

    /** How many bytes a record of these values has. */
    private static int size(int format) {
        int size = 0;
        for (int bit = 1; bit < 0x100; bit <<= 1) {
            size += (format & bit) != 0 ? 2 : 0;
        }
        return size;
    }

    /** Shift, and advance along the line: in vertical text, that is down. */
    private void move(Glyph g, Bytes base, int record, int format) {
        int[] values = new int[8];
        for (int i = 0, field = record; i < 8; i++) {
            if ((format & 1 << i) != 0) {
                values[i] = i < 4 ? base.i16(field) : base.u16(field);
                field += 2;
            }
        }
        g.dx += values[0] + Variations.round(gdef.delta(base, values[4]));
        g.dy += values[1] + Variations.round(gdef.delta(base, values[5]));
        g.advance += down ? -values[3] - Variations.round(gdef.delta(base, values[7]))
                : values[2] + Variations.round(gdef.delta(base, values[6]));
    }

    private boolean single(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        if (covered < 0) {
            return false;
        }
        int format = in.u16(4);
        if (in.u16(0) == 1) {
            move(g, in, 6, format);
        } else if (covered < in.u16(6)) {
            move(g, in, 8 + covered * size(format), format);
        } else {
            return false;
        }
        at++;
        return true;
    }

    private boolean pair(Bytes in) {
        Glyph first = line.get(at);
        int covered = Coverage.index(in.ref16(2), first.id);
        int other = covered < 0 ? -1 : next(at, 1, null, false);
        if (other < 0) {
            return false;
        }
        Glyph second = line.get(other);
        int format1 = in.u16(4);
        int format2 = in.u16(6);
        int size1 = size(format1);
        int size = size1 + size(format2);
        Bytes base = in;
        int record = -1;
        if (in.u16(0) == 1) {
            if (covered >= in.u16(8)) {
                return false;
            }
            base = in.from(in.u16(10 + 2 * covered));
            int low = 0;
            int high = base.u16(0);
            while (low < high && record < 0) {
                int mid = low + high >> 1;
                int entry = 2 + mid * (2 + size);
                int id = base.u16(entry);
                if (id == second.id) {
                    record = entry + 2;
                } else if (id < second.id) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
        } else {
            int class1 = Coverage.classOf(in.ref16(8), first.id);
            int class2 = Coverage.classOf(in.ref16(10), second.id);
            if (class1 < in.u16(12) && class2 < in.u16(14)) {
                record = 16 + size * (class1 * in.u16(14) + class2);
            }
        }
        if (record < 0) {
            return false;
        }
        move(first, base, record, format1);
        move(second, base, record + size1, format2);
        at = format2 == 0 ? other : other + 1;
        return true;
    }

    private double anchorX(Bytes anchor) {
        return anchor.i16(2) + (anchor.u16(0) == 3 ? gdef.delta(anchor, anchor.u16(6)) : 0);
    }

    private double anchorY(Bytes anchor) {
        return anchor.i16(4) + (anchor.u16(0) == 3 ? gdef.delta(anchor, anchor.u16(8)) : 0);
    }

    private boolean cursive(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        Bytes entry = covered < 0 || covered >= in.u16(4) ? null : in.ref16(6 + 4 * covered);
        int before = entry == null ? -1 : next(at, -1, null, false);
        if (before < 0) {
            return false;
        }
        Glyph previous = line.get(before);
        int coveredBefore = Coverage.index(in.ref16(2), previous.id);
        Bytes exit = coveredBefore < 0 || coveredBefore >= in.u16(4) ? null : in.ref16(8 + 4 * coveredBefore);
        if (exit == null) {
            return false;
        }
        double cut = down ? Variations.round(anchorY(entry)) + g.dy
                : Variations.round(anchorX(leftwards ? exit : entry)) + (leftwards ? previous : g).dx;
        if (down) {
            previous.advance = Variations.round(anchorY(exit)) + previous.dy;
            g.advance -= cut;
            g.dy -= cut;
        } else if (leftwards) {
            previous.advance -= cut;
            previous.dx -= cut;
            g.advance = Variations.round(anchorX(entry)) + g.dx;
        } else {
            previous.advance = Variations.round(anchorX(exit)) + previous.dx;
            g.advance -= cut;
            g.dx -= cut;
        }
        double away = Variations.round(down ? anchorX(entry) - anchorX(exit) : anchorY(entry) - anchorY(exit));
        if ((lookup.flags() & RIGHT_TO_LEFT) != 0) {
            hang(before, at, away);
        } else {
            hang(at, before, -away);
        }
        at++;
        return true;
    }

    /** @param away how far the child is from the parent, across the line */
    private void hang(int child, int parent, double away) {
        turn(child, parent);
        Glyph g = line.get(child);
        g.cursive = true;
        g.parent = parent - child;
        across(g, away);
        if (line.get(parent).parent == child - parent) {
            line.get(parent).parent = 0;
            across(line.get(parent), 0);
        }
    }

    private void across(Glyph g, double away) {
        if (down) {
            g.dx = away;
        } else {
            g.dy = away;
        }
    }

    private double across(Glyph g) {
        return down ? g.dx : g.dy;
    }

    /** If a glyph hangs on another already, that and those it hangs on now hang on it, up to the new parent. */
    private void turn(int i, int parent) {
        Glyph g = line.get(i);
        int distance = g.parent;
        if (distance == 0 || !g.cursive) {
            return;
        }
        g.parent = 0;
        int j = i + distance;
        if (j == parent) {
            return;
        }
        turn(j, parent);
        Glyph other = line.get(j);
        across(other, -across(g));
        other.parent = -distance;
        other.cursive = true;
    }

    /** Puts the mark's anchor on that of the glyph it belongs to, which has one for each class of marks. */
    private boolean attach(Bytes in, int markIndex, Bytes anchors, int row, int parent) {
        Bytes marks = in.from(in.u16(8));
        if (markIndex >= marks.u16(0) || row >= anchors.u16(0)) {
            return false;
        }
        int kind = marks.u16(2 + 4 * markIndex);
        int kinds = in.u16(6);
        Bytes own = marks.from(marks.u16(4 + 4 * markIndex));
        Bytes anchor = kind >= kinds ? null : anchors.ref16(2 + 2 * (row * kinds + kind));
        if (anchor == null) {
            return false;
        }
        Glyph mark = line.get(at);
        mark.dx = Variations.round(anchorX(anchor) - anchorX(own)) + (down ? height(parent) : 0);
        mark.dy = Variations.round(anchorY(anchor) - anchorY(own)) + (down ? 0 : height(parent));
        mark.parent = parent - at;
        mark.cursive = false;
        at++;
        return true;
    }

    /** How far up a glyph is by now, with those it hangs on; or in vertical text, how far to the right. */
    private double height(int i) {
        Glyph g = line.get(i);
        double height = across(g);
        for (int k = i, steps = 0; g.parent != 0 && g.cursive && steps < line.size(); steps++) {
            k += g.parent;
            g = line.get(k);
            height += across(g);
        }
        return height;
    }

    /** The nearest glyph before that is no mark, or -1. */
    private int baseBefore(Bytes bases, boolean onLigature) {
        for (int i = at - 1; i >= 0; i--) {
            Glyph g = line.get(i);
            if (g.isMark() || passes(g, false)) {
                continue;
            }
            boolean starts = onLigature ? !g.multiplied || g.component == 0 : startsSequence(i);
            if (!starts && Coverage.index(bases, g.id) < 0) {
                continue;
            }
            return i;
        }
        return -1;
    }

    /** Of glyphs made from one, a mark goes on the first; other glyphs always count as such. */
    private boolean startsSequence(int i) {
        Glyph g = line.get(i);
        if (!g.multiplied || g.component == 0 || i == 0) {
            return true;
        }
        Glyph before = line.get(i - 1);
        return before.isMark() || !before.multiplied || before.ligature != g.ligature || before.component + 1 != g.component;
    }

    private boolean markToBase(Bytes in) {
        int mark = Coverage.index(in.ref16(2), line.get(at).id);
        Bytes bases = in.ref16(4);
        int base = mark < 0 ? -1 : baseBefore(bases, false);
        int row = base < 0 ? -1 : Coverage.index(bases, line.get(base).id);
        return row >= 0 && attach(in, mark, in.from(in.u16(10)), row, base);
    }

    private boolean markToLigature(Bytes in) {
        Glyph g = line.get(at);
        int mark = Coverage.index(in.ref16(2), g.id);
        int base = mark < 0 ? -1 : baseBefore(in.ref16(4), true);
        int row = base < 0 ? -1 : Coverage.index(in.ref16(4), line.get(base).id);
        if (row < 0) {
            return false;
        }
        Bytes ligatures = in.from(in.u16(10));
        if (row >= ligatures.u16(0)) {
            return false;
        }
        Bytes parts = ligatures.from(ligatures.u16(2 + 2 * row));
        int n = parts.u16(0);
        if (n == 0) {
            return false;
        }
        int number = line.get(base).ligature;
        boolean known = number != 0 && number == g.ligature && g.component > 0;
        return attach(in, mark, parts, known ? Math.min(n, g.component) - 1 : n - 1, base);
    }

    private boolean markToMark(Bytes in) {
        Glyph g = line.get(at);
        int mark = Coverage.index(in.ref16(2), g.id);
        if (mark < 0) {
            return false;
        }
        int before = at - 1;
        while (before >= 0 && (!counts(line.get(before), lookup.flags() & ~0xE) || passes(line.get(before), false))) {
            before--;
        }
        if (before < 0 || !line.get(before).isMark()) {
            return false;
        }
        Glyph other = line.get(before);
        boolean together = g.ligature == other.ligature
                ? g.ligature == 0 || g.component == other.component
                : g.ligature > 0 && g.component == 0 || other.ligature > 0 && other.component == 0;
        int row = together ? Coverage.index(in.ref16(4), other.id) : -1;
        return row >= 0 && attach(in, mark, in.from(in.u16(10)), row, before);
    }
}
