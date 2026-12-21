package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which parts of a text go from right to left: the bidirectional algorithm of Unicode, UAX #9. */
final class Bidi {

    private static final int L = 0;
    private static final int R = 1;
    private static final int AL = 2;
    private static final int EN = 3;
    private static final int ES = 4;
    private static final int ET = 5;
    private static final int AN = 6;
    private static final int CS = 7;
    private static final int NSM = 8;
    private static final int BN = 9;
    private static final int B = 10;
    private static final int S = 11;
    private static final int WS = 12;
    private static final int ON = 13;
    private static final int LRE = 14;
    private static final int LRO = 15;
    private static final int RLE = 16;
    private static final int RLO = 17;
    private static final int PDF = 18;
    private static final int LRI = 19;
    private static final int RLI = 20;
    private static final int FSI = 21;
    private static final int PDI = 22;

    private static final int DEEPEST = 125;
    private static final int MOST_BRACKETS = 63;

    private static final Runs DIRECTIONS = new Runs(UnicodeData.DIRECTIONS);
    private static final Map<Integer, Integer> BRACKETS = new HashMap<>();

    static {
        Digits in = new Digits(UnicodeData.BRACKETS);
        int c = 0;
        while (in.more()) {
            int step = in.next();
            c += step >> 1;
            int other = c + in.signed();
            BRACKETS.put(c, (step & 1) == 1 ? other : -c);
        }
        BRACKETS.put(0x2329, 0x3009);
        BRACKETS.put(0x232A, -0x3009);
    }

    private final int[] types;
    private final int[] original;
    private final int[] characters;
    private final int[] levels;
    /** For the start of an isolated part its end, and the other way around, or -1. */
    private final int[] partner;

