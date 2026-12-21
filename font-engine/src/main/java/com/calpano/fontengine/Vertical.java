package com.calpano.fontengine;

import java.util.List;
import java.util.Map;

/**
 * How characters stand in lines that go from top to bottom: upright, or turned with the line, by Unicode's UAX #50.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Vertical {

    /** The feature for the shapes that glyphs have in vertical text. */
    static final String FEATURE = "vert";

    private static final int TURNED = 0;
    /** Upright if the font has a shape for vertical text, else turned: such as brackets. */
    private static final int TURNED_WITHOUT_FORM = 3;
    private static final Runs ORIENTATIONS = new Runs(UnicodeData.ORIENTATIONS);
    private static final String USUAL = "\u2013\u2014\u2025\u2026\u3001\u3002\u3008\u3009\u300A\u300B\u300C\u300D\u300E\u300F\u3010\u3011\u3014"
            + "\u3015\u3016\u3017\uFE4F\uFF01\uFF08\uFF09\uFF0C\uFF1A\uFF1B\uFF1F\uFF3B\uFF3D\uFF3F\uFF5B\uFF5D";
    private static final String FORMS = "\uFE32\uFE31\uFE30\uFE19\uFE11\uFE12\uFE3F\uFE40\uFE3D\uFE3E\uFE41\uFE42\uFE43\uFE44\uFE3B\uFE3C\uFE39"
            + "\uFE3A\uFE17\uFE18\uFE34\uFE15\uFE35\uFE36\uFE10\uFE13\uFE14\uFE16\uFE47\uFE48\uFE33\uFE37\uFE38";

    private Vertical() {
    }

    /** The character that is the shape of this one in vertical text, for fonts without a feature for it; or the same. */
    static int form(int c) {
        int i = c > 0xFFFF ? -1 : USUAL.indexOf((char) c);
        return i < 0 ? c : FORMS.charAt(i);
    }

    /** Whether a character stands upright in most fonts. */
    static boolean isUpright(int c) {
        return ORIENTATIONS.of(c) != TURNED;
    }

    /** For each {@code char} of the text, whether it stands upright. Marks and the like go with the character before. */
    static boolean[] upright(Font font, String text, Script[] scripts, List<String> languages) {
        boolean[] upright = new boolean[text.length()];
        for (int i = 0; i < upright.length; ) {
            int c = text.codePointAt(i);
            boolean follows = i > 0 && (Unicode.isMark(c) || Unicode.isIgnorable(c));
            int kind = ORIENTATIONS.of(c);
            boolean own = follows ? upright[i - 1]
                    : kind == TURNED_WITHOUT_FORM ? hasForm(font, c, scripts[i], languages) : kind != TURNED;
            for (int end = i + Character.charCount(c); i < end; i++) {
                upright[i] = own;
            }
        }
        return upright;
    }

    private static boolean hasForm(Font font, int c, Script script, List<String> languages) {
        ShapedRun run = new ShapedRun(font, script, ShapedRun.Way.DOWN, languages, Map.of());
        return run.plan.mask(FEATURE) == 0 ? form(c) != c && font.glyph(form(c)) != 0 : run.would(FEATURE, false, font.glyph(c));
    }

    /**
     * Puts the characters of an upright piece within text from right to left into the order in which they are seen: from
     * the last to the first, but each with its marks after it.
     */
    static void reverse(List<Glyph> line) {
        Glyph.reverse(line, 0, line.size());
        for (int i = 0; i < line.size(); ) {
            int end = i + 1;
            while (end < line.size() && line.get(end).cluster == line.get(i).cluster) {
                end++;
            }
            Glyph.reverse(line, i, end);
            i = end;
        }
    }
}
