package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/**
 * About eighty scripts at once, among them those of Sinhala, Tibetan, Javanese, Balinese and Mongolian: what a character
 * does comes from Unicode, and the font does the rest.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class UniversalShaper extends ScriptShaper {

    private static final String BASIC = "rkrf abvf blwf half pstf vatu cjct";
    private static final String FORMS = "isol init medi fina";
    private static final String OTHER = "abvs blws haln pres psts";
    static final String FEATURES = "nukt akhn rphf pref " + BASIC + ' ' + FORMS + ' ' + OTHER;

    private static final Runs TYPES = new Runs(ShapingData.UNIVERSAL);
    private static final Syllables SYLLABLES = new Syllables(ShapingData.UNIVERSAL_SYLLABLES);
    private static final int HIEROGLYPHS = 6;
    private static final int NO_SYLLABLE = 7;
    private static final int BROKEN = 8;
    /** The kinds of syllables in which glyphs change their order. */
    private static final int REORDERED = 1 | 1 << 1 | 1 << 2 | 1 << 5 | 1 << BROKEN;

    private static final int BASE = 1;
    private static final int GRAPHEME_JOINER = 6;
    private static final int HALANT = 12;
    private static final int NON_JOINER = 14;
    private static final int REPHA = 18;
    private static final int VOWEL_BEFORE = 22;
    private static final int MODIFIER_BEFORE = 23;
    private static final int STACKER = 44;
    private static final int HALANT_OR_MODIFIER = 53;

    private static final int ISOLATED = 0;
    private static final int INITIAL = 1;
    private static final int MEDIAL = 2;
    private static final int FINAL = 3;
    private static final int NONE = 4;

    private boolean joined;

    @Override
    void features(Plan plan, Script script) {
        joined = switch (script) {
            case ADLAM, CHORASMIAN, HANIFI_ROHINGYA, MANDAIC, MANICHAEAN, MONGOLIAN, NKO, OLD_UYGHUR, PHAGS_PA,
                 PSALTER_PAHLAVI, SOGDIAN -> true;
            default -> false;
        };
        int flags = Plan.MANUAL_JOINER | Plan.SYLLABLE;
        plan.pause(this::findSyllables);
        plan.enableAll("locl ccmp nukt", Plan.SYLLABLE);
        plan.enable("akhn", flags);
        plan.pause(UniversalShaper::forget);
        plan.add("rphf", flags);
        plan.pause(UniversalShaper::recordReph);
        plan.pause(UniversalShaper::forget);
        plan.enable("pref", flags);
        plan.pause(UniversalShaper::recordPrebase);
        plan.enableAll(BASIC, flags);
        plan.pause(UniversalShaper::reorder);
        plan.pause(Syllables::clear);
        plan.addAll(FORMS, 0);
        plan.pause(null);
        plan.enableAll(OTHER, Plan.MANUAL_JOINER);
    }

    @Override
    void prepare(ShapedRun run) {
        Syllables.separate(run);
    }

    @Override
    Composition composition() {
        return Composition.TAKEN_APART_FIRST;
    }

    @Override
    int composed(ShapedRun run, int a, int b) {
        return Unicode.isMark(a) ? 0 : Unicode.composed(a, b);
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
        if (joined) {
            ArabicShaper.chooseForms(run);
        }
        for (Glyph g : run.line) {
            g.type = TYPES.of(g.character);
        }
    }

    private void findSyllables(ShapedRun run) {
        List<Glyph> line = run.line;
        List<Integer> seen = new ArrayList<>();
        boolean beforeMark = false;
        for (int i = line.size() - 1; i >= 0; i--) {
            Glyph g = line.get(i);
            if (g.type == GRAPHEME_JOINER) {
                continue;
            }
            if (g.type != NON_JOINER || !beforeMark) {
                seen.add(0, i);
            }
            beforeMark = g.isMarkCharacter();
        }
        SYLLABLES.find(line, seen);
        int reph = run.plan.mask("rphf");
        Syllables.each(line, (start, end) -> {
            int limit = line.get(start).type == REPHA ? start + 1 : Math.min(start + 3, end);
            for (int i = start; i < limit; i++) {
                line.get(i).mask |= reph;
            }
        });
        if (!joined) {
            chooseForms(run);
        }
    }

    /** For the few scripts in which syllables join as a whole. */
    private static void chooseForms(ShapedRun run) {
        List<Glyph> line = run.line;
        int[] masks = new int[NONE];
        int all = 0;
        String[] forms = FORMS.split(" ");
        for (int i = 0; i < NONE; i++) {
            int mask = run.plan.mask(forms[i]);
            masks[i] = (mask & Plan.ALL) != 0 ? 0 : mask;
            all |= masks[i];
        }
        if (all == 0) {
            return;
        }
        int others = ~all;
        int[] last = {0, NONE};
        Syllables.each(line, (start, end) -> {
            int kind = line.get(start).syllable & 15;
            if (kind == HIEROGLYPHS || kind == NO_SYLLABLE) {
                last[1] = NONE;
            } else {
                boolean join = last[1] == FINAL || last[1] == ISOLATED;
                if (join) {
                    set(line, last[0], start, others, masks[last[1] == FINAL ? MEDIAL : INITIAL]);
                }
                last[1] = join ? FINAL : ISOLATED;
                set(line, start, end, others, masks[last[1]]);
            }
            last[0] = start;
        });
    }

    private static void set(List<Glyph> line, int start, int end, int others, int mask) {
        for (int i = start; i < end; i++) {
            line.get(i).mask = line.get(i).mask & others | mask;
        }
    }

    private static void forget(ShapedRun run) {
        for (Glyph g : run.line) {
            g.substituted = false;
        }
    }

    private static void recordReph(ShapedRun run) {
        int mask = run.plan.mask("rphf");
        Syllables.each(run.line, (start, end) -> {
            for (int i = start; i < end && (run.line.get(i).mask & mask) != 0; i++) {
                if (run.line.get(i).substituted) {
                    run.line.get(i).type = REPHA;
                    return;
                }
            }
        });
    }

    private static void recordPrebase(ShapedRun run) {
        Syllables.each(run.line, (start, end) -> {
            for (int i = start; i < end; i++) {
                if (run.line.get(i).substituted) {
                    run.line.get(i).type = VOWEL_BEFORE;
                    return;
                }
            }
        });
    }

    private static boolean isHalant(Glyph g) {
        return !g.ligated && (g.type == HALANT || g.type == HALANT_OR_MODIFIER || g.type == STACKER);
    }

    /** Signs and final letters, which come after the letter in all scripts. */
    private static boolean isAfterBase(int type) {
        return type >= 22 && type <= 30 || type >= 33 && type <= 39 && type != 36 || type >= 45 && type <= 47;
    }

    private static void reorder(ShapedRun run) {
        Syllables.complete(run, BROKEN, BASE, REPHA, 0);
        Syllables.each(run.line, (start, end) -> {
            if ((REORDERED >> (run.line.get(start).syllable & 15) & 1) != 0) {
                reorder(run.line, start, end);
            }
        });
    }

    private static void reorder(List<Glyph> line, int start, int end) {
        for (int i = start + 1; line.get(start).type == REPHA && i < end; i++) {
            boolean after = isAfterBase(line.get(i).type) || isHalant(line.get(i));
            if (after || i == end - 1) {
                int to = after ? i - 1 : i;
                Glyph.merge(line, start, to + 1);
                Glyph.move(line, start, to);
                break;
            }
        }
        int to = start;
        for (int i = start; i < end; i++) {
            Glyph g = line.get(i);
            if (isHalant(g)) {
                to = i + 1;
            } else if ((g.type == VOWEL_BEFORE || g.type == MODIFIER_BEFORE) && g.component == 0 && to < i) {
                Glyph.merge(line, to, i + 1);
                Glyph.move(line, i, to);
            }
        }
    }
}
