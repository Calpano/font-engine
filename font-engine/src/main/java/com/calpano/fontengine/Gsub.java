package com.calpano.fontengine;

import java.util.List;

/**
 * Replaces glyphs by others, such as ligatures: the table {@code GSUB}.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Gsub extends Rules {

    private int ligatures;

    Gsub(Layout layout, Gdef gdef) {
        super(layout, gdef);
    }

    @Override
    boolean isBackwards(int type) {
        return type == 8;
    }

    @Override
    boolean passesNonJoiner() {
        return false;
    }

    @Override
    boolean apply(int type, Bytes in) {
        return switch (type) {
            case 1 -> single(in);
            case 2 -> multiple(in);
            case 3 -> alternate(in);
            case 4 -> ligature(in);
            case 5 -> contextual(in, false);
            case 6 -> contextual(in, true);
            case 8 -> backwards(in);
            default -> false;
        };
    }

    private void replace(Glyph g, int id, int guess) {
        g.id = id;
        g.substituted = true;
        gdef.classify(g, guess);
    }

    private boolean single(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        if (covered < 0) {
            return false;
        }
        if (in.u16(0) == 1) {
            replace(g, g.id + in.u16(4) & 0xFFFF, g.kind);
        } else if (covered < in.u16(4)) {
            replace(g, in.u16(6 + 2 * covered), g.kind);
        } else {
            return false;
        }
        at++;
        return true;
    }

    private boolean multiple(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        Bytes sequence = in.from(in.u16(6 + 2 * covered));
        int n = sequence.u16(0);
        if (n == 0) {
            remove(at);
            return true;
        }
        if (n == 1) {
            replace(g, sequence.u16(2), g.kind);
            at++;
            return true;
        }
        int guess = g.kind == Glyph.LIGATURE ? Glyph.BASE : g.kind;
        int own = g.ligature;
        line.remove(at);
        for (int i = 0; i < n; i++) {
            Glyph part = g.copy();
            if (own == 0) {
                part.component = i;
            }
            part.multiplied = true;
            replace(part, sequence.u16(2 + 2 * i), guess);
            line.add(at++, part);
        }
        return true;
    }

    /** Its cluster goes to a neighbour, unless that has it already. */
    private void remove(int i) {
        int cluster = line.get(i).cluster;
        boolean shared = i + 1 < line.size() && line.get(i + 1).cluster == cluster
                || i > 0 && line.get(i - 1).cluster == cluster;
        if (!shared) {
            if (i > 0) {
                int old = line.get(i - 1).cluster;
                for (int k = i - 1; cluster < old && k >= 0 && line.get(k).cluster == old; k--) {
                    line.get(k).cluster = cluster;
                }
            } else if (i + 1 < line.size()) {
                merge(line, i, i + 2);
            }
        }
        line.remove(i);
    }

    private boolean alternate(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        Bytes set = in.from(in.u16(6 + 2 * covered));
        if (value < 1 || value > set.u16(0)) {
            return false;
        }
        replace(g, set.u16(2 * value), g.kind);
        at++;
        return true;
    }

    private boolean ligature(Bytes in) {
        int covered = Coverage.index(in.ref16(2), line.get(at).id);
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        Bytes set = in.from(in.u16(6 + 2 * covered));
        int n = set.u16(0);
        for (int i = 0; i < n; i++) {
            Bytes ligature = set.from(set.u16(2 + 2 * i));
            int count = ligature.u16(2);
            if (count == 1) {
                replace(line.get(at), ligature.u16(0), line.get(at).kind);
                at++;
                return true;
            }
            if (matches(count, k -> {
                int wanted = ligature.u16(2 + 2 * k);
                return g -> g == wanted;
            })) {
                join(count, ligature.u16(0));
                return true;
            }
        }
        return false;
    }

    /** One glyph for those matched. Marks between them stay, and remember on which part they were. */
    private void join(int count, int id) {
        Glyph first = line.get(at);
        boolean marks = true;
        int total = 0;
        for (int i = 0; i < count; i++) {
            Glyph g = line.get(matched[i]);
            marks &= g.isMark();
            total += g.parts();
        }
        boolean onBase = first.kind == Glyph.BASE;
        for (int i = 1; i < count; i++) {
            onBase &= line.get(matched[i]).isMark();
        }
        merge(line, at, matchEnd);
        boolean real = !marks && !onBase;
        int number = real ? ++ligatures : 0;
        int last = first.ligature;
        int lastParts = first.parts();
        int soFar = lastParts;
        if (real) {
            first.ligature = number;
            first.component = 0;
            first.components = total;
        }
        replace(first, id, real ? Glyph.LIGATURE : first.kind);
        if (real && first.kind != Glyph.LIGATURE) {
            first.components = 1;
        }
        int here = at + 1;
        int removed = 0;
        for (int i = 1; i < count; i++) {
            for (; here < matched[i] - removed; here++) {
                if (real) {
                    hang(line.get(here), number, soFar, lastParts);
                }
            }
            Glyph gone = line.remove(here);
            removed++;
            last = gone.ligature;
            lastParts = gone.parts();
            soFar += lastParts;
        }
        if (!marks && last != 0) {
            for (int i = here; i < line.size() && line.get(i).ligature == last && line.get(i).component != 0; i++) {
                hang(line.get(i), number, soFar, lastParts);
            }
        }
        at = here;
    }

    private static void hang(Glyph mark, int number, int soFar, int lastParts) {
        int component = mark.component == 0 ? lastParts : mark.component;
        mark.component = soFar - lastParts + Math.min(component, lastParts);
        mark.ligature = number;
    }

    /** Gives all from {@code from} up to before {@code to} the first cluster, and all that share one with them. */
    static void merge(List<Glyph> line, int from, int to) {
        int cluster = line.get(from).cluster;
        for (int i = from; i < to; i++) {
            cluster = Math.min(cluster, line.get(i).cluster);
        }
        int end = to;
        while (end < line.size() && line.get(end - 1).cluster == line.get(end).cluster) {
            end++;
        }
        int start = from;
        while (start > 0 && line.get(start - 1).cluster == line.get(start).cluster) {
            start--;
        }
        for (int i = start; i < end; i++) {
            line.get(i).cluster = cluster;
        }
    }

    private boolean backwards(Bytes in) {
        Glyph g = line.get(at);
        int covered = Coverage.index(in.ref16(2), g.id);
        if (covered < 0) {
            return false;
        }
        int back = in.u16(4);
        int ahead = in.u16(6 + 2 * back);
        int list = 8 + 2 * back + 2 * ahead;
        if (covered >= in.u16(list) || !surrounded(in, back, 6, ahead, 8 + 2 * back)) {
            return false;
        }
        replace(g, in.u16(list + 2 + 2 * covered), g.kind);
        return true;
    }
}
