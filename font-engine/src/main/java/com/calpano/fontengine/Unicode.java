package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What shaping has to know of characters. */
final class Unicode {

    static final int FORMAT = 2;
    static final int LOWERCASE = 5;
    static final int MODIFIER_LETTER = 6;
    static final int OTHER_LETTER = 7;
    static final int UPPERCASE = 9;
    static final int SPACING_MARK = 10;
    static final int ENCLOSING_MARK = 11;
    static final int NONSPACING_MARK = 12;
    static final int DIGIT = 13;
    static final int MODIFIER_SYMBOL = 25;
    static final int SPACE = 29;

    static final int NON_JOINER = 0x200C;
    static final int JOINER = 0x200D;
    static final int GRAPHEME_JOINER = 0x34F;
    static final int DOTTED_CIRCLE = 0x25CC;

    private static final int SYLLABLES = 0xAC00;
    private static final int LEADING = 0x1100;
    private static final int VOWEL = 0x1161;
    private static final int TRAILING = 0x11A7;
    private static final int VOWELS = 21;
    private static final int TRAILINGS = 28;

    private static final Runs CATEGORIES = new Runs(UnicodeData.CATEGORIES);
    private static final Runs CLASSES = new Runs(UnicodeData.CLASSES);
    private static final Runs SCRIPTS = new Runs(UnicodeData.SCRIPTS);
    private static final Runs PICTURES = new Runs(UnicodeData.PICTURES);
    private static final Script[] ALL = Script.values();
    private static final Map<Integer, int[]> DECOMPOSED = new HashMap<>();
    private static final Map<String, Integer> COMPOSED = new HashMap<>();
    private static final Map<Integer, Integer> MIRRORED = new HashMap<>();

    static {
        Digits pairs = new Digits(UnicodeData.PAIRS);
        int c = 0;
        int first = 0;
        while (pairs.more()) {
            int step = pairs.next();
            c += step >> 1;
            first += pairs.signed();
            int second = pairs.next();
            DECOMPOSED.put(c, new int[]{first, second});
            if ((step & 1) == 1) {
                COMPOSED.put(first + "+" + second, c);
            }
        }
        Digits mirrored = new Digits(UnicodeData.MIRRORED);
        c = 0;
        while (mirrored.more()) {
            c += mirrored.next();
            MIRRORED.put(c, c + mirrored.signed());
        }
    }

    private Unicode() {
    }

    /** The general category, by its place among the two-letter names of all, in the order of the alphabet. */
    static int category(int c) {
        return CATEGORIES.of(c);
    }

    static boolean isMark(int c) {
        return isMarkCategory(category(c));
    }

    static boolean isMarkCategory(int category) {
        return category >= SPACING_MARK && category <= NONSPACING_MARK;
    }

    static boolean isLetterCategory(int category) {
        return category >= LOWERCASE && category <= UPPERCASE;
    }

    /** By which marks on one letter are ordered; 0 for all that is no mark. */
    static int combiningClass(int c) {
        return CLASSES.of(c);
    }

    /** As {@link #combiningClass}, with the order changed where fonts need another one. */
    static int order(int c) {
        if (c == 0x1A60 || c == 0xFC6) {
            return 254;
        }
        if (c == 0xF39) {
            return 127;
        }
        int order = combiningClass(c);
        return switch (order) {
            case 10 -> 22;
            case 11 -> 15;
            case 12 -> 16;
            case 13 -> 17;
            case 14 -> 23;
            case 15 -> 18;
            case 16 -> 19;
            case 17 -> 20;
            case 18 -> 21;
            case 19 -> 14;
            case 20 -> 24;
            case 21 -> 12;
            case 22 -> 25;
            case 23 -> 13;
            case 24 -> 10;
            case 25 -> 11;
            case 27, 28, 29, 30, 31, 32 -> order + 1;
            case 33 -> 27;
            case 84 -> 4;
            case 91 -> 5;
            case 103 -> 3;
            case 130 -> 132;
            case 132 -> 131;
            default -> order;
        };
    }

    /** Null for characters that go with any script, such as digits. */
    static Script script(int c) {
        int script = SCRIPTS.of(c);
        return script == 0 ? null : ALL[script - 1];
    }

    /** Whether it is a picture that a joiner can make one with others. */
    static boolean isPicture(int c) {
        return PICTURES.of(c) == 1;
    }

    /** What it looks like in text from right to left; most characters are their own mirror image. */
    static int mirrored(int c) {
        Integer m = MIRRORED.get(c);
        return m == null ? c : m;
    }

    /** The two characters this one consists of, the second 0 if there is only one; or null. */
    static int[] decomposed(int c) {
        int syllable = c - SYLLABLES;
        if (syllable >= 0 && syllable < 19 * VOWELS * TRAILINGS) {
            int last = syllable % TRAILINGS;
            return last != 0 ? new int[]{c - last, TRAILING + last}
                    : new int[]{LEADING + syllable / (VOWELS * TRAILINGS), VOWEL + syllable / TRAILINGS % VOWELS};
        }
        return DECOMPOSED.get(c);
    }

    /** 0 if there is none. */
    static int composed(int a, int b) {
        if (a >= LEADING && a < LEADING + 19 && b >= VOWEL && b < VOWEL + VOWELS) {
            return SYLLABLES + ((a - LEADING) * VOWELS + b - VOWEL) * TRAILINGS;
        }
        if (a >= SYLLABLES && a <= 0xD7A3 && (a - SYLLABLES) % TRAILINGS == 0 && b > TRAILING && b < TRAILING + TRAILINGS) {
            return a + b - TRAILING;
        }
        Integer c = COMPOSED.get(a + "+" + b);
        return c == null ? 0 : c;
    }

    /** Adds all characters that can be composed of those in the set. */
    static void compose(Set<Integer> set) {
        for (int before = 0; before != set.size(); ) {
            before = set.size();
            List<Integer> all = new ArrayList<>(set);
            for (int a : all) {
                for (int b : all) {
                    int c = composed(a, b);
                    if (c != 0) {
                        set.add(c);
                    }
                }
            }
        }
    }

    static boolean isVariationSelector(int c) {
        return c >= 0xFE00 && c <= 0xFE0F || c >= 0xE0100 && c <= 0xE01EF;
    }

    static boolean isMongolianSelector(int c) {
        return c >= 0x180B && c <= 0x180D || c == 0x180F;
    }

    /** Whether two of these are a flag. */
    static boolean isRegional(int c) {
        return c >= 0x1F1E6 && c <= 0x1F1FF;
    }

    /** Characters that are not seen, even if the font has no glyph for them. */
    static boolean isIgnorable(int c) {
        return c == 0xAD || c == GRAPHEME_JOINER || c == 0x61C || c == 0x17B4 || c == 0x17B5 || c >= 0x180B && c <= 0x180F
                || c >= 0x200B && c <= 0x200F || c >= 0x202A && c <= 0x202E || c >= 0x2060 && c <= 0x206F
                || c >= 0xFE00 && c <= 0xFE0F || c == 0xFEFF || c >= 0xFFF0 && c <= 0xFFF8 || c >= 0x1D173 && c <= 0x1D17A
                || c >= 0xE0000 && c <= 0xE0FFF;
    }
}
