package com.calpano.fontengine;

import com.calpano.fontengine.ScriptShaper.Composition;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the glyphs of characters. Letters with their marks are composed as far as the font has a glyph for that, and taken
 * apart where it has not.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Normalizer {

    /** More marks than that on one letter stay as they are. */
    private static final int MOST_MARKS = 32;

    private final ShapedRun run;
    private final Font font;
    private final List<Glyph> out = new ArrayList<>();

    private Normalizer(ShapedRun run) {
        this.run = run;
        font = run.font;
    }

    static void apply(ShapedRun run) {
        new Normalizer(run).apply();
    }

    private void apply() {
        Composition mode = run.shaper.composition();
        boolean keeps = mode != Composition.TAKEN_APART_FIRST;
        List<Glyph> in = run.line;
        boolean simple = true;
        for (int i = 0; i < in.size(); ) {
            int next = i + 1;
            while (next < in.size() && in.get(next).isMarkCharacter()) {
                next++;
            }
            if (next == i + 1) {
                character(in.get(i), keeps);
            } else {
                simple = false;
                letter(in, i, next, mode == Composition.NONE);
            }
            i = next;
        }
        run.line = out;
        if (!simple) {
            reorder();
        }
        for (int i = 1; i + 1 < out.size(); i++) {
            if (out.get(i).character == Unicode.GRAPHEME_JOINER
                    && (out.get(i + 1).order == 0 || out.get(i - 1).order <= out.get(i + 1).order)) {
                out.get(i).hidden = false;
            }
        }
        if (!simple && mode != Composition.NONE) {
            compose();
        }
    }

    private void character(Glyph g, boolean keeps) {
        g.id = font.glyph(g.character);
        if (g.id != 0 && keeps || takeApart(g, g.character, keeps)) {
            if (g.id != 0 && keeps) {
                out.add(g);
            }
            return;
        }
        if (g.id == 0) {
            int space = g.category == Unicode.SPACE ? Spaces.kind(g.character) : 0;
            if (space != 0 && font.glyph(' ') != 0) {
                g.space = space;
                g.id = font.glyph(' ');
            } else if (g.character == 0x2011) {
                g.id = font.glyph(0x2010);
            }
        }
        out.add(g);
    }

    /** Adds the parts of a character if the font has glyphs for them all; as few as possible, or as many. */
    private boolean takeApart(Glyph g, int c, boolean few) {
        int[] parts = run.shaper.decomposed(run, c);
        if (parts == null || parts[1] != 0 && font.glyph(parts[1]) == 0) {
            return false;
        }
        boolean first = font.glyph(parts[0]) != 0;
        if (!(first && few) && takeApart(g, parts[0], few)) {
            first = true;
        } else if (first) {
            add(g, parts[0]);
        }
        if (first && parts[1] != 0) {
            add(g, parts[1]);
        }
        return first;
    }

    private void add(Glyph from, int c) {
        Glyph g = from.copy();
        g.become(c);
        g.id = font.glyph(c);
        out.add(g);
    }

    private void letter(List<Glyph> in, int start, int end, boolean keeps) {
        boolean selected = false;
        for (int i = start; i < end; i++) {
            selected |= Unicode.isVariationSelector(in.get(i).character);
        }
        for (int i = start; i < end; i++) {
            Glyph g = in.get(i);
            if (!selected) {
                character(g, keeps);
                continue;
            }
            out.add(g);
            boolean variant = i + 1 < end && Unicode.isVariationSelector(in.get(i + 1).character);
            g.id = variant ? font.glyph(g.character, in.get(i + 1).character) : 0;
            if (g.id != 0) {
                i++;
                Glyph.merge(in, i - 1, i + 1);
            } else {
                g.id = font.glyph(g.character);
            }
            while (variant && i + 1 < end && Unicode.isVariationSelector(in.get(i + 1).character)) {
                Glyph more = in.get(++i);
                more.id = font.glyph(more.character);
                out.add(more);
            }
        }
    }

    private void reorder() {
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).order == 0) {
                continue;
            }
            int end = i + 1;
            while (end < out.size() && out.get(end).order != 0) {
                end++;
            }
            if (end - i <= MOST_MARKS) {
                for (int k = i + 1; k < end; k++) {
                    int to = k;
                    while (to > i && out.get(to - 1).order > out.get(k).order) {
                        to--;
                    }
                    if (to != k) {
                        Glyph.merge(out, to, k + 1);
                        Glyph.move(out, k, to);
                    }
                }
                run.shaper.reorderMarks(run, i, end);
            }
            i = end;
        }
    }

    private void compose() {
        List<Glyph> in = new ArrayList<>(out);
        out.clear();
        int starter = 0;
        for (Glyph g : in) {
            Glyph last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && g.isMarkCharacter() && (starter == out.size() - 1 || last.order < g.order)) {
                Glyph base = out.get(starter);
                int composed = run.shaper.composed(run, base.character, g.character);
                int id = composed == 0 ? 0 : font.glyph(composed);
                if (id != 0) {
                    out.add(g);
                    Glyph.merge(out, starter, out.size());
                    out.remove(out.size() - 1);
                    base.become(composed);
                    base.id = id;
                    continue;
                }
            }
            out.add(g);
            if (g.order == 0) {
                starter = out.size() - 1;
            }
        }
    }
}
