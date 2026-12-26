package com.calpano.fontengine;

import java.util.List;
import java.util.Map;

/**
 * Replaces glyphs by others, such as ligatures: the table {@code GSUB}.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Gsub extends Rules {

    private int ligatures;
    private int random = 1;

    Gsub(Layout layout, Gdef gdef) {
        super(layout, gdef);
    }

    @Override
    boolean isBackwards(int type) {
        return type == 8;
    }

    @Override
    boolean positions() {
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
        int covered = Coverage.index(in.ref16(2), here());
        if (covered < 0) {
            return false;
        }
        if (isTrial()) {
            return isTrialOfOne();
        }
        Glyph g = line.get(at);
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
        int covered = Coverage.index(in.ref16(2), here());
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        if (isTrial()) {
            return isTrialOfOne();
        }
        Glyph g = line.get(at);
        Bytes sequence = in.from(in.u16(6 + 2 * covered));
        int n = sequence.u16(0);
        if (n == 0) {
            Glyph.remove(line, at);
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

    private boolean alternate(Bytes in) {
        int covered = Coverage.index(in.ref16(2), here());
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        if (isTrial()) {
            return isTrialOfOne();
        }
        Glyph g = line.get(at);
        Bytes set = in.from(in.u16(6 + 2 * covered));
        int value = (g.mask & step.mask) >> Integer.numberOfTrailingZeros(step.mask);
        if (step.random && value == 255 && set.u16(0) > 0) {
            value = random() % set.u16(0) + 1;
        }
        if (value < 1 || value > set.u16(0)) {
            return false;
        }
        replace(g, set.u16(2 * value), g.kind);
        at++;
        return true;
    }

    /** The next number of the same row as in HarfBuzz: multiplied within 32 bits, and what remains of a division by 2^31 - 1. */
    private int random() {
        int product = random * 48271;
        int rest = product & Integer.MAX_VALUE;
        if (product < 0) {
            rest = rest == Integer.MAX_VALUE ? 1 : rest + 1;
        }
        random = rest == Integer.MAX_VALUE ? 0 : rest;
        return random;
    }

    private boolean ligature(Bytes in) {
        int covered = Coverage.index(in.ref16(2), here());
        if (covered < 0 || covered >= in.u16(4)) {
            return false;
        }
        Bytes set = in.from(in.u16(6 + 2 * covered));
        int n = set.u16(0);
        for (int i = 0; i < n; i++) {
            Bytes ligature = set.from(set.u16(2 + 2 * i));
            int count = ligature.u16(2);
            if (count == 1 && !isTrial()) {
                replace(line.get(at), ligature.u16(0), line.get(at).kind);
                at++;
                return true;
            }
            if (matches(count, k -> {
                int wanted = ligature.u16(2 + 2 * k);
                return g -> g == wanted;
            })) {
                if (isTrial()) {
                    return true;
                }
                join(count, ligature.u16(0));
                return true;
            }
        }
        return false;
    }

    /** Makes ligatures that are not from the font's own rules: by the first glyph, all glyphs and at the end the ligature. */
    void join(List<Glyph> glyphs, Map<Integer, List<int[]>> ligatures, boolean passesMarks, int mask) {
        line = glyphs;
        lookup = new Layout.Lookup(4, passesMarks ? Glyph.MARK : 0, -1, List.of(), 6);
        step = new Plan.Step(0, mask, 0);
        for (at = 0; at < line.size(); at++) {
            Glyph first = line.get(at);
            List<int[]> all = (first.mask & mask) == 0 || !counts(first, lookup.flags()) ? null : ligatures.get(first.id);
            for (int i = 0; all != null && i < all.size(); i++) {
                int[] ligature = all.get(i);
                if (matches(ligature.length - 1, k -> g -> g == ligature[k])) {
                    join(ligature.length - 1, ligature[ligature.length - 1]);
                    at--;
                    break;
                }
            }
        }
    }

    /** One glyph for those matched. Marks between them stay, and remember on which part they were. */
    private void join(int count, int id) {
        Glyph first = line.get(at);
        boolean marks = true;
        int total = 0;
        for (int i = 0; i < count; i++) {
            Glyph g = line.get(matched[i]);
            marks &= g.isMark();
            total += i == 0 ? g.parts() : g.partsInLigature();
        }
        boolean onBase = first.kind == Glyph.BASE;
        for (int i = 1; i < count; i++) {
            onBase &= line.get(matched[i]).isMark();
        }
        Glyph.merge(line, at, matchEnd);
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
        first.ligated = true;
        first.multiplied = false;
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
            lastParts = gone.partsInLigature();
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

    private boolean backwards(Bytes in) {
        int covered = Coverage.index(in.ref16(2), here());
        if (covered < 0) {
            return false;
        }
        if (isTrial()) {
            return isTrialOfOne();
        }
        Glyph g = line.get(at);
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
