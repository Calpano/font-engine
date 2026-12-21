package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Writes {@code GSUB} or {@code GPOS} for a part of the glyphs, and says before which glyphs its rules may lead to. */
final class LayoutWriter {

    private static final int DEEPEST = 64;
    private static final int MOST_GLYPHS = 65536;

    private final Bytes table;
    private final boolean places;
    private final int extension;
    private final Layout layout;
    /** By number in the list of features. */
    private final boolean[] kept;
    /** By number in the list of lookups: whether a feature has it, and whether a feature or another lookup has it. */
    private final boolean[] first;
    private final boolean[] used;
    private final int[] now;
    private GlyphSet glyphs;
    private StoreWriter store;
    /** By lookup, a bit for each glyph with which it was followed since the last start over; null for none. */
    private int[][] followed;

    /**
     * @param places whether this is {@code GPOS}
     * @param tags   the features to keep, or null for all
     */
    LayoutWriter(Bytes table, boolean places, Set<String> tags) {
        this.table = table;
        this.places = places;
        extension = places ? 9 : 7;
        layout = new Layout(table, extension, new double[0]);
        first = new boolean[layout.lookupCount()];
        used = new boolean[first.length];
        now = new int[first.length];
        Bytes features = table.ref16(6);
        kept = new boolean[features == null ? 0 : features.u16(0)];
        for (int i = 0; i < kept.length; i++) {
            kept[i] = tags == null || tags.contains(features.tag(2 + 6 * i));
        }
        keepRequired();
        for (int i = 0; i < kept.length; i++) {
            if (kept[i]) {
                use(features.from(features.u16(6 + 6 * i)));
            }
        }
        Bytes variations = variations();
        int n = variations == null ? 0 : variations.u32(4);
        for (int i = 0; i < n; i++) {
            Bytes replaced = variations.ref32(12 + 8 * i);
            int count = replaced == null ? 0 : replaced.u16(4);
            for (int k = 0; k < count; k++) {
                int feature = replaced.u16(6 + 6 * k);
                if (feature < kept.length && kept[feature]) {
                    use(replaced.from(replaced.u32(8 + 6 * k)));
                }
            }
        }
    }

    private Bytes variations() {
        return table.u16(2) == 0 ? null : table.ref32(10);
    }

    private void keepRequired() {
        Bytes scripts = table.ref16(4);
        int n = scripts == null ? 0 : scripts.u16(0);
        for (int i = 0; i < n; i++) {
            Bytes script = scripts.from(scripts.u16(6 + 6 * i));
            keepRequired(script.ref16(0));
            int systems = script.u16(2);
            for (int k = 0; k < systems; k++) {
                keepRequired(script.ref16(8 + 6 * k));
            }
        }
    }

    private void keepRequired(Bytes system) {
        int required = system == null ? 0xFFFF : system.u16(2);
        if (required < kept.length) {
            kept[required] = true;
        }
    }

    private void use(Bytes feature) {
        int n = feature.u16(2);
        for (int i = 0; i < n; i++) {
            int lookup = feature.u16(4 + 2 * i);
            if (lookup < first.length) {
                first[lookup] = true;
                useNested(lookup);
            }
        }
    }

    private void useNested(int index) {
        if (index >= used.length || used[index]) {
            return;
        }
        used[index] = true;
        Layout.Lookup lookup = layout.lookup(index);
        if (isContext(lookup.type())) {
            for (Bytes part : lookup.parts()) {
                for (RuleSet set : ruleSets(part, isChained(lookup.type()))) {
                    for (Rule rule : set.rules) {
                        for (int i = 1; i < rule.actions.length; i += 2) {
                            useNested(rule.actions[i]);
                        }
                    }
                }
            }
        }
    }

    private boolean isContext(int type) {
        return type == (places ? 7 : 5) || isChained(type);
    }

    private boolean isChained(int type) {
        return type == (places ? 8 : 6);
    }

    /** What has to come before, at, and after a place, and pairs of a place and the lookup applied there. */
    private record Rule(int[] before, int[] at, int[] after, int[] actions) {
    }

    /** The rules that start with the same glyph, or class of glyphs; for format 3 there is one rule. */
    private record RuleSet(boolean there, List<Rule> rules) {
    }

    private static List<RuleSet> ruleSets(Bytes in, boolean chained) {
        int format = in.u16(0);
        List<RuleSet> sets = new ArrayList<>();
        if (format == 3) {
            sets.add(new RuleSet(true, List.of(chained ? chained(in, 2, 0) : simple(in, 2, 0))));
            return sets;
        }
        if (format != 1 && format != 2) {
            return sets;
        }
        int count = format == 1 ? 4 : chained ? 10 : 6;
        int n = in.u16(count);
        for (int i = 0; i < n; i++) {
            Bytes set = in.ref16(count + 2 + 2 * i);
            List<Rule> rules = new ArrayList<>();
            int size = set == null ? 0 : set.u16(0);
            for (int k = 0; k < size; k++) {
                Bytes rule = set.from(set.u16(2 + 2 * k));
                rules.add(chained ? chained(rule, 0, 1) : simple(rule, 0, 1));
            }
            sets.add(new RuleSet(set != null, rules));
        }
        return sets;
    }

