package com.calpano.fontengine;

import java.util.Set;

/**
 * Hebrew, for whose letters with points old fonts have characters that Unicode does not compose anymore.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class HebrewShaper extends ScriptShaper {

    /** Letter, point, and both in one. */
    private static final String COMPOSED = "\u05D9\u05B4\uFB1D\u05F2\u05B7\uFB1F\u05D0\u05B7\uFB2E\u05D0\u05B8\uFB2F"
            + "\u05D5\u05B9\uFB4B\uFB2A\u05BC\uFB2C\uFB2B\u05BC\uFB2D\u05D1\u05BF\uFB4C\u05DB\u05BF\uFB4D\u05E4\u05BF\uFB4E"
            + "\u05E9\u05C1\uFB2A\uFB49\u05C1\uFB2C\u05E9\u05C2\uFB2B\uFB49\u05C2\uFB2D";
    private static final int DAGESH = 0x5BC;

    private static int withDagesh(int letter) {
        boolean none = letter == 0x5D7 || letter == 0x5DD || letter == 0x5DF || letter == 0x5E2 || letter == 0x5E5;
        return none ? 0 : 0xFB30 + letter - 0x5D0;
    }

    /** Adds what these characters may be composed to. */
    static void addForms(Set<Integer> characters) {
        for (int c = 0x5D0; c <= 0x5EA; c++) {
            if (characters.contains(c) && characters.contains(DAGESH) && withDagesh(c) != 0) {
                characters.add(withDagesh(c));
            }
        }
        for (int i = 0; i < 2 * COMPOSED.length(); i += 3) {
            int k = i % COMPOSED.length();
            if (characters.contains((int) COMPOSED.charAt(k)) && characters.contains((int) COMPOSED.charAt(k + 1))) {
                characters.add((int) COMPOSED.charAt(k + 2));
            }
        }
    }

    @Override
    int composed(ShapedRun run, int a, int b) {
        int c = Unicode.composed(a, b);
        if (c != 0 || run.plan.mask("mark") != 0) {
            return c;
        }
        if (b == DAGESH && a >= 0x5D0 && a <= 0x5EA) {
            return withDagesh(a);
        }
        for (int i = 0; i < COMPOSED.length(); i += 3) {
            if (COMPOSED.charAt(i) == a && COMPOSED.charAt(i + 1) == b) {
                return COMPOSED.charAt(i + 2);
            }
        }
        return 0;
    }

    @Override
    void reorderMarks(ShapedRun run, int start, int end) {
        for (int i = start + 2; i < end; i++) {
            int first = run.line.get(i - 2).order;
            int second = run.line.get(i - 1).order;
            int third = run.line.get(i).order;
            if ((first == 20 || first == 21) && (second == 22 || second == 23) && (third == 25 || third == 220)) {
                Glyph.merge(run.line, i - 1, i + 1);
                Glyph.move(run.line, i, i - 1);
                return;
            }
        }
    }

    @Override
    String positioningScript() {
        return "hebr";
    }
}
