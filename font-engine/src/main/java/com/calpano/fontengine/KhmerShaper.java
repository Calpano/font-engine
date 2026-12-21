package com.calpano.fontengine;

import java.util.List;

/**
 * Khmer, where letters go under others, and some of these and some vowels are written before the letter.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class KhmerShaper extends ScriptShaper {

    private static final String BASIC = "pref blwf abvf pstf cfar";
    private static final String OTHER = "pres abvs blws psts";
    static final String FEATURES = BASIC + ' ' + OTHER;

    private static final Syllables SYLLABLES = new Syllables(ShapingData.KHMER_SYLLABLES);
    private static final int BROKEN = 1;
    private static final int NOT_KHMER = 2;

    static final int VOWEL_E = 0x17C1;
    /** The sign that puts the next letter under the one before. */
    private static final int COENG = 4;
    private static final int VOWEL_BEFORE = 22;

    @Override
    void features(Plan plan, Script script) {
        plan.pause(run -> SYLLABLES.find(run.line));
        plan.pause(KhmerShaper::reorder);
        plan.enable("locl", Plan.SYLLABLE);
        plan.enable("ccmp", Plan.SYLLABLE);
        plan.addAll(BASIC, Plan.MANUAL_JOINERS | Plan.SYLLABLE);
        plan.pause(Syllables::clear);
        plan.enableAll(OTHER, Plan.MANUAL_JOINERS);
    }

    @Override
    void override(Plan plan) {
        plan.enable("clig", 0);
        plan.add("liga", Plan.GLOBAL, 0);
    }

    /** A vowel that is around the letter becomes the one before it, and itself; null for all others. */
    static int[] parts(int c) {
        return c >= 0x17BE && c <= 0x17C0 || c == 0x17C4 || c == 0x17C5 ? new int[]{VOWEL_E, c} : null;
    }

    @Override
    Composition composition() {
        return Composition.TAKEN_APART_FIRST;
    }

    @Override
    int[] decomposed(ShapedRun run, int c) {
        int[] parts = parts(c);
        return parts != null ? parts : Unicode.decomposed(c);
    }

    @Override
    int composed(ShapedRun run, int a, int b) {
        return Unicode.isMark(a) ? 0 : Unicode.composed(a, b);
    }

    @Override
    MarkWidth markWidth() {
        return MarkWidth.KEPT;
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
            if ((run.line.get(start).syllable & 15) != NOT_KHMER) {
                reorder(run, start, end);
            }
        });
    }

    private static void reorder(ShapedRun run, int start, int end) {
        List<Glyph> line = run.line;
        Plan plan = run.plan;
        int after = plan.mask("blwf") | plan.mask("abvf") | plan.mask("pstf");
        for (int i = start + 1; i < end; i++) {
            line.get(i).mask |= after;
        }
        int under = 0;
        for (int i = start + 1; i < end; i++) {
            int type = line.get(i).type;
            if (type == COENG && under <= 2 && i + 1 < end) {
                under++;
                if (line.get(i + 1).type == IndicShaper.RA) {
                    line.get(i).mask |= plan.mask("pref");
                    line.get(i + 1).mask |= plan.mask("pref");
                    Glyph.merge(line, start, i + 2);
                    Glyph.move(line, i, start);
                    Glyph.move(line, i + 1, start + 1);
                    for (int k = i + 2; k < end; k++) {
                        line.get(k).mask |= plan.mask("cfar");
                    }
                    under = 2;
                }
            } else if (type == VOWEL_BEFORE) {
                Glyph.merge(line, start, i + 1);
                Glyph.move(line, i, start);
            }
        }
    }
}
