package com.calpano.fontengine;

import java.util.List;

/**
 * The script of Burmese, Shan, Mon, Karen and others.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class MyanmarShaper extends ScriptShaper {

    private static final String BASIC = "rphf pref blwf pstf";
    private static final String OTHER = "pres abvs blws psts";
    static final String FEATURES = BASIC + ' ' + OTHER;

    private static final Syllables SYLLABLES = new Syllables(ShapingData.MYANMAR_SYLLABLES);
    private static final int NOT_MYANMAR = 1;
    private static final int BROKEN = 2;

    private static final int CONSONANTS = 1 << IndicShaper.CONSONANT | 1 << IndicShaper.VOWEL | 1 << IndicShaper.PLACEHOLDER
            | 1 << IndicShaper.CIRCLE | 1 << IndicShaper.RA | 1 << 18;
    private static final int SIGN = 9;
    private static final int VOWEL_BELOW = 21;
    private static final int VOWEL_BEFORE = 22;
    private static final int ASAT = 32;
    private static final int MEDIAL_RA = 36;
    private static final int SELECTOR = 40;

    private static final int BEFORE_VOWEL = 2;
    private static final int BEFORE = 3;
    private static final int BASE = 4;
    private static final int AFTER = 5;
    private static final int BEFORE_BELOW = 7;
    private static final int BELOW = 8;
    private static final int AFTER_BELOW = 9;

    @Override
    void features(Plan plan, Script script) {
        plan.pause(run -> SYLLABLES.find(run.line));
        plan.enable("locl", Plan.SYLLABLE);
        plan.enable("ccmp", Plan.SYLLABLE);
        plan.pause(MyanmarShaper::reorder);
        for (String tag : BASIC.split(" ")) {
            plan.enable(tag, Plan.MANUAL_JOINER | Plan.SYLLABLE);
            plan.pause(null);
        }
        plan.pause(Syllables::clear);
        plan.enableAll(OTHER, Plan.MANUAL_JOINER);
    }

    @Override
    Composition composition() {
        return Composition.TAKEN_APART_FIRST;
    }

    @Override
    MarkWidth markWidth() {
        return MarkWidth.BEFORE_POSITIONING;
    }

    @Override
    boolean placesItself() {
        return false;
    }

    @Override
    void masks(ShapedRun run) {
        for (Glyph g : run.line) {
            g.type = IndicShaper.TYPES.of(g.character) & 0xFF;
        }
    }

    private static void reorder(ShapedRun run) {
        Syllables.complete(run, BROKEN, IndicShaper.CIRCLE, -1, 0);
        Syllables.each(run.line, (start, end) -> {
            if ((run.line.get(start).syllable & 15) != NOT_MYANMAR) {
                reorder(run.line, start, end);
            }
        });
    }

    private static boolean isConsonant(Glyph g) {
        return !g.ligated && g.type < 32 && (CONSONANTS >> g.type & 1) != 0;
    }

    private static void reorder(List<Glyph> line, int start, int end) {
        boolean kinzi = start + 3 <= end && line.get(start).type == IndicShaper.RA && line.get(start + 1).type == ASAT
                && line.get(start + 2).type == IndicShaper.HALANT;
        int limit = kinzi ? start + 3 : start;
        int base = start;
        for (int i = limit; i < end; i++) {
            if (isConsonant(line.get(i))) {
                base = i;
                break;
            }
        }
        int i = start;
        for (; i < limit; i++) {
            line.get(i).place = AFTER;
        }
        for (; i < base; i++) {
            line.get(i).place = BEFORE;
        }
        if (i < end) {
            line.get(i++).place = BASE;
        }
        int place = AFTER;
        for (; i < end; i++) {
            Glyph g = line.get(i);
            if (g.type == MEDIAL_RA) {
                g.place = BEFORE;
            } else if (g.type == VOWEL_BEFORE) {
                g.place = BEFORE_VOWEL;
            } else if (g.type == SELECTOR) {
                g.place = line.get(i - 1).place;
            } else if (place == BELOW && g.type == SIGN) {
                g.place = BEFORE_BELOW;
            } else {
                if (g.type == VOWEL_BELOW && place == AFTER) {
                    place = BELOW;
                } else if (g.type != VOWEL_BELOW && place == BELOW) {
                    place = AFTER_BELOW;
                }
                g.place = place;
            }
        }
        sort(line, start, end);
    }

    private static void sort(List<Glyph> line, int start, int end) {
        for (int i = start + 1; i < end; i++) {
            int to = i;
            while (to > start && line.get(to - 1).place > line.get(i).place) {
                to--;
            }
            if (to < i) {
                Glyph.merge(line, to, i + 1);
                Glyph.move(line, i, to);
            }
        }
        int first = end;
        int last = end;
        for (int i = start; i < end; i++) {
            if (line.get(i).place == BEFORE_VOWEL) {
                first = first == end ? i : first;
                last = i;
            }
        }
        if (first < last) {
            Glyph.reverse(line, first, last + 1);
            int from = first;
            for (int i = first; i <= last; i++) {
                if (line.get(i).type == VOWEL_BEFORE) {
                    Glyph.reverse(line, from, i + 1);
                    from = i + 1;
                }
            }
        }
    }
}