    private static int[] numbers(Bytes in, int at, int n) {
        if (n < 0 || n > in.length() / 2) {
            throw new IllegalArgumentException("a rule of the font is broken");
        }
        int[] numbers = new int[n];
        for (int i = 0; i < n; i++) {
            numbers[i] = in.u16(at + 2 * i);
        }
        return numbers;
    }

    /** @param implied how many of the places at the start are not listed */
    private static Rule simple(Bytes in, int at, int implied) {
        int n = in.u16(at) - implied;
        int[] input = numbers(in, at + 4, n);
        return new Rule(new int[0], input, new int[0], numbers(in, at + 4 + 2 * n, 2 * in.u16(at + 2)));
    }

    private static Rule chained(Bytes in, int start, int implied) {
        int at = start;
        int[] before = numbers(in, at + 2, in.u16(at));
        at += 2 + 2 * before.length;
        int[] input = numbers(in, at + 2, in.u16(at) - implied);
        at += 2 + 2 * input.length;
        int[] after = numbers(in, at + 2, in.u16(at));
        at += 2 + 2 * after.length;
        return new Rule(before, input, after, numbers(in, at + 2, 2 * in.u16(at)));
    }

    /** Adds all glyphs that the rules may put in the place of those in the set. */
    void close(GlyphSet set) {
        glyphs = set;
        int before = -1;
        while (before != set.count()) {
            before = set.count();
            followed = new int[first.length][];
            for (int i = 0; i < first.length; i++) {
                if (first[i]) {
                    close(i, set.all(), 0);
                }
            }
        }
    }

    private static List<Integer> covered(Bytes coverage, int[] among) {
        List<Integer> result = new ArrayList<>();
        for (int glyph : among) {
            if (Coverage.index(coverage, glyph) >= 0) {
                result.add(glyph);
            }
        }
        return result;
    }

    private static int[] array(List<Integer> list) {
        int[] array = new int[list.size()];
        for (int i = 0; i < array.length; i++) {
            array[i] = list.get(i);
        }
        return array;
    }

    /** Those with which the lookup was not followed yet. */
    private int[] fresh(int index, int[] among) {
        if (followed[index] == null) {
            followed[index] = new int[MOST_GLYPHS / 32];
        }
        List<Integer> fresh = new ArrayList<>();
        for (int glyph : among) {
            int bit = 1 << (glyph & 31);
            if ((followed[index][glyph >> 5] & bit) == 0) {
                followed[index][glyph >> 5] |= bit;
                fresh.add(glyph);
            }
        }
        return array(fresh);
    }

    /** @param all the glyphs that the lookup may meet */
    private void close(int index, int[] all, int depth) {
        Layout.Lookup lookup = depth > DEEPEST ? null : layout.lookup(index);
        if (lookup == null) {
            return;
        }
        int[] among = fresh(index, all);
        if (among.length == 0) {
            return;
        }
        for (Bytes in : lookup.parts()) {
            if (isContext(lookup.type())) {
                closeContext(in, isChained(lookup.type()), among, depth);
                continue;
            }
            for (int glyph : covered(in.ref16(2), among)) {
                int covered = Coverage.index(in.ref16(2), glyph);
                switch (lookup.type()) {
                    case 1 -> glyphs.add(single(in, glyph, covered));
                    case 2, 3 -> {
                        Bytes list = covered < in.u16(4) ? in.from(in.u16(6 + 2 * covered)) : null;
                        for (int i = list == null ? 0 : list.u16(0); i > 0; i--) {
                            glyphs.add(list.u16(2 * i));
                        }
                    }
                    case 4 -> {
                        Bytes set = covered < in.u16(4) ? in.from(in.u16(6 + 2 * covered)) : null;
                        for (int i = set == null ? 0 : set.u16(0); i > 0; i--) {
                            Bytes ligature = set.from(set.u16(2 * i));
                            if (all(numbers(ligature, 4, ligature.u16(2) - 1))) {
                                glyphs.add(ligature.u16(0));
                            }
                        }
                    }
                    case 8 -> glyphs.add(backwards(in, covered));
                    default -> {
                    }
                }
            }
        }
    }

    private boolean all(int[] list) {
        for (int glyph : list) {
            if (!glyphs.has(glyph)) {
                return false;
            }
        }
        return true;
    }

    /** What a glyph is replaced by, or -1. */
    private static int single(Bytes in, int glyph, int covered) {
        return in.u16(0) == 1 ? glyph + in.u16(4) & 0xFFFF : covered < in.u16(4) ? in.u16(6 + 2 * covered) : -1;
    }