    private Bidi(int[] characters) {
        this.characters = characters;
        int n = characters.length;
        types = new int[n];
        original = new int[n];
        levels = new int[n];
        partner = new int[n];
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            original[i] = types[i] = DIRECTIONS.of(characters[i]);
            partner[i] = -1;
            if (isIsolate(types[i])) {
                open.add(i);
            } else if (types[i] == PDI && !open.isEmpty()) {
                partner[i] = open.remove(open.size() - 1);
                partner[partner[i]] = i;
            }
        }
    }

    /** For an opening bracket the closing one, for a closing one itself as a negative number; 0 for all else. */
    static int bracket(int c) {
        Integer b = BRACKETS.get(c);
        return b == null ? 0 : b;
    }

    /**
     * The level of each {@code char}: odd ones go from right to left, and each higher one is within the one below.
     *
     * @param base the level of the whole, 0 or 1, or -1 to take it from the first letter
     */
    static int[] levels(String text, int base) {
        int n = text.length();
        int[] result = new int[n];
        boolean plain = base != 1;
        for (int i = 0; i < n && plain; i++) {
            char c = text.charAt(i);
            plain = c < 0x590 || c >= 0x900 && c < 0x200E || c >= 0x2070 && c < 0xD800;
        }
        if (plain) {
            return result;
        }
        int[] characters = new int[n];
        int count = 0;
        for (int i = 0; i < n; i += Character.charCount(text.codePointAt(i))) {
            characters[count++] = text.codePointAt(i);
        }
        int[] all = new int[count];
        System.arraycopy(characters, 0, all, 0, count);
        int[] levels = levels(all, base);
        for (int i = 0, k = 0; k < count; k++) {
            for (int size = Character.charCount(all[k]); size > 0; size--) {
                result[i++] = levels[k];
            }
        }
        return result;
    }

    /** The same by character. */
    static int[] levels(int[] characters, int base) {
        Bidi bidi = new Bidi(characters);
        int level = base >= 0 ? base : bidi.first(0, characters.length) == R ? 1 : 0;
        bidi.explicit(level);
        int[] embedded = new int[characters.length];
        System.arraycopy(bidi.levels, 0, embedded, 0, embedded.length);
        for (List<Integer> sequence : bidi.sequences()) {
            bidi.resolve(sequence, level, embedded);
        }
        bidi.finish(level);
        return bidi.levels;
    }

    /** Pieces of a line in the order in which they are seen; the first number of each is its level. */
    static List<int[]> ordered(List<int[]> pieces) {
        List<int[]> result = new ArrayList<>(pieces);
        int highest = 0;
        for (int[] piece : pieces) {
            highest = Math.max(highest, piece[0]);
        }
        for (int level = highest; level > 0; level--) {
            for (int i = 0; i < result.size(); i++) {
                int end = i;
                while (end < result.size() && result.get(end)[0] >= level) {
                    end++;
                }
                for (int a = i, b = end - 1; a < b; a++, b--) {
                    result.set(a, result.set(b, result.get(a)));
                }
                i = Math.max(i, end - 1);
            }
        }
        return result;
    }

    private static boolean isIsolate(int type) {
        return type == LRI || type == RLI || type == FSI;
    }

    private static boolean isRemoved(int type) {
        return type == BN || type >= LRE && type <= PDF;
    }

    /** The direction of the first letter that is not in an isolated part: L, R, or -1. */
    private int first(int from, int to) {
        for (int i = from; i < to; i++) {
            int type = original[i];
            if (type == L) {
                return L;
            }
            if (type == R || type == AL) {
                return R;
            }
            if (isIsolate(type)) {
                if (partner[i] < 0) {
                    return -1;
                }
                i = partner[i];
            }
        }
        return -1;
    }

    /** The rules X1 to X8, for characters that say how the text goes. */
    private void explicit(int base) {
        List<int[]> stack = new ArrayList<>();
        stack.add(new int[]{base, ON, 0});
        int beyondIsolates = 0;
        int beyondEmbeddings = 0;
        int valid = 0;
        for (int i = 0; i < types.length; i++) {
            int type = types[i];
            int[] top = stack.get(stack.size() - 1);
            levels[i] = top[0];
            if (type >= LRE && type <= RLO || isIsolate(type)) {
                boolean isolate = isIsolate(type);
                boolean left = type == RLE || type == RLO || type == RLI
                        || type == FSI && first(i + 1, partner[i] < 0 ? types.length : partner[i]) == R;
                int next = left ? top[0] + 1 | 1 : top[0] + 2 & ~1;
                if (isolate && top[1] != ON) {
                    types[i] = top[1];
                }
                if (next <= DEEPEST && beyondIsolates == 0 && beyondEmbeddings == 0) {
                    valid += isolate ? 1 : 0;
                    stack.add(new int[]{next, type == LRO ? L : type == RLO ? R : ON, isolate ? 1 : 0});
                } else if (isolate) {
                    beyondIsolates++;
                } else if (beyondIsolates == 0) {
                    beyondEmbeddings++;
                }
            } else if (type == PDI) {
                if (beyondIsolates > 0) {
                    beyondIsolates--;
                } else if (valid > 0) {
                    beyondEmbeddings = 0;
                    while (stack.get(stack.size() - 1)[2] == 0) {
                        stack.remove(stack.size() - 1);
                    }
                    stack.remove(stack.size() - 1);
                    valid--;
                }
                top = stack.get(stack.size() - 1);
                levels[i] = top[0];
                if (top[1] != ON) {
                    types[i] = top[1];
                }
            } else if (type == PDF) {
                if (beyondIsolates == 0) {
                    if (beyondEmbeddings > 0) {
                        beyondEmbeddings--;
                    } else if (top[2] == 0 && stack.size() > 1) {
                        stack.remove(stack.size() - 1);
                    }
                }
            } else if (type == B) {
                levels[i] = base;
            } else if (type != BN && top[1] != ON) {
                types[i] = top[1];
            }
        }
    }

    /** Parts of one level that belong together, across the isolated parts within them. */
    private List<List<Integer>> sequences() {
        List<List<Integer>> runs = new ArrayList<>();
        int[] runOf = new int[types.length];
        int last = -1;
        for (int i = 0; i < types.length; i++) {
            if (isRemoved(original[i])) {
                continue;
            }
            if (last < 0 || levels[last] != levels[i]) {
                runs.add(new ArrayList<>());
            }
            runs.get(runs.size() - 1).add(i);
            runOf[i] = runs.size() - 1;
            last = i;
        }
        List<List<Integer>> result = new ArrayList<>();
        for (List<Integer> run : runs) {
            int start = run.get(0);
            if (original[start] == PDI && partner[start] >= 0) {
                continue;
            }
            List<Integer> sequence = new ArrayList<>(run);
            int end = sequence.get(sequence.size() - 1);
            while (isIsolate(original[end]) && partner[end] >= 0) {
                sequence.addAll(runs.get(runOf[partner[end]]));
                end = sequence.get(sequence.size() - 1);
            }
            result.add(sequence);
        }
        return result;
    }

    private static int toward(int level) {
        return (level & 1) == 1 ? R : L;
    }

    /** @param embedded the levels of all, before any were resolved */
    private void resolve(List<Integer> sequence, int base, int[] embedded) {
        int n = sequence.size();
        int level = embedded[sequence.get(0)];
        int before = sequence.get(0) - 1;
        while (before >= 0 && isRemoved(original[before])) {
            before--;
        }
        int end = sequence.get(n - 1);
        int after = end + 1;
        while (after < types.length && isRemoved(original[after])) {
            after++;
        }
        boolean open = isIsolate(original[end]) && partner[end] < 0;
        int sos = toward(Math.max(level, before < 0 ? base : embedded[before]));
        int eos = toward(Math.max(level, open || after == types.length ? base : embedded[after]));
        int[] t = new int[n];
        for (int i = 0; i < n; i++) {
            t[i] = types[sequence.get(i)];
        }
        weak(t, sos);
        brackets(t, sequence, sos, level);
        neutral(t, sos, eos, level);
        for (int i = 0; i < n; i++) {
            levels[sequence.get(i)] += (level & 1) == 0 ? t[i] == R ? 1 : t[i] == L ? 0 : 2 : t[i] == R ? 0 : 1;
        }
    }

    /** The rules W1 to W7, for numbers and what is around them. */
    private static void weak(int[] t, int sos) {
        int n = t.length;
        int previous = sos;
        for (int i = 0; i < n; i++) {
            if (t[i] == NSM) {
                t[i] = isIsolate(previous) || previous == PDI ? ON : previous;
            }
            previous = t[i];
        }
        int strong = sos;
        for (int i = 0; i < n; i++) {
            if (t[i] == EN && strong == AL) {
                t[i] = AN;
            } else if (t[i] == L || t[i] == R || t[i] == AL) {
                strong = t[i];
            }
        }
        for (int i = 0; i < n; i++) {
            t[i] = t[i] == AL ? R : t[i];
        }
        for (int i = 1; i + 1 < n; i++) {
            if (t[i - 1] == t[i + 1] && (t[i] == ES && t[i - 1] == EN || t[i] == CS && (t[i - 1] == EN || t[i - 1] == AN))) {
                t[i] = t[i - 1];
            }
        }
        for (int i = 0; i < n; i++) {
            if (t[i] == ET) {
                int end = i;
                while (end < n && t[end] == ET) {
                    end++;
                }
                boolean number = i > 0 && t[i - 1] == EN || end < n && t[end] == EN;
                for (int k = i; k < end; k++) {
                    t[k] = number ? EN : ET;
                }
                i = end - 1;
            }
        }
        strong = sos;
        for (int i = 0; i < n; i++) {
            if (t[i] == ES || t[i] == ET || t[i] == CS) {
                t[i] = ON;
            } else if (t[i] == EN && strong == L) {
                t[i] = L;
            } else if (t[i] == L || t[i] == R) {
                strong = t[i];
            }
        }
    }

    private static int strong(int type) {
        return type == EN || type == AN || type == R ? R : type == L ? L : -1;
    }

    /** The rule N0: brackets go with what is within them. */
    private void brackets(int[] t, List<Integer> sequence, int sos, int level) {
        List<int[]> pairs = new ArrayList<>();
        List<int[]> stack = new ArrayList<>();
        for (int i = 0; i < t.length; i++) {
            int bracket = t[i] == ON ? bracket(characters[sequence.get(i)]) : 0;
            if (bracket > 0) {
                if (stack.size() == MOST_BRACKETS) {
                    return;
                }
                stack.add(new int[]{bracket, i});
            }
            for (int k = stack.size() - 1; k >= 0 && bracket < 0; k--) {
                if (stack.get(k)[0] == -bracket) {
                    pairs.add(new int[]{stack.get(k)[1], i});
                    while (stack.size() > k) {
                        stack.remove(stack.size() - 1);
                    }
                    break;
                }
            }
        }
        pairs.sort((a, b) -> a[0] - b[0]);
        int own = toward(level);
        for (int[] pair : pairs) {
            boolean same = false;
            boolean other = false;
            for (int i = pair[0] + 1; i < pair[1]; i++) {
                int strong = strong(t[i]);
                same |= strong == own;
                other |= strong >= 0 && strong != own;
            }
            int direction = -1;
            if (same) {
                direction = own;
            } else if (other) {
                direction = sos;
                for (int i = pair[0] - 1; i >= 0; i--) {
                    if (strong(t[i]) >= 0) {
                        direction = strong(t[i]);
                        break;
                    }
                }
            }
            for (int k = 0; k < 2 && direction >= 0; k++) {
                t[pair[k]] = direction;
                for (int i = pair[k] + 1; i < t.length && original[sequence.get(i)] == NSM; i++) {
                    t[i] = direction;
                }
            }
        }
    }

    /** The rules N1 and N2: what is between text of one direction has that, and otherwise that of the level. */
    private static void neutral(int[] t, int sos, int eos, int level) {
        int n = t.length;
        for (int i = 0; i < n; i++) {
            if (strong(t[i]) >= 0) {
                continue;
            }
            int end = i;
            while (end < n && strong(t[end]) < 0) {
                end++;
            }
            int before = i == 0 ? sos : strong(t[i - 1]);
            int after = end == n ? eos : strong(t[end]);
            for (int k = i; k < end; k++) {
                t[k] = before == after ? before : toward(level);
            }
            i = end - 1;
        }
    }

    /** The rule L1, for spaces at the end; and levels for characters that have none of their own. */
    private void finish(int base) {
        boolean end = true;
        for (int i = types.length - 1; i >= 0; i--) {
            int type = original[i];
            if (type == B || type == S) {
                end = true;
                levels[i] = base;
            } else if (type == WS || isIsolate(type) || type == PDI) {
                levels[i] = end ? base : levels[i];
            } else if (!isRemoved(type)) {
                end = false;
            }
        }
        for (int i = 0; i < types.length; i++) {
            if (isRemoved(original[i])) {
                levels[i] = i == 0 ? base : levels[i - 1];
            }
        }
    }
}
