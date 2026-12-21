package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cuts a line into syllables, by what each character is to its script: the longest syllable that fits is taken.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Syllables {

    /** What to do with the glyphs of a syllable, from {@code start} up to before {@code end}. */
    interface Action {
        void apply(int start, int end);
    }

    private static final Set<String> FORBIDDEN = new HashSet<>();

    static {
        Digits in = new Digits(ShapingData.FORBIDDEN);
        while (in.more()) {
            String key = "";
            for (int n = in.next(); n > 0; n--) {
                key += "+" + in.next();
            }
            FORBIDDEN.add(key);
        }
    }

    /** By type of character, its column in the table. */
    private final int[] columns;
    /** By state and column, the next state and 1, or 0. */
    private final int[][] next;
    /** By state, the kind of syllable that can end there, or -1. */
    private final int[] kinds;

    /** @param data how many columns, how many types and the column of each, how many states, and each state */
    Syllables(String data) {
        Digits in = new Digits(data);
        int width = in.next();
        columns = new int[in.next()];
        for (int i = 0; i < columns.length; i++) {
            columns[i] = in.next();
        }
        next = new int[in.next()][width];
        kinds = new int[next.length];
        for (int s = 0; s < next.length; s++) {
            kinds[s] = in.next() - 1;
            for (int c = 0; c < width; c++) {
                next[s][c] = in.next();
            }
        }
    }

    /**
     * Sets the syllable of each glyph.
     *
     * @param seen those that count; the others belong to the syllable before, if there is one
     */
    void find(List<Glyph> line, List<Integer> seen) {
        int serial = 1;
        for (int i = 0; i < seen.size(); serial++) {
            int state = 0;
            int end = i + 1;
            int kind = 0;
            for (int k = i; k < seen.size(); ) {
                int type = line.get(seen.get(k)).type;
                state = next[state][type < columns.length ? columns[type] : 0] - 1;
                if (state < 0) {
                    break;
                }
                k++;
                if (kinds[state] >= 0) {
                    kind = kinds[state];
                    end = k;
                }
            }
            int last = end < seen.size() ? seen.get(end) : line.size();
            for (int k = seen.get(i); k < last; k++) {
                line.get(k).syllable = serial << 4 | kind;
            }
            i = end;
        }
    }

    /** The same, where all count. */
    void find(List<Glyph> line) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < line.size(); i++) {
            all.add(i);
        }
        find(line, all);
    }

    static void each(List<Glyph> line, Action action) {
        for (int i = 0; i < line.size(); ) {
            int end = i + 1;
            while (end < line.size() && line.get(end).syllable == line.get(i).syllable) {
                end++;
            }
            action.apply(i, end);
            i = end;
        }
    }

    static void clear(ShapedRun run) {
        for (Glyph g : run.line) {
            g.syllable = 0;
        }
    }

    /**
     * Gives syllables without a letter a dotted circle for it.
     *
     * @param broken what kind these are
     * @param type   that of the circle
     * @param after  the type after which it goes, or -1
     * @param place  that of the circle
     */
    static void complete(ShapedRun run, int broken, int type, int after, int place) {
        int glyph = run.font.glyph(Unicode.DOTTED_CIRCLE);
        List<Glyph> line = run.line;
        int last = 0;
        for (int i = 0; i < line.size() && glyph != 0; i++) {
            Glyph first = line.get(i);
            if (first.syllable == last || (first.syllable & 15) != broken) {
                continue;
            }
            last = first.syllable;
            Glyph circle = new Glyph(Unicode.DOTTED_CIRCLE, first.cluster);
            circle.id = glyph;
            circle.mask = first.mask;
            circle.syllable = last;
            circle.type = type;
            circle.place = place;
            while (i < line.size() && line.get(i).syllable == last && line.get(i).type == after) {
                i++;
            }
            line.add(i, circle);
        }
    }

    /** Puts a dotted circle between vowels that together look like another one. */
    static void separate(ShapedRun run) {
        List<Glyph> line = run.line;
        for (int i = 0; i + 1 < line.size(); i++) {
            String two = "+" + line.get(i).character + "+" + line.get(i + 1).character;
            int at = FORBIDDEN.contains(two) ? i + 1
                    : i + 2 < line.size() && FORBIDDEN.contains(two + "+" + line.get(i + 2).character) ? i + 2 : -1;
            if (at > 0) {
                Glyph circle = line.get(at).copy();
                circle.character = Unicode.DOTTED_CIRCLE;
                circle.continuation = false;
                line.add(at, circle);
                i = at + 1;
            }
        }
    }
}