    private static int backwards(Bytes in, int covered) {
        int at = 4;
        at += 2 + 2 * in.u16(at);
        at += 2 + 2 * in.u16(at);
        return covered < in.u16(at) ? in.u16(at + 2 + 2 * covered) : -1;
    }

    private void closeContext(Bytes in, boolean chained, int[] among, int depth) {
        int format = in.u16(0);
        List<RuleSet> sets = ruleSets(in, chained);
        int[] all = glyphs.all();
        if (format == 3) {
            Rule rule = sets.get(0).rules.get(0);
            int[][] possible = new int[rule.at.length][];
            boolean fits = fits(in, rule.before, all) && fits(in, rule.after, all);
            for (int i = 0; i < possible.length && fits; i++) {
                possible[i] = array(covered(in.from(rule.at[i]), i == 0 ? among : all));
                fits = possible[i].length > 0;
            }
            if (fits) {
                act(rule, possible, all, depth);
            }
            return;
        }
        List<Integer> starts = covered(in.ref16(2), among);
        if (format == 1) {
            for (int glyph : starts) {
                int covered = Coverage.index(in.ref16(2), glyph);
                List<Rule> rules = covered < sets.size() ? sets.get(covered).rules : List.of();
                for (Rule rule : rules) {
                    if (all(rule.before) && all(rule.at) && all(rule.after)) {
                        int[][] possible = new int[rule.at.length + 1][];
                        possible[0] = new int[]{glyph};
                        for (int i = 0; i < rule.at.length; i++) {
                            possible[i + 1] = new int[]{rule.at[i]};
                        }
                        act(rule, possible, all, depth);
                    }
                }
            }
        } else if (format == 2) {
            Bytes classes = in.ref16(chained ? 6 : 4);
            for (int c = 0; c < sets.size(); c++) {
                int[] start = sets.get(c).rules.isEmpty() ? new int[0] : ofClass(classes, c, array(starts));
                for (Rule rule : start.length == 0 ? List.<Rule>of() : sets.get(c).rules) {
                    int[][] possible = new int[rule.at.length + 1][];
                    possible[0] = start;
                    boolean fits = !chained || hasClasses(in.ref16(4), rule.before, all) && hasClasses(in.ref16(8), rule.after, all);
                    for (int i = 0; i < rule.at.length && fits; i++) {
                        possible[i + 1] = ofClass(classes, rule.at[i], all);
                        fits = possible[i + 1].length > 0;
                    }
                    if (fits) {
                        act(rule, possible, all, depth);
                    }
                }
            }
        }
    }

    /** After a first change at a place, others may meet its results, so they are taken to meet any glyph. */
    private void act(Rule rule, int[][] possible, int[] all, int depth) {
        for (int i = 0; i < rule.actions.length; i += 2) {
            if (rule.actions[i] < possible.length) {
                close(rule.actions[i + 1], i == 0 ? possible[rule.actions[i]] : glyphs.all(), depth + 1);
            }
        }
    }

