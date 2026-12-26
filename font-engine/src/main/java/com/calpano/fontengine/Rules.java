package com.calpano.fontengine;

import com.calpano.fontengine.Layout.Lookup;

import java.util.List;

/**
 * Applies lookups to a line of glyphs. Which glyphs a lookup passes over, and rules that depend on what is before and
 * after, are the same for both tables; where the specification is silent, this does what HarfBuzz does.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
abstract class Rules {

    private static final int DEEPEST = 64;
    private static final int LONGEST = 64;
    /** How many steps a line may take per glyph, against fonts that never end. */
    private static final int EFFORT = 4096;

    final Layout layout;
    final Gdef gdef;
    List<Glyph> line;
    /** Where we are in the line. */
    int at;
    Lookup lookup;
    /** For which glyphs the lookup is, and how. */
    Plan.Step step;
    /** Only asks whether a rule would be applied to these glyphs, if they were all there is. */
    private int[] trial;
    /** In that case, only counts rules that do not look at what is around. */
    private boolean bare;
    private int depth;
    private int effort;

    /** Where the glyphs are that a rule matched, and where the match ends. */
    final int[] matched = new int[LONGEST + 1];
    int matchEnd;

    Rules(Layout layout, Gdef gdef) {
        this.layout = layout;
        this.gdef = gdef;
    }

    /** Applies the part of a lookup at {@link #at}, and moves on if it fits. */
    abstract boolean apply(int type, Bytes part);

    abstract boolean isBackwards(int type);

    final void run(List<Glyph> glyphs, List<Plan.Step> steps) {
        line = glyphs;
        effort = EFFORT * (glyphs.size() + 16);
        for (Plan.Step next : steps) {
            lookup = layout.lookup(next.lookup);
            step = next;
            if (lookup == null) {
                continue;
            }
            Starts starts = lookup.starts(line.size());
            if (isBackwards(lookup.type())) {
                for (at = line.size() - 1; at >= 0; at--) {
                    applyHere(starts);
                }
            } else {
                at = 0;
                while (at < line.size()) {
                    if (!applyHere(starts)) {
                        at++;
                    }
                }
            }
        }
    }

    /** @param starts of the lookup, or null */
    private boolean applyHere(Starts starts) {
        Glyph g = line.get(at);
        return (starts == null || starts.may(g.id)) && (g.mask & step.mask) != 0 && counts(g, lookup.flags()) && applyParts();
    }

    private boolean applyParts() {
        if (--effort < 0) {
            return false;
        }
        List<Bytes> parts = lookup.parts();
        Starts starts = lookup.starts(1);
        int glyph = here();
        for (int i = 0; i < parts.size(); i++) {
            if ((starts == null || starts.may(i, glyph)) && apply(lookup.type(), parts.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether one of the lookups would do something with these glyphs. */
    final boolean would(List<Plan.Step> steps, int[] glyphs, boolean withoutContext) {
        trial = glyphs;
        bare = withoutContext;
        effort = EFFORT;
        boolean found = false;
        for (int i = 0; i < steps.size() && !found; i++) {
            lookup = layout.lookup(steps.get(i).lookup);
            found = lookup != null && applyParts();
        }
        trial = null;
        return found;
    }

    /** Whether it is only asked if the first glyph, which is known to fit, is all that the rule replaces. */
    final boolean isTrial() {
        return trial != null;
    }

    final boolean isTrialOfOne() {
        return trial.length == 1;
    }

    /** The glyph we are at. */
    final int here() {
        return trial != null ? trial[0] : line.get(at).id;
    }

    /** Whether a lookup with these flags sees the glyph. */
    final boolean counts(Glyph g, int flags) {
        if ((g.kind & flags & 0xE) != 0) {
            return false;
        }
        if (g.isMark()) {
            if ((flags & 0x10) != 0) {
                return gdef.inMarkSet(lookup.markSet(), g.id);
            }
            if ((flags & 0xFF00) != 0) {
                return flags >> 8 == g.markClass;
            }
        }
        return true;
    }

    /** What a rule asks of a glyph. */
    interface Test {
        boolean fits(int glyph);
    }

    /**
     * The next glyph from {@code from} in the direction of {@code step} that the lookup sees, or -1 if there is none, or
     * it does not fit. Invisible characters are passed over unless asked for.
     *
     * @param test    null if any will do
     * @param context whether it is only looked at, and not itself part of what is replaced
     */
    final int next(int from, int direction, Test test, boolean context) {
        int syllable = step.syllable && !positions() ? line.get(at).syllable : 0;
        for (int i = from + direction; i >= 0 && i < line.size(); i += direction) {
            Glyph g = line.get(i);
            if (!counts(g, lookup.flags())) {
                continue;
            }
            boolean maybe = passes(g, context);
            boolean seen = (context || (g.mask & step.mask) != 0) && (syllable == 0 || syllable == g.syllable);
            if (seen && (test == null ? !maybe : test.fits(g.id))) {
                return i;
            }
            if (!maybe) {
                return -1;
            }
        }
        return -1;
    }

    /** Whether it is one of the invisible characters that are only seen by rules that ask for them. */
    final boolean passes(Glyph g, boolean context) {
        return g.isIgnorable()
                && (!g.isNonJoiner() || positions() || context && step.passesNonJoiner)
                && (!g.isJoiner() || context || step.passesJoiner)
                && (!g.hidden || positions());
    }

    /** Whether this moves glyphs, and does not replace them. */
    abstract boolean positions();

    /** Matches glyphs from {@link #at} on, the first of which is known to fit; {@code tests} are for those after it. */
    final boolean matches(int count, Tests tests) {
        if (count > LONGEST || count < 1) {
            return false;
        }
        if (trial != null) {
            boolean fits = count == trial.length;
            for (int i = 1; i < count && fits; i++) {
                fits = tests.test(i).fits(trial[i]);
            }
            return fits;
        }
        Glyph first = line.get(at);
        boolean firstHangs = first.ligature != 0 && first.component != 0;
        boolean free = false;
        matched[0] = at;
        int here = at;
        for (int i = 1; i < count; i++) {
            here = next(here, 1, tests.test(i), false);
            if (here < 0) {
                return false;
            }
            Glyph g = line.get(here);
            if (firstHangs) {
                if (!free && (g.ligature != first.ligature || g.component != first.component)) {
                    free = isLigaturePassed(first.ligature);
                    if (!free) {
                        return false;
                    }
                }
            } else if (g.ligature != 0 && g.component != 0 && g.ligature != first.ligature) {
                return false;
            }
            matched[i] = here;
        }
        matchEnd = here + 1;
        return true;
    }

    /** Whether the lookup does not see the ligature on which the glyph we are at hangs. */
    private boolean isLigaturePassed(int ligature) {
        for (int i = at - 1; i >= 0 && line.get(i).ligature == ligature; i--) {
            if (line.get(i).component == 0) {
                return !counts(line.get(i), lookup.flags());
            }
        }
        return false;
    }

    interface Tests {
        Test test(int i);
    }

    private boolean around(int from, int step, int count, Tests tests) {
        if (trial != null) {
            return !bare || count == 0;
        }
        int here = from;
        for (int i = 0; i < count; i++) {
            here = next(here, step, tests.test(i), true);
            if (here < 0) {
                return false;
            }
        }
        return true;
    }

    /** Rules by glyphs, by classes, or by one set of glyphs for each place; with a look around, or without. */
    final boolean contextual(Bytes in, boolean chained) {
        int glyph = here();
        int format = in.u16(0);
        if (format == 3) {
            return chained ? chainedSets(in, glyph) : plainSets(in, glyph);
        }
        int covered = Coverage.index(in.ref16(2), glyph);
        if (covered < 0) {
            return false;
        }
        boolean classes = format == 2;
        Bytes before = classes && chained ? in.ref16(4) : null;
        Bytes own = classes ? in.ref16(chained ? 6 : 4) : null;
        Bytes after = classes && chained ? in.ref16(8) : null;
        int list = !classes ? 4 : chained ? 10 : 6;
        int set = classes ? Coverage.classOf(own, glyph) : covered;
        Bytes rules = set < in.u16(list) ? in.ref16(list + 2 + 2 * set) : null;
        int n = rules == null ? 0 : rules.u16(0);
        for (int i = 0; i < n; i++) {
            Bytes rule = rules.from(rules.u16(2 + 2 * i));
            if (chained ? chainedRule(rule, classes, before, own, after) : plainRule(rule, classes, own)) {
                return true;
            }
        }
        return false;
    }

    /** Tests for the glyphs or classes listed from {@code list} on. */
    private static Tests listed(Bytes in, int list, boolean byClass, Bytes classes) {
        return i -> {
            int wanted = in.u16(list + 2 * i);
            return byClass ? g -> Coverage.classOf(classes, g) == wanted : g -> g == wanted;
        };
    }

    private static Tests sets(Bytes in, int list) {
        return i -> {
            Bytes set = in.ref16(list + 2 * i);
            return g -> Coverage.index(set, g) >= 0;
        };
    }

    private boolean plainRule(Bytes rule, boolean byClass, Bytes classes) {
        int count = rule.u16(0);
        return matches(count, listed(rule, 2, byClass, classes))
                && applied(count, rule, 4 + 2 * (count - 1), rule.u16(2));
    }

    private boolean chainedRule(Bytes rule, boolean byClass, Bytes before, Bytes own, Bytes after) {
        int back = rule.u16(0);
        int input = 2 + 2 * back;
        int count = rule.u16(input);
        int ahead = input + 2 * Math.max(count, 1);
        int records = ahead + 2 + 2 * rule.u16(ahead);
        return matches(count, listed(rule, input, byClass, own))
                && around(at, -1, back, listed(rule, 2, byClass, before))
                && around(matchEnd - 1, 1, rule.u16(ahead), listed(rule, ahead + 2, byClass, after))
                && applied(count, rule, records + 2, rule.u16(records));
    }

    private boolean plainSets(Bytes in, int glyph) {
        int count = in.u16(2);
        return count > 0 && Coverage.index(in.ref16(6), glyph) >= 0
                && matches(count, sets(in, 6)) && applied(count, in, 6 + 2 * count, in.u16(4));
    }

    private boolean chainedSets(Bytes in, int glyph) {
        int back = in.u16(2);
        int input = 4 + 2 * back;
        int count = in.u16(input);
        int ahead = input + 2 + 2 * count;
        int records = ahead + 2 + 2 * in.u16(ahead);
        return count > 0 && Coverage.index(in.ref16(input + 2), glyph) >= 0
                && matches(count, sets(in, input + 2))
                && around(at, -1, back, sets(in, 4))
                && around(matchEnd - 1, 1, in.u16(ahead), sets(in, ahead + 2))
                && applied(count, in, records + 2, in.u16(records));
    }

    /** Whether the glyphs before and after fit, for the rule that goes backwards. */
    final boolean surrounded(Bytes in, int back, int backList, int ahead, int aheadList) {
        return around(at, -1, back, sets(in, backList)) && around(at, 1, ahead, sets(in, aheadList));
    }

    /** Applies other lookups at places of the match, whose number of glyphs may change by that. */
    private boolean applied(int count, Bytes in, int records, int n) {
        if (trial != null) {
            return true;
        }
        int[] places = new int[LONGEST + 1];
        System.arraycopy(matched, 0, places, 0, count);
        int end = matchEnd;
        Lookup outer = lookup;
        for (int r = 0; r < n && depth < DEEPEST; r++) {
            int place = in.u16(records + 4 * r);
            Lookup inner = layout.lookup(in.u16(records + 4 * r + 2));
            if (place >= count || inner == null || places[place] >= line.size()) {
                continue;
            }
            int before = line.size();
            at = places[place];
            lookup = inner;
            depth++;
            applyParts();
            depth--;
            lookup = outer;
            int delta = line.size() - before;
            if (delta == 0) {
                continue;
            }
            end = Math.max(end + delta, places[place]);
            int next = place + 1;
            if (delta > 0) {
                if (delta + count > LONGEST) {
                    break;
                }
            } else {
                delta = Math.max(delta, next - count);
                next -= delta;
            }
            System.arraycopy(places, next, places, next + delta, count - next);
            next += delta;
            count += delta;
            for (int j = place + 1; j < next; j++) {
                places[j] = places[j - 1] + 1;
            }
            for (; next < count; next++) {
                places[next] += delta;
            }
        }
        at = end;
        return true;
    }
}
