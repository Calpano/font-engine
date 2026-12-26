package com.calpano.fontengine;

import java.util.List;

/**
 * Nine scripts of India, where letters without a vowel between them join, and some signs are written before the letter
 * after which they are spoken: Bengali, Devanagari, Gujarati, Gurmukhi, Kannada, Malayalam, Odia, Tamil, Telugu.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class IndicShaper extends ScriptShaper {

    static final String FEATURES = "nukt akhn rphf rkrf pref blwf abvf half pstf vatu cjct init pres abvs blws psts haln";

    /** Each of these is a stage, before the glyphs get their final order; one with a star is for all glyphs. */
    private static final String[] BASIC = "nukt* akhn* rphf rkrf* pref blwf abvf half pstf vatu* cjct*".split(" ");
    private static final int FLAGS = Plan.MANUAL_JOINERS | Plan.SYLLABLE;

    static final Runs TYPES = new Runs(ShapingData.INDIC);
    private static final Syllables SYLLABLES = new Syllables(ShapingData.INDIC_SYLLABLES);
    /** The syllables that are left as they are, and those without a letter. */
    private static final int SYMBOL = 3;
    private static final int OTHER = 4;
    private static final int BROKEN = 5;

    static final int CONSONANT = 1;
    static final int VOWEL = 2;
    static final int NUKTA = 3;
    static final int HALANT = 4;
    static final int NON_JOINER = 5;
    static final int JOINER = 6;
    private static final int MATRA = 7;
    private static final int MODIFIER = 8;
    static final int PLACEHOLDER = 10;
    static final int CIRCLE = 11;
    private static final int REGISTER_SHIFTER = 12;
    private static final int MATRA_AFTER = 13;
    private static final int REPHA = 14;
    static final int RA = 15;
    private static final int MEDIAL = 16;
    private static final int WITH_STACKER = 18;

    private static final int CONSONANTS = 1 << CONSONANT | 1 << WITH_STACKER | 1 << RA | 1 << MEDIAL | 1 << VOWEL
            | 1 << PLACEHOLDER | 1 << CIRCLE;
    private static final int JOINERS = 1 << JOINER | 1 << NON_JOINER;
    private static final int MATRAS = 1 << MATRA | 1 << MATRA_AFTER;

    private static final int START = 0;
    private static final int TO_BECOME_REPH = 1;
    private static final int BEFORE_MATRA = 2;
    private static final int BEFORE_CONSONANT = 3;
    static final int BASE = 4;
    private static final int AFTER_MAIN = 5;
    private static final int BEFORE_SUBJOINED = 7;
    private static final int BELOW = 8;
    private static final int AFTER_SUBJOINED = 9;
    private static final int BEFORE_POST = 10;
    private static final int POST = 11;
    private static final int AFTER_POST = 12;
    private static final int SIGN = 13;
    static final int END = 14;

    private final Script script;
    private final int viramaCharacter;
    private final int rephPlace;
    /** Its glyph: always the same, as a shaper is only for one font. */
    private int virama;
    private boolean old;

    IndicShaper(Script script) {
        this.script = script;
        viramaCharacter = switch (script) {
            case DEVANAGARI -> 0x94D;
            case BENGALI -> 0x9CD;
            case GURMUKHI -> 0xA4D;
            case GUJARATI -> 0xACD;
            case ORIYA -> 0xB4D;
            case TAMIL -> 0xBCD;
            case TELUGU -> 0xC4D;
            case KANNADA -> 0xCCD;
            default -> 0xD4D;
        };
        rephPlace = switch (script) {
            case BENGALI -> AFTER_SUBJOINED;
            case GURMUKHI -> BEFORE_SUBJOINED;
            case ORIYA, MALAYALAM -> AFTER_MAIN;
            case TAMIL, TELUGU, KANNADA -> AFTER_POST;
            default -> BEFORE_POST;
        };
    }

    @Override
    void features(Plan plan, Script script) {
        old = plan.gsub.script() == null || !plan.gsub.script().endsWith("2");
        plan.pause(run -> SYLLABLES.find(run.line));
        plan.enable("locl", Plan.SYLLABLE);
        plan.enable("ccmp", Plan.SYLLABLE);
        plan.pause(this::reorderFirst);
        for (String tag : BASIC) {
            plan.add(tag.substring(0, 4), FLAGS | (tag.length() > 4 ? Plan.GLOBAL : 0));
            plan.pause(null);
        }
        plan.pause(run -> Syllables.each(run.line, (start, end) -> reorderLast(run, start, end)));
        plan.add("init", FLAGS);
        plan.enableAll("pres abvs blws psts haln", FLAGS);
    }

    @Override
    void override(Plan plan) {
        plan.add("liga", Plan.GLOBAL, 0);
        plan.pause(Syllables::clear);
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
    int[] decomposed(ShapedRun run, int c) {
        return c == 0x931 || c == 0x9DC || c == 0x9DD || c == 0xB94 ? null : Unicode.decomposed(c);
    }

    @Override
    int composed(ShapedRun run, int a, int b) {
        return Unicode.isMark(a) ? 0 : a == 0x9AF && b == 0x9BC ? 0x9DF : Unicode.composed(a, b);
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
            int type = TYPES.of(g.character);
            g.type = type & 0xFF;
            g.place = type >> 8;
        }
    }

    private static boolean in(Glyph g, int types) {
        return g.type < 32 && (types >> g.type & 1) != 0;
    }

    /** The same, but not for what was made of several. */
    private static boolean is(Glyph g, int types) {
        return !g.ligated && in(g, types);
    }

    private static boolean isHalant(Glyph g) {
        return is(g, 1 << HALANT);
    }

    private boolean would(ShapedRun run, String feature, int... glyphs) {
        return run.would(feature, !old && script != Script.MALAYALAM, glyphs);
    }

    /** Whether a letter goes below or beside the one before, which depends on the font. */
    private int place(ShapedRun run, int letter) {
        for (String feature : new String[]{"blwf", "vatu", "pstf", "pref"}) {
            if (would(run, feature, virama, letter) || would(run, feature, letter, virama)) {
                return feature.equals("blwf") || feature.equals("vatu") ? BELOW : POST;
            }
        }
        return BASE;
    }

    private void reorderFirst(ShapedRun run) {
        virama = run.font.glyph(viramaCharacter);
        for (Glyph g : run.line) {
            if (virama != 0 && g.place == BASE) {
                g.place = place(run, g.id);
            }
        }
        Syllables.complete(run, BROKEN, CIRCLE, REPHA, END);
        Syllables.each(run.line, (start, end) -> {
            int kind = run.line.get(start).syllable & 15;
            if (kind != SYMBOL && kind != OTHER) {
                reorderFirst(run, start, end);
            }
        });
    }

    private void reorderFirst(ShapedRun run, int start, int end) {
        List<Glyph> line = run.line;
        Glyph first = line.get(start);
        if (script == Script.KANNADA && start + 3 <= end && is(first, 1 << RA) && isHalant(line.get(start + 1))
                && is(line.get(start + 2), 1 << JOINER)) {
            Glyph.merge(line, start + 1, start + 3);
            Glyph.move(line, start + 2, start + 1);
        }
        int limit = afterReph(run, start, end);
        boolean reph = limit > start;
        int base = base(line, start, end, limit);
        if (reph && base == start && limit - base <= 2) {
            reph = false;
        }
        for (int i = start; i < base; i++) {
            line.get(i).place = Math.min(BEFORE_CONSONANT, line.get(i).place);
        }
        if (base < end) {
            line.get(base).place = BASE;
        }
        if (reph) {
            first.place = TO_BECOME_REPH;
        }
        if (old) {
            moveHalant(line, base, end);
        }
        attach(line, start, base, end);
        base = sort(line, start, end);
        firstMasks(run, start, base, end);
    }

    /** Where the letters start that can be the main one: after a first Ra that goes on top, or at the start. */
    private int afterReph(ShapedRun run, int start, int end) {
        List<Glyph> line = run.line;
        int after = start;
        if (run.plan.mask("rphf") != 0 && start + 3 <= end && (script == Script.TELUGU
                ? line.get(start + 2).type == JOINER : script != Script.MALAYALAM && !is(line.get(start + 2), JOINERS))) {
            int ra = line.get(start).id;
            int halant = line.get(start + 1).id;
            if (would(run, "rphf", ra, halant)
                    || script == Script.TELUGU && would(run, "rphf", ra, halant, line.get(start + 2).id)) {
                after = start + 2;
            }
        } else if (script == Script.MALAYALAM && line.get(start).type == REPHA) {
            after = start + 1;
        }
        while (after > start && after < end && is(line.get(after), JOINERS)) {
            after++;
        }
        return after;
    }

    /** The main letter: the last that does not go below or beside another one. */
    private static int base(List<Glyph> line, int start, int end, int limit) {
        int base = limit > start ? start : end;
        boolean below = false;
        int i = end;
        do {
            i--;
            Glyph g = line.get(i);
            if (is(g, CONSONANTS)) {
                base = i;
                if (g.place != BELOW && (g.place != POST || below)) {
                    break;
                }
                below |= g.place == BELOW;
            } else if (start < i && g.type == JOINER && line.get(i - 1).type == HALANT) {
                break;
            }
        } while (i > limit);
        return base;
    }

    /** Old fonts expect the first halant after the main letter to be after the last letter. */
    private void moveHalant(List<Glyph> line, int base, int end) {
        for (int i = base + 1; i < end; i++) {
            if (line.get(i).type != HALANT) {
                continue;
            }
            int j = end - 1;
            while (j > i && !is(line.get(j), CONSONANTS) && !(script == Script.KANNADA && line.get(j).type == HALANT)) {
                j--;
            }
            if (j > i && line.get(j).type != HALANT) {
                Glyph.move(line, i, j);
            }
            return;
        }
    }

    /** Signs go where the letter goes to which they belong. */
    private static void attach(List<Glyph> line, int start, int base, int end) {
        int last = START;
        for (int i = start; i < end; i++) {
            Glyph g = line.get(i);
            if (in(g, JOINERS | 1 << NUKTA | 1 << REGISTER_SHIFTER | 1 << MEDIAL | 1 << HALANT)) {
                g.place = last;
                for (int j = i; g.type == HALANT && last == BEFORE_MATRA && j > start; j--) {
                    if (line.get(j - 1).place != BEFORE_MATRA) {
                        g.place = line.get(j - 1).place;
                        break;
                    }
                }
            } else if (g.place != SIGN) {
                if (g.type == MATRA_AFTER && i > start && line.get(i - 1).type == MODIFIER) {
                    line.get(i - 1).place = g.place;
                }
                last = g.place;
            }
        }
        last = base;
        for (int i = base + 1; i < end; i++) {
            Glyph g = line.get(i);
            if (is(g, CONSONANTS)) {
                for (int j = last + 1; j < i; j++) {
                    if (line.get(j).place < SIGN) {
                        line.get(j).place = g.place;
                    }
                }
                last = i;
            } else if (in(g, MATRAS)) {
                last = i;
            }
        }
    }

    /** Orders the glyphs by their places. Returns where the main letter is then. */
    private int sort(List<Glyph> line, int start, int end) {
        int[] from = new int[end - start];
        for (int i = start; i < end; i++) {
            int to = i;
            while (to > start && line.get(to - 1).place > line.get(i).place) {
                from[to - start] = from[to - 1 - start];
                to--;
            }
            from[to - start] = i;
            Glyph.move(line, i, to);
        }
        int base = end;
        int firstLeft = end;
        int lastLeft = end;
        for (int i = start; i < end && base == end; i++) {
            if (line.get(i).place == BASE) {
                base = i;
            } else if (line.get(i).place == BEFORE_MATRA) {
                firstLeft = firstLeft == end ? i : firstLeft;
                lastLeft = i;
            }
        }
        if (firstLeft < lastLeft) {
            Glyph.reverse(line, firstLeft, lastLeft + 1);
            int i = firstLeft;
            for (int j = i; j <= lastLeft; j++) {
                if (in(line.get(j), MATRAS)) {
                    Glyph.reverse(line, i, j + 1);
                    i = j + 1;
                }
            }
        }
        if (old || end - start > 127) {
            Glyph.merge(line, base, end);
            return base;
        }
        for (int i = base; i < end; i++) {
            int least = i;
            int most = i;
            for (int j = from[i - start]; j >= 0 && j != i; ) {
                least = Math.min(least, j);
                most = Math.max(most, j);
                int next = from[j - start];
                from[j - start] = -1;
                j = next;
            }
            if (from[i - start] >= 0) {
                Glyph.merge(line, Math.max(base, least), most + 1);
            }
        }
        return base;
    }

    private void firstMasks(ShapedRun run, int start, int base, int end) {
        List<Glyph> line = run.line;
        Plan plan = run.plan;
        int below = plan.mask("blwf");
        int half = plan.mask("half");
        boolean belowBefore = !old && script != Script.TELUGU && script != Script.KANNADA;
        for (int i = start; i < end && line.get(i).place == TO_BECOME_REPH; i++) {
            line.get(i).mask |= plan.mask("rphf");
        }
        for (int i = start; i < base; i++) {
            line.get(i).mask |= half | (belowBefore ? below : 0);
        }
        for (int i = base + 1; i < end; i++) {
            line.get(i).mask |= below | plan.mask("abvf") | plan.mask("pstf");
        }
        for (int i = start; old && script == Script.DEVANAGARI && i + 1 < base; i++) {
            if (line.get(i).type == RA && line.get(i + 1).type == HALANT && (i + 2 == base || line.get(i + 2).type != JOINER)) {
                line.get(i).mask |= below;
                line.get(i + 1).mask |= below;
            }
        }
        int before = plan.mask("pref");
        for (int i = base + 1; before != 0 && base + 2 < end && i + 1 < end; i++) {
            if (would(run, "pref", line.get(i).id, line.get(i + 1).id)) {
                line.get(i).mask |= before;
                line.get(i + 1).mask |= before;
                break;
            }
        }
        for (int i = start + 1; i < end; i++) {
            if (is(line.get(i), 1 << NON_JOINER)) {
                int j = i;
                do {
                    j--;
                    line.get(j).mask &= ~half;
                } while (j > start && !is(line.get(j), CONSONANTS));
            }
        }
    }

    private void reorderLast(ShapedRun run, int start, int end) {
        List<Glyph> line = run.line;
        for (int i = start; i < end; i++) {
            Glyph g = line.get(i);
            if (virama != 0 && g.id == virama && g.ligated && g.multiplied) {
                g.type = HALANT;
                g.ligated = false;
                g.multiplied = false;
            }
        }
        int before = run.plan.mask("pref");
        int base = start;
        while (base < end && line.get(base).place < BASE) {
            base++;
        }
        if (base < end) {
            for (int i = base + 1; before != 0 && i < end; i++) {
                Glyph g = line.get(i);
                if ((g.mask & before) != 0) {
                    if (!g.substituted || !g.isLigated()) {
                        base = i;
                        while (base < end && isHalant(line.get(base))) {
                            base++;
                        }
                        if (base < end) {
                            line.get(base).place = BASE;
                        }
                        before = 0;
                    }
                    break;
                }
            }
        }
        if (base < end) {
            base = script == Script.MALAYALAM ? pastUnformed(line, base, end) : base;
            if (start < base && line.get(base).place > BASE) {
                base--;
            }
        }
        if (base == end && start < base && is(line.get(base - 1), 1 << JOINER)) {
            base--;
        }
        while (base < end && start < base && is(line.get(base), 1 << NUKTA | 1 << HALANT)) {
            base--;
        }
        base = moveMatras(line, start, base, end);
        base = moveReph(line, start, base, end);
        if (before != 0) {
            movePrebase(line, start, base, end, before);
        }
        if (line.get(start).place == BEFORE_MATRA && (start == 0 || !continuesWord(line.get(start - 1).category))) {
            line.get(start).mask |= run.plan.mask("init");
        }
    }

    private static boolean continuesWord(int category) {
        return category != 1 && category <= Unicode.NONSPACING_MARK;
    }

    /** In Malayalam, letters below the main one that the font did not form are the main one themselves. */
    private static int pastUnformed(List<Glyph> line, int from, int end) {
        int base = from;
        for (int i = base + 1; i < end; i++) {
            while (i < end && is(line.get(i), JOINERS)) {
                i++;
            }
            if (i == end || !isHalant(line.get(i))) {
                break;
            }
            i++;
            while (i < end && is(line.get(i), JOINERS)) {
                i++;
            }
            if (i < end && is(line.get(i), CONSONANTS) && line.get(i).place == BELOW) {
                base = i;
                line.get(base).place = BASE;
            }
        }
        return base;
    }

    /** Signs before the letter go nearer to it, after the last halant that is seen. Returns where the main letter is then. */
    private int moveMatras(List<Glyph> line, int start, int from, int end) {
        int base = from;
        if (start + 1 >= end || start >= base) {
            return base;
        }
        int to = base == end ? base - 2 : base - 1;
        if (script != Script.MALAYALAM && script != Script.TAMIL) {
            while (true) {
                while (to > start && !is(line.get(to), MATRAS | 1 << HALANT)) {
                    to--;
                }
                if (!isHalant(line.get(to)) || line.get(to).place == BEFORE_MATRA) {
                    to = start;
                    break;
                }
                if (to + 1 >= end || line.get(to + 1).type != JOINER || to == start) {
                    break;
                }
                to--;
            }
        }
        if (start < to && line.get(to).place != BEFORE_MATRA) {
            for (int i = to; i > start; i--) {
                if (line.get(i - 1).place == BEFORE_MATRA) {
                    if (i - 1 < base && base <= to) {
                        base--;
                    }
                    Glyph.move(line, i - 1, to);
                    Glyph.merge(line, to, Math.min(end, base + 1));
                    to--;
                }
            }
        } else {
            for (int i = start; i < base; i++) {
                if (line.get(i).place == BEFORE_MATRA) {
                    Glyph.merge(line, i, Math.min(end, base + 1));
                    break;
                }
            }
        }
        return base;
    }

    private int moveReph(List<Glyph> line, int start, int base, int end) {
        Glyph reph = line.get(start);
        if (start + 1 >= end || reph.place != TO_BECOME_REPH || (reph.type == REPHA) == reph.isLigated()) {
            return base;
        }
        int to = rephPlace(line, start, base, end);
        Glyph.merge(line, start, to + 1);
        Glyph.move(line, start, to);
        return start < base && base <= to ? base - 1 : base;
    }

    private int rephPlace(List<Glyph> line, int start, int base, int end) {
        int to = start + 1;
        while (to < base && !isHalant(line.get(to))) {
            to++;
        }
        if (to < base) {
            return to + 1 < base && is(line.get(to + 1), JOINERS) ? to + 1 : to;
        }
        if (rephPlace == AFTER_MAIN || rephPlace == AFTER_SUBJOINED) {
            to = base;
            while (to + 1 < end && (rephPlace == AFTER_MAIN ? line.get(to + 1).place <= AFTER_MAIN
                    : line.get(to + 1).place != POST && line.get(to + 1).place != AFTER_POST && line.get(to + 1).place != SIGN)) {
                to++;
            }
            if (to < end) {
                return to;
            }
        }
        to = end - 1;
        while (to > start && line.get(to).place == SIGN) {
            to--;
        }
        if (isHalant(line.get(to))) {
            for (int i = base + 1; i < to; i++) {
                to -= in(line.get(i), MATRAS) ? 1 : 0;
            }
        }
        return to;
    }

    /** A Ra that is written before the letter goes there, if the font formed it. */
    private void movePrebase(List<Glyph> line, int start, int base, int end, int mask) {
        for (int i = base + 1; i < end; i++) {
            if ((line.get(i).mask & mask) == 0) {
                continue;
            }
            if (line.get(i).isLigated()) {
                int to = base;
                while (script != Script.MALAYALAM && script != Script.TAMIL && to > start
                        && !is(line.get(to - 1), MATRAS | 1 << HALANT)) {
                    to--;
                }
                if (to > start && isHalant(line.get(to - 1)) && to < end && is(line.get(to), JOINERS)) {
                    to++;
                }
                Glyph.merge(line, to, i + 1);
                Glyph.move(line, i, to);
            }
            return;
        }
    }
}
