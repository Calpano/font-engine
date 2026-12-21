package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Letters that join those beside them, and so have up to four forms: Arabic and Syriac; others use the same rules.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class ArabicShaper extends ScriptShaper {

    static final String FEATURES = "stch isol fina fin2 fin3 medi med2 init mset";

    /** The forms, in the order in which their features are applied, and that of glyphs that do not join. */
    private static final String[] FORMS = {"isol", "fina", "fin2", "fin3", "medi", "med2", "init"};
    private static final int NONE = 7;
    private static final int FIXED = 8;
    private static final int REPEATED = 9;

    private static final int TRANSPARENT = 6;
    private static final int BY_CATEGORY = 7;
    private static final Runs JOINING = new Runs(ShapingData.JOINING);

    /**
     * By state, and by how a character joins (not, on the left, on the right, on both, and the letters Alaph and Dalath or
     * Rish): the form of the one before, the own form, and the next state.
     */
    private static final int[][] STATES = {
            {770, 702, 701, 702, 701, 706},
            {770, 702, 701, 702, 725, 706},
            {770, 702, 611, 613, 614, 616},
            {770, 702, 411, 413, 414, 416},
            {770, 702, 501, 502, 525, 506},
            {770, 702, 1, 2, 25, 6},
            {770, 702, 701, 702, 735, 706}};

    /** Marks that go nearer to the letter than others of their class, see UAX #53. */
    private static final String MODIFIERS = "\u0654\u0655\u0658\u06DC\u06E3\u06E7\u06E8\u08CA\u08CB\u08CD\u08CE\u08CF\u08D3\u08F3";

    private boolean stretched;

    /** How a character joins others. */
    static int joining(int c, int category) {
        int joining = JOINING.of(c);
        return joining != BY_CATEGORY ? joining : category == Unicode.NONSPACING_MARK || category == Unicode.ENCLOSING_MARK
                || category == Unicode.FORMAT ? TRANSPARENT : 0;
    }

    @Override
    void features(Plan plan, Script script) {
        boolean arabic = script == Script.ARABIC;
        plan.enable("stch", 0);
        plan.pause(this::recordStretched);
        plan.enable("ccmp", Plan.MANUAL_JOINER);
        plan.enable("locl", Plan.MANUAL_JOINER);
        plan.pause(null);
        for (String form : FORMS) {
            boolean syriac = form.endsWith("2") || form.endsWith("3");
            plan.add(form, Plan.MANUAL_JOINER | (arabic && !syriac ? Plan.FALLBACK : 0));
            plan.pause(null);
        }
        plan.enable("rlig", Plan.MANUAL_JOINER | Plan.FALLBACK);
        if (arabic) {
            plan.pause(this::replaceForms);
        }
        plan.enable("calt", Plan.MANUAL_JOINER);
        if (!plan.has("rclt")) {
            plan.pause(null);
        }
        plan.enable("liga", Plan.MANUAL_JOINER);
        plan.enable("clig", Plan.MANUAL_JOINER);
        plan.enable("mset", Plan.MANUAL_JOINER);
    }

    @Override
    void masks(ShapedRun run) {
        chooseForms(run);
    }

    /** Finds out the form of each letter, and has the feature for it applied. */
    static void chooseForms(ShapedRun run) {
        List<Glyph> line = run.line;
        int state = 0;
        for (int i = run.before.length(); i > 0; ) {
            int c = run.before.codePointBefore(i);
            int type = joining(c, Unicode.category(c));
            if (type != TRANSPARENT) {
                state = STATES[state][type] % 10;
                break;
            }
            i -= Character.charCount(c);
        }
        Glyph previous = null;
        for (Glyph g : line) {
            int type = joining(g.character, g.category);
            g.place = NONE;
            if (type == TRANSPARENT) {
                continue;
            }
            int entry = STATES[state][type];
            if (entry / 100 != NONE && previous != null) {
                previous.place = entry / 100;
            }
            g.place = entry / 10 % 10;
            previous = g;
            state = entry % 10;
        }
        for (int i = 0; i < run.after.length(); ) {
            int c = run.after.codePointAt(i);
            int type = joining(c, Unicode.category(c));
            if (type != TRANSPARENT) {
                int form = STATES[state][type] / 100;
                if (form != NONE && previous != null) {
                    previous.place = form;
                }
                break;
            }
            i += Character.charCount(c);
        }
        for (int i = 1; i < line.size() && run.script == Script.MONGOLIAN; i++) {
            if (Unicode.isMongolianSelector(line.get(i).character)) {
                line.get(i).place = line.get(i - 1).place;
            }
        }
        for (Glyph g : line) {
            g.mask |= g.place == NONE ? 0 : run.plan.mask(FORMS[g.place]);
        }
    }

    @Override
    void reorderMarks(ShapedRun run, int start, int end) {
        List<Glyph> line = run.line;
        int from = start;
        int i = start;
        for (int order = 220; order <= 230; order += 10) {
            while (i < end && line.get(i).order < order) {
                i++;
            }
            if (i == end) {
                return;
            }
            int j = i;
            while (j < end && line.get(j).order == order && MODIFIERS.indexOf(line.get(j).character) >= 0) {
                j++;
            }
            if (i == j) {
                continue;
            }
            Glyph.merge(line, from, j);
            for (int k = i; k < j; k++) {
                Glyph.move(line, k, from);
                line.get(from).order = order == 220 ? 25 : 26;
                from++;
            }
            i = j;
        }
    }

    /** Fonts without rules for the forms may have them as characters of their own, from the time before Unicode's rules. */
    private void replaceForms(ShapedRun run) {
        for (String form : FORMS) {
            if (!form.endsWith("2") && !form.endsWith("3") && !run.plan.lacks(form)) {
                return;
            }
        }
        Font font = run.font;
        String[] features = {"init", "medi", "fina", "isol"};
        Digits in = new Digits(ShapingData.FORMS);
        Map<String, Integer> formed = new HashMap<>();
        for (int c = 0x621; in.more(); c++) {
            for (int form = 0; form < 4; form++) {
                int other = in.next();
                int glyph = other == 0 ? 0 : font.glyph(c);
                int replaced = glyph == 0 ? 0 : font.glyph(other);
                if (replaced != 0 && replaced != glyph) {
                    formed.put(form + "+" + glyph, replaced);
                }
            }
        }
        for (int form = 0; form < 4; form++) {
            for (Glyph g : run.line) {
                Integer replaced = (g.mask & run.plan.mask(features[form])) == 0 || g.isMark() ? null : formed.get(form + "+" + g.id);
                if (replaced != null) {
                    g.id = replaced;
                    g.substituted = true;
                    font.gdef().classify(g, g.kind);
                }
            }
        }
        if (run.plan.mask("rlig") != 0) {
            joinForms(run, ShapingData.TRIPLES, true);
            joinForms(run, ShapingData.DOUBLES, true);
            joinForms(run, ShapingData.MARKS, false);
        }
    }

    /** Adds the forms of these characters, and the ligatures of those, if the font has no rules for that. */
    static void addForms(Font font, Set<Integer> characters) {
        Plan plan = new Plan(font, Script.ARABIC, List.of());
        if (plan.has("init") || plan.has("medi") || plan.has("fina") || plan.has("isol")) {
            return;
        }
        Digits in = new Digits(ShapingData.FORMS);
        for (int c = 0x621; in.more(); c++) {
            for (int form = 0; form < 4; form++) {
                int other = in.next();
                if (other != 0 && characters.contains(c)) {
                    characters.add(other);
                }
            }
        }
        for (String data : new String[]{ShapingData.TRIPLES, ShapingData.DOUBLES, ShapingData.MARKS}) {
            for (in = new Digits(data); in.more(); ) {
                boolean complete = true;
                for (int n = in.next(); n > 0; n--) {
                    complete &= characters.contains(in.next());
                }
                int ligature = in.next();
                if (complete) {
                    characters.add(ligature);
                }
            }
        }
    }

    private static void joinForms(ShapedRun run, String data, boolean passesMarks) {
        Digits in = new Digits(data);
        Map<Integer, List<int[]>> ligatures = new HashMap<>();
        while (in.more()) {
            int[] glyphs = new int[in.next() + 1];
            boolean complete = true;
            for (int i = 0; i < glyphs.length; i++) {
                glyphs[i] = run.font.glyph(in.next());
                complete &= glyphs[i] != 0;
            }
            if (complete) {
                ligatures.computeIfAbsent(glyphs[0], k -> new ArrayList<>()).add(glyphs);
            }
        }
        new Gsub(null, run.font.gdef()).join(run.line, ligatures, passesMarks, run.plan.mask("rlig"));
    }

    /** The feature for signs that span several letters has cut them in pieces, of which every second can be repeated. */
    private void recordStretched(ShapedRun run) {
        if (run.plan.mask("stch") == 0) {
            return;
        }
        for (Glyph g : run.line) {
            if (g.multiplied) {
                g.space = -(g.component % 2 == 1 ? REPEATED : FIXED);
                stretched = true;
            }
        }
    }

    @Override
    void finish(ShapedRun run) {
        if (!stretched) {
            return;
        }
        boolean leftwards = run.leftwards;
        List<Glyph> line = run.line;
        if (!leftwards) {
            Glyph.reverse(line, 0, line.size());
        }
        for (int i = line.size(); i > 0; i--) {
            if (line.get(i - 1).space >= 0) {
                continue;
            }
            int end = i;
            while (i > 0 && line.get(i - 1).space < 0) {
                i--;
            }
            stretch(run, i, end, leftwards);
            i++;
        }
        if (!leftwards) {
            Glyph.reverse(line, 0, line.size());
        }
    }

    private static boolean isWord(Glyph g) {
        return g.isIgnorable() || switch (g.category) {
            case 0, 3, 6, 7, 10, 11, 12, 13, 14, 15, 23, 24, 25, 26 -> true;
            default -> false;
        };
    }

    private static void stretch(ShapedRun run, int start, int end, boolean leftwards) {
        List<Glyph> line = run.line;
        int wanted = 0;
        for (int k = start; k > 0 && line.get(k - 1).space >= 0 && isWord(line.get(k - 1)); k--) {
            wanted += (int) line.get(k - 1).advance;
        }
        int fixed = 0;
        int repeated = 0;
        int count = 0;
        for (int k = start; k < end; k++) {
            int width = (int) run.font.advance(line.get(k).id);
            if (line.get(k).space == -FIXED) {
                fixed += width;
            } else {
                repeated += width;
                count++;
            }
        }
        int left = wanted - fixed;
        int copies = left > repeated && repeated > 0 ? left / repeated - 1 : 0;
        int overlap = 0;
        if (left - repeated * (copies + 1) > 0 && count > 0) {
            copies++;
            int excess = (copies + 1) * repeated - left;
            if (excess > 0) {
                overlap = excess / (copies * count);
                left = 0;
            }
        }
        copies = count == 0 ? 0 : Math.min(copies, Math.max(0, 256 - (end - start)) / count);
        int x = left / 2;
        for (int k = end - 1; k >= start; k--) {
            Glyph g = line.remove(k);
            int width = (int) run.font.advance(g.id);
            g.advance = 0;
            for (int n = 0; n < (g.space == -REPEATED ? copies + 1 : 1); n++) {
                Glyph copy = g.copy();
                if (leftwards) {
                    x += (n > 0 ? overlap : 0) - width;
                }
                copy.dx = x;
                line.add(k, copy);
                if (!leftwards) {
                    x += width - (n > 0 ? overlap : 0);
                }
            }
        }
    }
}
