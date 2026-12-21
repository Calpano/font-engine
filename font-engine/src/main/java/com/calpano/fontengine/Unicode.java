package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What shaping has to know of characters. */
final class Unicode {

    private static final int[][] MARKS = parsed(UnicodeData.MARKS);
    private static final int[][] SPACING = parsed(UnicodeData.SPACING);
    private static final int[][] SCRIPTS = parsed(UnicodeData.SCRIPTS);
    private static final Map<Integer, int[]> DECOMPOSED = new HashMap<>();
    private static final Map<String, Integer> COMPOSED = new HashMap<>();

    static {
        for (int[] pair : parsed(UnicodeData.PAIRS)) {
            DECOMPOSED.put(pair[0], pair);
            if (pair[3] == 1) {
                COMPOSED.put(pair[1] + "+" + pair[2], pair[0]);
            }
        }
    }

    private Unicode() {
    }

    private static int[][] parsed(String data) {
        List<int[]> rows = new ArrayList<>();
        int[] row = new int[4];
        int column = 0;
        int value = 0;
        for (int i = 0; i <= data.length(); i++) {
            char c = i < data.length() ? data.charAt(i) : ' ';
            if (c == '.' || c == ' ') {
                row[column++] = value;
                value = 0;
                if (c == ' ') {
                    rows.add(row);
                    row = new int[4];
                    column = 0;
                }
            } else {
                value = value * 16 + (c <= '9' ? c - '0' : c - 'a' + 10);
            }
        }
        int[][] result = new int[rows.size()][];
        for (int i = 0; i < result.length; i++) {
            result[i] = rows.get(i);
        }
        return result;
    }

    /** The third number of the range that has the character, or -1. */
    private static int find(int[][] ranges, int c) {
        int low = 0;
        int high = ranges.length;
        while (low < high) {
            int mid = low + high >> 1;
            if (c > ranges[mid][1]) {
                low = mid + 1;
            } else if (c < ranges[mid][0]) {
                high = mid;
            } else {
                return ranges[mid][2];
            }
        }
        return -1;
    }

    static boolean isMark(int c) {
        return find(MARKS, c) >= 0;
    }

    /** Whether it is a mark that goes over or under a letter, not around it or beside it. */
    static boolean isNonspacing(int c) {
        return isMark(c) && find(SPACING, c) < 0;
    }

    /** By which marks on one letter are ordered; 0 for all that is no mark. */
    static int combiningClass(int c) {
        return Math.max(0, find(MARKS, c));
    }

    /** Null for characters that go with any script, such as digits, and for scripts not known here. */
    static Script script(int c) {
        return switch (find(SCRIPTS, c)) {
            case 1 -> Script.LATIN;
            case 2 -> Script.GREEK;
            case 3 -> Script.CYRILLIC;
            default -> null;
        };
    }

    /** At index 1 and 2, the characters this one consists of, the second 0 if there is only one; or null. */
    static int[] decomposed(int c) {
        return DECOMPOSED.get(c);
    }

    /** 0 if there is none. */
    static int composed(int a, int b) {
        Integer c = COMPOSED.get(a + "+" + b);
        return c == null ? 0 : c;
    }

    /** Adds all characters that can be composed of those in the set. */
    static void compose(Set<Integer> set) {
        for (int before = 0; before != set.size(); ) {
            before = set.size();
            List<Integer> all = List.copyOf(set);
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

    /** Characters that are not seen, even if the font has no glyph for them. */
    static boolean isIgnorable(int c) {
        return c == 0xAD || c == 0x34F || c == 0x61C || c >= 0x200B && c <= 0x200F || c >= 0x202A && c <= 0x202E
                || c >= 0x2060 && c <= 0x206F || c == 0xFEFF || isVariationSelector(c);
    }
}
