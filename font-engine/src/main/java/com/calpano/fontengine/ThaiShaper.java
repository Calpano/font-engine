package com.calpano.fontengine;

import java.util.List;
import java.util.Set;

/**
 * Thai and Lao, where one vowel goes over the letter and beside it; and old fonts of Thai have marks in several places.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class ThaiShaper extends ScriptShaper {

    private static final int SARA_AM = 0xE33;
    private static final int NIKHAHIT = 0xE4D;
    private static final int OTHER = 4;

    /** Takes the lower part of a letter away. */
    private static final int SHORTEN = 4;

    /** Marks further down, further down and left, further left, and letters without lower part: the character, the one instead
     * of it in fonts for Windows, and the one in those for Mac. */
    private static final String[] MOVED = {"",
            "\u0E48\uF70A\uF88B\u0E49\uF70B\uF88E\u0E4A\uF70C\uF891\u0E4B\uF70D\uF894\u0E4C\uF70E\uF897\u0E38\uF718\uF89B"
                    + "\u0E39\uF719\uF89C\u0E3A\uF71A\uF89D",
            "\u0E48\uF705\uF88C\u0E49\uF706\uF88F\u0E4A\uF707\uF892\u0E4B\uF708\uF895\u0E4C\uF709\uF898",
            "\u0E48\uF713\uF88A\u0E49\uF714\uF88D\u0E4A\uF715\uF890\u0E4B\uF716\uF893\u0E4C\uF717\uF896\u0E31\uF710\uF884"
                    + "\u0E34\uF701\uF885\u0E35\uF702\uF886\u0E36\uF703\uF887\u0E37\uF704\uF888\u0E47\uF712\uF889\u0E4D\uF711\uF899",
            "\u0E0D\uF70F\uF89A\u0E10\uF700\uF89E"};

    /** By letter (usual, high, with a removable lower part, with a fixed one, and others): the state over and under it. */
    private static final int[] ABOVE = {0, 1, 0, 0, 3};
    private static final int[] BELOW = {0, 0, 1, 2, 2};
    /** By state, and by mark (over the letter, under it, tone): what to do, times ten, and the next state. */
    private static final int[][] ABOVE_NEXT = {{3, 0, 13}, {32, 1, 22}, {3, 2, 33}, {3, 3, 3}};
    private static final int[][] BELOW_NEXT = {{0, 2, 0}, {1, 42, 1}, {2, 12, 2}};

    @Override
    boolean placesItself() {
        return false;
    }

    private static boolean isAbove(int c) {
        int thai = c & ~0x80;
        return thai >= 0xE34 && thai <= 0xE37 || thai >= 0xE47 && thai <= 0xE4E || thai == 0xE31 || thai == 0xE3B;
    }

    @Override
    void prepare(ShapedRun run) {
        List<Glyph> line = run.line;
        for (int i = 0; i < line.size(); i++) {
            Glyph beside = line.get(i);
            if ((beside.character & ~0x80) != SARA_AM) {
                continue;
            }
            Glyph over = beside.copy();
            over.character += NIKHAHIT - SARA_AM;
            over.category = Unicode.NONSPACING_MARK;
            over.order = 0;
            over.continuation = true;
            beside.character--;
            int start = i;
            while (start > 0 && isAbove(line.get(start - 1).character)) {
                start--;
            }
            line.add(start, over);
            i++;
            Glyph.merge(line, Math.max(0, start - 1), i + 1);
        }
        if (run.script == Script.THAI && !run.plan.gsub.known()) {
            moveMarks(run);
        }
    }

    /** Adds what these characters may become. */
    static void addForms(Set<Integer> characters) {
        for (int c = SARA_AM; c <= SARA_AM + 0x80; c += 0x80) {
            if (characters.contains(c)) {
                characters.add(c - 1);
                characters.add(c + NIKHAHIT - SARA_AM);
            }
        }
        for (String moved : MOVED) {
            for (int i = 0; i < moved.length(); i += 3) {
                if (characters.contains((int) moved.charAt(i))) {
                    characters.add((int) moved.charAt(i + 1));
                    characters.add((int) moved.charAt(i + 2));
                }
            }
        }
    }

    private static int letter(int c) {
        return c == 0xE1B || c == 0xE1D || c == 0xE1F ? 1 : c == 0xE0D || c == 0xE10 ? 2 : c == 0xE0E || c == 0xE0F ? 3
                : c >= 0xE01 && c <= 0xE2E ? 0 : OTHER;
    }

    private static int mark(int c) {
        return c == 0xE31 || c >= 0xE34 && c <= 0xE37 || c == 0xE47 || c == 0xE4D || c == 0xE4E ? 0
                : c >= 0xE38 && c <= 0xE3A ? 1 : c >= 0xE48 && c <= 0xE4C ? 2 : -1;
    }

    private static void moveMarks(ShapedRun run) {
        int above = ABOVE[OTHER];
        int below = BELOW[OTHER];
        Glyph base = null;
        for (Glyph g : run.line) {
            int mark = mark(g.character);
            if (mark < 0) {
                above = ABOVE[letter(g.character)];
                below = BELOW[letter(g.character)];
                base = g;
                continue;
            }
            int over = ABOVE_NEXT[above][mark];
            int under = BELOW_NEXT[below][mark];
            above = over % 10;
            below = under % 10;
            int action = over >= 10 ? over / 10 : under / 10;
            Glyph changed = action == SHORTEN ? base : g;
            String moved = MOVED[action];
            for (int k = 0; k < moved.length(); k += 3) {
                if (changed != null && moved.charAt(k) == changed.character) {
                    int c = run.font.glyph(moved.charAt(k + 1)) != 0 ? moved.charAt(k + 1) : moved.charAt(k + 2);
                    changed.character = run.font.glyph(c) != 0 ? c : changed.character;
                    break;
                }
            }
        }
    }
}