    private static boolean fits(Bytes in, int[] coverages, int[] all) {
        for (int offset : coverages) {
            if (covered(in.from(offset), all).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static int[] ofClass(Bytes classes, int wanted, int[] among) {
        List<Integer> result = new ArrayList<>();
        for (int glyph : among) {
            if (Coverage.classOf(classes, glyph) == wanted) {
                result.add(glyph);
            }
        }
        return array(result);
    }

    private static boolean hasClasses(Bytes classes, int[] wanted, int[] all) {
        for (int c : wanted) {
            if (ofClass(classes, c, all).length == 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Goes over all rules without writing them, to find which are left, and which variations they use.
     *
     * @param store null if the font has none
     */
    void prepare(GlyphSet set, StoreWriter store) {
        glyphs = set;
        this.store = store;
        int n = 0;
        for (int i = 0; i < used.length; i++) {
            now[i] = -1;
        }
        for (int i = 0; i < used.length; i++) {
            now[i] = used[i] && !parts(layout.lookup(i)).isEmpty() ? n++ : -1;
        }
    }

    /** After {@link #prepare}. */
    byte[] write() {
        byte[] result = block(false).pack();
        result = result == null ? block(true).pack() : result;
        if (result == null) {
            throw new IllegalArgumentException("the rules of the font are too large to be written");
        }
        return result;
    }

    private Block block(boolean extended) {
        int[] features = new int[kept.length];
        int n = 0;
        for (int i = 0; i < kept.length; i++) {
            features[i] = kept[i] ? n++ : -1;
        }
        Bytes variations = variations();
        Block block = new Block().u16(1).u16(variations == null ? 0 : 1).link(2, scripts(features)).link(2, features(n))
                .link(2, lookups(extended));
        return variations == null ? block : block.link(4, variations(variations, features));
    }

    private Block scripts(int[] features) {
        Bytes scripts = table.ref16(4);
        int n = scripts == null ? 0 : scripts.u16(0);
        Block list = new Block().u16(n);
        for (int i = 0; i < n; i++) {
            Bytes script = scripts.from(scripts.u16(6 + 6 * i));
            int systems = script.u16(2);
            Block b = new Block().link(2, system(script.ref16(0), features)).u16(systems);
            for (int k = 0; k < systems; k++) {
                b.tag(script.tag(4 + 6 * k)).link(2, system(script.ref16(8 + 6 * k), features));
            }
            list.tag(scripts.tag(2 + 6 * i)).link(2, b);
        }
        return list;
    }

    private static Block system(Bytes system, int[] features) {
        if (system == null) {
            return null;
        }
        int required = system.u16(2);
        List<Integer> left = new ArrayList<>();
        for (int feature : numbers(system, 6, system.u16(4))) {
            if (feature < features.length && features[feature] >= 0) {
                left.add(features[feature]);
            }
        }
        Block b = new Block().u16(0).u16(required < features.length ? features[required] : 0xFFFF).u16(left.size());
        for (int feature : left) {
            b.u16(feature);
        }
        return b;
    }

    private Block features(int count) {
        Block list = new Block().u16(count);
        for (int i = 0; i < kept.length; i++) {
            if (kept[i]) {
                Bytes features = table.ref16(6);
                list.tag(features.tag(2 + 6 * i)).link(2, feature(features.from(features.u16(6 + 6 * i))));
            }
        }
        return list;
    }

    private Block feature(Bytes feature) {
        List<Integer> left = new ArrayList<>();
        for (int lookup : numbers(feature, 4, feature.u16(2))) {
            if (lookup < now.length && now[lookup] >= 0) {
                left.add(now[lookup]);
            }
        }
        Block b = new Block().u16(0).u16(left.size());
        for (int lookup : left) {
            b.u16(lookup);
        }
        return b;
    }

    private Block variations(Bytes in, int[] features) {
        int n = in.u32(4);
        Block list = new Block().i32(0x10000).i32(n);
        for (int i = 0; i < n; i++) {
            Bytes conditions = in.ref32(8 + 8 * i);
            Block all = null;
            if (conditions != null) {
                int count = conditions.u16(0);
                all = new Block().u16(count);
                for (int k = 0; k < count; k++) {
                    all.link(4, new Block().copy(conditions.from(conditions.u32(2 + 4 * k)).part(0, 8)));
                }
            }
            Bytes replaced = in.ref32(12 + 8 * i);
            Block records = new Block();
            int left = 0;
            int count = replaced == null ? 0 : replaced.u16(4);
            for (int k = 0; k < count; k++) {
                int feature = replaced.u16(6 + 6 * k);
                if (feature < features.length && features[feature] >= 0) {
                    left++;
                }
            }
            records.i32(0x10000).u16(left);
            for (int k = 0; k < count; k++) {
                int feature = replaced.u16(6 + 6 * k);
                if (feature < features.length && features[feature] >= 0) {
                    records.u16(features[feature]).link(4, feature(replaced.from(replaced.u32(8 + 6 * k))));
                }
            }
            list.link(4, all).link(4, records);
        }
        return list;
    }

    private Block lookups(boolean extended) {
        int n = 0;
        for (int index : now) {
            n = Math.max(n, index + 1);
        }
        Block list = new Block().u16(n);
        for (int i = 0; i < now.length; i++) {
            if (now[i] < 0) {
                continue;
            }
            Layout.Lookup lookup = layout.lookup(i);
            List<Block> parts = parts(lookup);
            Block b = new Block().u16(extended ? extension : lookup.type()).u16(lookup.flags()).u16(parts.size());
            for (Block part : parts) {
                b.link(2, extended ? new Block().u16(1).u16(lookup.type()).link(4, part) : part);
            }
            if (lookup.markSet() >= 0) {
                b.u16(lookup.markSet());
            }
            list.link(2, b);
        }
        return list;
    }

    private List<Block> parts(Layout.Lookup lookup) {
        List<Block> result = new ArrayList<>();
        for (Bytes in : lookup.parts()) {
            int type = lookup.type();
            Block part = isContext(type) ? context(in, isChained(type)) : places ? place(type, in) : replacement(type, in);
            if (part != null) {
                result.add(part);
            }
        }
        return result;
    }

    static Block coverage(List<Integer> ids) {
        int ranges = 0;
        for (int i = 0; i < ids.size(); i++) {
            ranges += i == 0 || ids.get(i) != ids.get(i - 1) + 1 ? 1 : 0;
        }
        if (ids.size() <= 3 * ranges) {
            Block b = new Block().u16(1).u16(ids.size());
            for (int id : ids) {
                b.u16(id);
            }
            return b;
        }
        Block b = new Block().u16(2).u16(ranges);
        for (int i = 0; i < ids.size(); ) {
            int start = i++;
            while (i < ids.size() && ids.get(i) == ids.get(i - 1) + 1) {
                i++;
            }
            b.u16(ids.get(start)).u16(ids.get(i - 1)).u16(start);
        }
        return b;
    }

    /** @param classes by new number of the glyph, 0 for none */
    private static Block classes(int[] classes) {
        List<int[]> ranges = new ArrayList<>();
        for (int i = 0; i < classes.length; i++) {
            if (classes[i] != 0) {
                int[] last = ranges.isEmpty() ? null : ranges.get(ranges.size() - 1);
                if (last != null && last[1] == i - 1 && last[2] == classes[i]) {
                    last[1] = i;
                } else {
                    ranges.add(new int[]{i, i, classes[i]});
                }
            }
        }
        int start = ranges.isEmpty() ? 0 : ranges.get(0)[0];
        int n = ranges.isEmpty() ? 0 : ranges.get(ranges.size() - 1)[1] + 1 - start;
        Block b = new Block();
        if (n < 3 * ranges.size()) {
            b.u16(1).u16(start).u16(n);
            for (int i = 0; i < n; i++) {
                b.u16(classes[start + i]);
            }
            return b;
        }
        b.u16(2).u16(ranges.size());
        for (int[] range : ranges) {
            b.u16(range[0]).u16(range[1]).u16(range[2]);
        }
        return b;
    }

    /** The classes of the glyphs that are left; null stays null. */
    static Block classes(Bytes in, GlyphSet glyphs) {
        if (in == null) {
            return null;
        }
        int[] all = glyphs.all();
        int[] classes = new int[all.length == 0 ? 0 : glyphs.now(all[all.length - 1]) + 1];
        for (int glyph : all) {
            classes[glyphs.now(glyph)] = Coverage.classOf(in, glyph);
        }
        return classes(classes);
    }

    static Block coverage(Bytes in, GlyphSet glyphs) {
        List<Integer> ids = new ArrayList<>();
        for (int glyph : covered(in, glyphs.all())) {
            ids.add(glyphs.now(glyph));
        }
        return coverage(ids);
    }

    private Block replacement(int type, Bytes in) {
        List<Integer> ids = new ArrayList<>();
        List<Block> targets = new ArrayList<>();
        Block numbers = new Block();
        for (int glyph : covered(in.ref16(2), glyphs.all())) {
            int covered = Coverage.index(in.ref16(2), glyph);
            Block target = null;
            boolean there = false;
            switch (type) {
                case 1, 8 -> {
                    int other = type == 1 ? single(in, glyph, covered) : backwards(in, covered);
                    there = glyphs.has(other);
                    if (there) {
                        numbers.u16(glyphs.now(other));
                    }
                }
                case 2, 3 -> {
                    Bytes list = covered < in.u16(4) ? in.from(in.u16(6 + 2 * covered)) : null;
                    int[] others = list == null ? new int[0] : numbers(list, 2, list.u16(0));
                    there = list != null && all(others);
                    target = new Block().u16(others.length);
                    for (int other : others) {
                        target.u16(glyphs.now(other));
                    }
                }
                case 4 -> {
                    target = covered < in.u16(4) ? ligatures(in.from(in.u16(6 + 2 * covered))) : null;
                    there = target != null;
                }
                default -> {
                }
            }
            if (there) {
                ids.add(glyphs.now(glyph));
                targets.add(target);
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        if (type == 8) {
            return backwards(in, ids, numbers);
        }
        Block b = new Block().u16(type == 1 ? 2 : 1).link(2, coverage(ids)).u16(ids.size());
        if (type == 1) {
            return b.copy(numbers);
        }
        for (Block target : targets) {
            b.link(2, target);
        }
        return b;
    }

    private Block ligatures(Bytes set) {
        List<Block> left = new ArrayList<>();
        int n = set.u16(0);
        for (int i = 0; i < n; i++) {
            Bytes ligature = set.from(set.u16(2 + 2 * i));
            int[] parts = numbers(ligature, 4, ligature.u16(2) - 1);
            if (all(parts) && glyphs.has(ligature.u16(0))) {
                Block b = new Block().u16(glyphs.now(ligature.u16(0))).u16(parts.length + 1);
                for (int part : parts) {
                    b.u16(glyphs.now(part));
                }
                left.add(b);
            }
        }
        if (left.isEmpty()) {
            return null;
        }
        Block b = new Block().u16(left.size());
        for (Block ligature : left) {
            b.link(2, ligature);
        }
        return b;
    }

    private Block backwards(Bytes in, List<Integer> ids, Block numbers) {
        int[] before = numbers(in, 6, in.u16(4));
        int at = 6 + 2 * before.length;
        int[] after = numbers(in, at + 2, in.u16(at));
        int[] all = glyphs.all();
        if (!fits(in, before, all) || !fits(in, after, all)) {
            return null;
        }
        Block b = new Block().u16(1).link(2, coverage(ids));
        coverages(in, before, b);
        coverages(in, after, b);
        return b.u16(ids.size()).copy(numbers);
    }

    private void coverages(Bytes in, int[] offsets, Block b) {
        b.u16(offsets.length);
        for (int offset : offsets) {
            b.link(2, coverage(in.from(offset), glyphs));
        }
    }

    /** Rules stay even if they do nothing any more, as they keep the rules after them from being applied. */
    private Block context(Bytes in, boolean chained) {
        int format = in.u16(0);
        List<RuleSet> sets = ruleSets(in, chained);
        int[] all = glyphs.all();
        if (format == 3) {
            Rule rule = sets.get(0).rules.get(0);
            if (!fits(in, rule.before, all) || !fits(in, rule.at, all) || !fits(in, rule.after, all)) {
                return null;
            }
            Block b = new Block().u16(3);
            if (chained) {
                coverages(in, rule.before, b);
                coverages(in, rule.at, b);
                coverages(in, rule.after, b);
                return actions(rule, b.u16(countActions(rule)));
            }
            b.u16(rule.at.length).u16(countActions(rule));
            for (int offset : rule.at) {
                b.link(2, coverage(in.from(offset), glyphs));
            }
            return actions(rule, b);
        }
        List<Integer> starts = covered(in.ref16(2), all);
        if (starts.isEmpty() || format != 1 && format != 2) {
            return null;
        }
        List<Integer> ids = new ArrayList<>();
        List<Block> targets = new ArrayList<>();
        boolean any = false;
        if (format == 1) {
            for (int glyph : starts) {
                int covered = Coverage.index(in.ref16(2), glyph);
                List<Block> rules = new ArrayList<>();
                for (Rule rule : covered < sets.size() ? sets.get(covered).rules : List.<Rule>of()) {
                    if (all(rule.before) && all(rule.at) && all(rule.after)) {
                        rules.add(rule(rule, chained, true));
                    }
                }
                if (!rules.isEmpty()) {
                    ids.add(glyphs.now(glyph));
                    targets.add(list(rules));
                    any = true;
                }
            }
        } else {
            Bytes classes = in.ref16(chained ? 6 : 4);
            for (int glyph : starts) {
                ids.add(glyphs.now(glyph));
            }
            for (int c = 0; c < sets.size(); c++) {
                List<Block> rules = new ArrayList<>();
                if (ofClass(classes, c, array(starts)).length > 0) {
                    for (Rule rule : sets.get(c).rules) {
                        if (hasClasses(classes, rule.at, all) && (!chained
                                || hasClasses(in.ref16(4), rule.before, all) && hasClasses(in.ref16(8), rule.after, all))) {
                            rules.add(rule(rule, chained, false));
                        }
                    }
                }
                any |= !rules.isEmpty();
                targets.add(rules.isEmpty() ? null : list(rules));
            }
        }
        if (!any) {
            return null;
        }
        Block b = new Block().u16(format).link(2, coverage(ids));
        if (format == 2) {
            for (int at = 4; at <= (chained ? 8 : 4); at += 2) {
                b.link(2, classes(in.ref16(at), glyphs));
            }
        }
        b.u16(targets.size());
        for (Block target : targets) {
            b.link(2, target);
        }
        return b;
    }

    private static Block list(List<Block> blocks) {
        Block b = new Block().u16(blocks.size());
        for (Block block : blocks) {
            b.link(2, block);
        }
        return b;
    }

    private Block rule(Rule rule, boolean chained, boolean ofGlyphs) {
        Block b = new Block();
        if (chained) {
            values(rule.before, ofGlyphs, b.u16(rule.before.length));
            values(rule.at, ofGlyphs, b.u16(rule.at.length + 1));
            values(rule.after, ofGlyphs, b.u16(rule.after.length));
            return actions(rule, b.u16(countActions(rule)));
        }
        values(rule.at, ofGlyphs, b.u16(rule.at.length + 1).u16(countActions(rule)));
        return actions(rule, b);
    }

    private void values(int[] values, boolean ofGlyphs, Block b) {
        for (int value : values) {
            b.u16(ofGlyphs ? glyphs.now(value) : value);
        }
    }

    private boolean isLeft(int lookup) {
        return lookup < now.length && now[lookup] >= 0;
    }

    private int countActions(Rule rule) {
        int n = 0;
        for (int i = 1; i < rule.actions.length; i += 2) {
            n += isLeft(rule.actions[i]) ? 1 : 0;
        }
        return n;
    }

    private Block actions(Rule rule, Block b) {
        for (int i = 0; i < rule.actions.length; i += 2) {
            if (isLeft(rule.actions[i + 1])) {
                b.u16(rule.actions[i]).u16(now[rule.actions[i + 1]]);
            }
        }
        return b;
    }

    private Block place(int type, Bytes in) {
        return switch (type) {
            case 1 -> singlePlace(in);
            case 2 -> in.u16(0) == 1 ? pairs(in) : pairsOfClasses(in);
            case 3 -> cursive(in);
            case 4, 5, 6 -> marks(in, type == 5);
            default -> null;
        };
    }

    private static int size(int format) {
        int size = 0;
        for (int bit = 1; bit < 0x100; bit <<= 1) {
            size += (format & bit) != 0 ? 2 : 0;
        }
        return size;
    }

    /** Copies numbers and what changes them. */
    private void value(Bytes base, int at, int format, Block to) {
        int field = at;
        for (int i = 0; i < 8; i++) {
            if ((format & 1 << i) != 0) {
                if (i < 4) {
                    to.u16(base.u16(field));
                } else {
                    to.link(2, device(base, base.u16(field)));
                }
                field += 2;
            }
        }
    }

    /** Null for those that count for some sizes in pixels only, as hinting is left out. */
    private Block device(Bytes base, int offset) {
        Bytes device = offset == 0 ? null : base.from(offset);
        if (device == null || device.u16(4) != 0x8000 || store == null) {
            return null;
        }
        int inner = store.use(device.u16(0), device.u16(2));
        return inner < 0 ? null : new Block().u16(device.u16(0)).u16(inner).u16(0x8000);
    }

    private Block singlePlace(Bytes in) {
        int format = in.u16(4);
        boolean same = in.u16(0) == 1;
        List<Integer> ids = new ArrayList<>();
        List<Integer> records = new ArrayList<>();
        for (int glyph : covered(in.ref16(2), glyphs.all())) {
            int covered = Coverage.index(in.ref16(2), glyph);
            if (same || covered < in.u16(6)) {
                ids.add(glyphs.now(glyph));
                records.add(covered);
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        Block b = new Block().u16(same ? 1 : 2).link(2, coverage(ids)).u16(format);
        if (same) {
            value(in, 6, format, b);
            return b;
        }
        b.u16(ids.size());
        for (int record : records) {
            value(in, 8 + record * size(format), format, b);
        }
        return b;
    }

    private Block pairs(Bytes in) {
        int format1 = in.u16(4);
        int format2 = in.u16(6);
        int size = 2 + size(format1) + size(format2);
        List<Integer> ids = new ArrayList<>();
        List<Block> sets = new ArrayList<>();
        for (int glyph : covered(in.ref16(2), glyphs.all())) {
            int covered = Coverage.index(in.ref16(2), glyph);
            if (covered >= in.u16(8)) {
                continue;
            }
            Bytes set = in.from(in.u16(10 + 2 * covered));
            Block b = new Block().u16(0);
            int n = set.u16(0);
            int left = 0;
            for (int i = 0; i < n; i++) {
                int at = 2 + i * size;
                if (glyphs.has(set.u16(at))) {
                    b.u16(glyphs.now(set.u16(at)));
                    value(set, at + 2, format1, b);
                    value(set, at + 2 + size(format1), format2, b);
                    left++;
                }
            }
            if (left > 0) {
                b.set16(0, left);
                ids.add(glyphs.now(glyph));
                sets.add(b);
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        Block b = new Block().u16(1).link(2, coverage(ids)).u16(format1).u16(format2).u16(ids.size());
        for (Block set : sets) {
            b.link(2, set);
        }
        return b;
    }

    /** Renumbers the classes that are left, as their table is as large as the product of their numbers. */
    private Block pairsOfClasses(Bytes in) {
        int format1 = in.u16(4);
        int format2 = in.u16(6);
        int count1 = in.u16(12);
        int count2 = in.u16(14);
        int size = size(format1) + size(format2);
        List<Integer> firsts = covered(in.ref16(2), glyphs.all());
        if (firsts.isEmpty()) {
            return null;
        }
        List<Integer> left1 = new ArrayList<>();
        List<Integer> left2 = new ArrayList<>();
        Block classes1 = renumbered(in.ref16(8), array(firsts), count1, left1);
        Block classes2 = renumbered(in.ref16(10), glyphs.all(), count2, left2);
        List<Integer> ids = new ArrayList<>();
        for (int glyph : firsts) {
            ids.add(glyphs.now(glyph));
        }
        Block b = new Block().u16(2).link(2, coverage(ids)).u16(format1).u16(format2).link(2, classes1).link(2, classes2)
                .u16(left1.size()).u16(left2.size());
        for (int c1 : left1) {
            for (int c2 : left2) {
                int at = 16 + (c1 * count2 + c2) * size;
                value(in, at, format1, b);
                value(in, at + size(format1), format2, b);
            }
        }
        return b;
    }

    /** Class 0 stays, and with it all glyphs of classes that are not there. @param left gets the old numbers of the new classes */
    private Block renumbered(Bytes in, int[] among, int count, List<Integer> left) {
        left.add(0);
        int[] classes = new int[glyphs.count() == 0 ? 0 : glyphs.now(glyphs.all()[glyphs.count() - 1]) + 1];
        for (int glyph : among) {
            int c = Coverage.classOf(in, glyph);
            if (c > 0) {
                int known = left.indexOf(c);
                if (known < 0 && c < count) {
                    known = left.size();
                    left.add(c);
                }
                classes[glyphs.now(glyph)] = known < 0 ? 0xFFFF : known;
            }
        }
        return classes(classes);
    }

    private Block anchor(Bytes base, int offset) {
        if (offset == 0) {
            return null;
        }
        Bytes in = base.from(offset);
        Block x = in.u16(0) == 3 ? device(in, in.u16(6)) : null;
        Block y = in.u16(0) == 3 ? device(in, in.u16(8)) : null;
        Block b = new Block().u16(x == null && y == null ? 1 : 3).u16(in.u16(2)).u16(in.u16(4));
        return x == null && y == null ? b : b.link(2, x).link(2, y);
    }

    private Block cursive(Bytes in) {
        List<Integer> ids = new ArrayList<>();
        List<Block> anchors = new ArrayList<>();
        for (int glyph : covered(in.ref16(2), glyphs.all())) {
            int covered = Coverage.index(in.ref16(2), glyph);
            if (covered < in.u16(4)) {
                ids.add(glyphs.now(glyph));
                anchors.add(anchor(in, in.u16(6 + 4 * covered)));
                anchors.add(anchor(in, in.u16(8 + 4 * covered)));
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        Block b = new Block().u16(1).link(2, coverage(ids)).u16(ids.size());
        for (Block anchor : anchors) {
            b.link(2, anchor);
        }
        return b;
    }

    private Block marks(Bytes in, boolean toLigatures) {
        int classes = in.u16(6);
        Bytes markArray = in.from(in.u16(8));
        Bytes baseArray = in.from(in.u16(10));
        List<Integer> marks = new ArrayList<>();
        List<Integer> left = new ArrayList<>();
        Block records = new Block().u16(0);
        for (int glyph : covered(in.ref16(2), glyphs.all())) {
            int covered = Coverage.index(in.ref16(2), glyph);
            if (covered < markArray.u16(0) && markArray.u16(2 + 4 * covered) < classes) {
                int c = markArray.u16(2 + 4 * covered);
                if (!left.contains(c)) {
                    left.add(c);
                }
                marks.add(glyphs.now(glyph));
                records.u16(left.indexOf(c)).link(2, anchor(markArray, markArray.u16(4 + 4 * covered)));
            }
        }
        records.set16(0, marks.size());
        List<Integer> bases = new ArrayList<>();
        Block array = new Block().u16(0);
        for (int glyph : covered(in.ref16(4), glyphs.all())) {
            int covered = Coverage.index(in.ref16(4), glyph);
            if (covered >= baseArray.u16(0)) {
                continue;
            }
            bases.add(glyphs.now(glyph));
            if (toLigatures) {
                Bytes ligature = baseArray.from(baseArray.u16(2 + 2 * covered));
                int parts = ligature.u16(0);
                Block b = new Block().u16(parts);
                for (int i = 0; i < parts; i++) {
                    anchors(ligature, 2 + 2 * classes * i, left, b);
                }
                array.link(2, b);
            } else {
                anchors(baseArray, 2 + 2 * classes * covered, left, array);
            }
        }
        array.set16(0, bases.size());
        return marks.isEmpty() || bases.isEmpty() ? null : new Block().u16(1).link(2, coverage(marks)).link(2, coverage(bases))
                .u16(left.size()).link(2, records).link(2, array);
    }

    private void anchors(Bytes base, int at, List<Integer> classes, Block to) {
        for (int c : classes) {
            to.link(2, anchor(base, base.u16(at + 2 * c)));
        }
    }

    /** Writes {@code GDEF}, without what only text editors need, after all others have said which variations they use. */
    static byte[] definitions(Bytes gdef, GlyphSet glyphs, StoreWriter store) {
        int minor = gdef.u16(2);
        Block b = new Block().u16(1).u16(store != null ? 3 : minor < 2 ? 0 : 2).link(2, classes(gdef.ref16(4), glyphs)).u16(0).u16(0)
                .link(2, classes(gdef.ref16(10), glyphs));
        if (minor >= 2 || store != null) {
            Bytes sets = minor < 2 ? null : gdef.ref16(12);
            Block all = sets == null ? null : new Block().u16(1).u16(sets.u16(2));
            for (int i = 0; sets != null && i < sets.u16(2); i++) {
                all.link(4, coverage(sets.ref32(4 + 4 * i), glyphs));
            }
            b.link(2, all);
        }
        return (store == null ? b : b.link(4, store.block())).pack();
    }
}
