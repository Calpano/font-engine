package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Replaces, adds, removes and reorders glyphs by Apple's table {@code morx}, or its older form {@code mort}. They take the
 * place of {@code GSUB}: all that is special about a script is in the font.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Morx {

    private static final int VERTICAL = 0x80;
    private static final int BACKWARDS = 0x40;
    private static final int ALL_DIRECTIONS = 0x20;
    private static final int LOGICAL = 0x10;
    private static final int NONE = 0xFFFF;

    private final Font font;
    private final Bytes table;
    private final boolean wide;

    private Morx(Font font, Bytes table, boolean wide) {
        this.font = font;
        this.table = table;
        this.wide = wide;
    }

    /** Null if the font has neither. */
    static Morx of(Font font) {
        for (String tag : new String[]{"morx", "mort"}) {
            Bytes table = font.table(tag);
            if (table != null && table.u16(0) != 0 && !isWrong(font, table)) {
                return new Morx(font, table, tag.equals("morx"));
            }
        }
        return null;
    }

    /** A version of the font Al Maghribi has a broken table; HarfBuzz knows it by the lengths of its tables. */
    private static boolean isWrong(Font font, Bytes morx) {
        return morx.length() == 19892 && font.table("GSUB") != null && font.table("GSUB").length() == 2794
                && font.table("GDEF") != null && font.table("GDEF").length() == 340;
    }

    /**
     * One of its tables.
     *
     * @param flags by which bits it is on
     */
    private record Part(Bytes in, int type, int coverage, int flags) {
    }

    /** Parts that share their flags: each feature is type, setting, and the bits to set, and to keep. */
    private record Chain(int flags, List<int[]> features, List<Part> parts) {
    }

    private List<Chain> chains() {
        List<Chain> chains = new ArrayList<>();
        int at = 8;
        for (int i = 0; i < table.u32(4); i++) {
            int n = wide ? table.u32(at + 8) : table.u16(at + 8);
            int parts = wide ? table.u32(at + 12) : table.u16(at + 10);
            Chain chain = new Chain(table.i32(at), new ArrayList<>(), new ArrayList<>());
            int next = at + (wide ? 16 : 12);
            for (int k = 0; k < n; k++, next += 12) {
                chain.features.add(new int[]{table.u16(next), table.u16(next + 2), table.i32(next + 4), table.i32(next + 8)});
            }
            for (int k = 0; k < parts; k++) {
                int coverage = wide ? table.i32(next + 4) : table.u16(next + 2);
                chain.parts.add(new Part(table.from(next + (wide ? 12 : 8)), coverage & 0xFF, coverage >>> (wide ? 24 : 8),
                        table.i32(next + (wide ? 8 : 4))));
                next += size(wide ? table.u32(next) : table.u16(next));
            }
            chains.add(chain);
            at += size(table.u32(at + 4));
        }
        return chains;
    }

    private static int size(int size) {
        if (size < 8) {
            throw new IllegalArgumentException("font has a broken table 'morx'");
        }
        return size;
    }

    private int flags(Chain chain, List<int[]> asked, String language) {
        int flags = chain.flags;
        for (int[] f : chain.features) {
            if (AppleFeatures.contains(asked, f[0], f[1])
                    || f[0] == AppleFeatures.LETTER_CASE && f[1] == AppleFeatures.SMALL_CAPS
                    && AppleFeatures.contains(asked, AppleFeatures.LOWER_CASE, AppleFeatures.LOWER_CASE_SMALL_CAPS)
                    || f[0] == AppleFeatures.LANGUAGE && f[1] != 0
                    && AppleFeatures.isLanguage(font.table("ltag"), f[1], language)) {
                flags = flags & f[3] | f[2];
            }
        }
        return flags;
    }

    /** Changes the glyphs of a line, which are in the order of the text. Removed ones stay, with {@link Glyph#deleted}. */
    void apply(ShapedRun run, String language, Map<String, Integer> features) {
        List<int[]> asked = AppleFeatures.asked(font.table("feat"), features);
        List<Glyph> line = run.line;
        int[] budget = StateMachine.budget(line.size());
        for (Chain chain : chains()) {
            int flags = flags(chain, asked, language);
            boolean reversed = false;
            for (Part part : chain.parts) {
                if ((part.flags & flags) == 0
                        || (part.coverage & ALL_DIRECTIONS) == 0 && run.down != ((part.coverage & VERTICAL) != 0)) {
                    continue;
                }
                StateMachine machine = machine(part, line);
                if (machine == null ? part.type != 4 : !machine.concerns()) {
                    continue;
                }
                boolean backwards = (part.coverage & BACKWARDS) != 0;
                if (((part.coverage & LOGICAL) != 0 ? backwards : backwards != run.leftwards) != reversed) {
                    Glyph.reverse(line, 0, line.size());
                    reversed = !reversed;
                }
                if (machine != null) {
                    machine.budget = budget;
                    machine.run();
                    continue;
                }
                for (Glyph g : line) {
                    replace(g, AppleLookup.value(part.in, g.id, 2, font.glyphCount(), -1));
                }
            }
            if (reversed) {
                Glyph.reverse(line, 0, line.size());
            }
        }
    }

    private StateMachine machine(Part part, List<Glyph> line) {
        return switch (part.type) {
            case 0 -> new Rearranging(part.in, wide, line);
            case 1 -> new Contextual(part.in, wide, line);
            case 2 -> new Ligatures(part.in, wide, line);
            case 5 -> new Insertion(part.in, wide, line);
            default -> null;
        };
    }

    /** @param id less than 0 to leave it as it is */
    private void replace(Glyph g, int id) {
        if (id < 0) {
            return;
        }
        g.id = id;
        if (id == StateMachine.DELETED) {
            g.delete();
        }
        font.gdef().classify(g, g.kind);
    }

    /** Moves glyphs from one end of a sequence to the other. */
    private final class Rearranging extends StateMachine {

        /**
         * For each verb, what happens to the glyphs at the start, and in the lowest 4 bits, to those at the end: how many go to
         * the other side; 3 are two that also change places.
         */
        private static final String VERBS = "00 10 01 11 20 30 02 03 12 13 21 31 22 32 23 33";
        private static final int LONGEST = 64;

        private int start;
        private int end;

        Rearranging(Bytes in, boolean isWide, List<Glyph> line) {
            super(in, isWide, 0, font.glyphCount(), line);
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return (flags(entry) & 0xF) != 0;
        }

        @Override
        void step(int entry) {
            if (starts(entry)) {
                start = at;
            }
            if ((flags(entry) & 0x2000) != 0) {
                end = Math.min(at + 1, line.size());
            }
            int verb = flags(entry) & 0xF;
            int first = VERBS.charAt(3 * verb) - '0';
            int last = VERBS.charAt(3 * verb + 1) - '0';
            int left = Math.min(2, first);
            int right = Math.min(2, last);
            if (verb == 0 || start >= end || end - start < left + right || end - start > LONGEST) {
                return;
            }
            Glyph.merge(line, start, Math.min(at + 1, line.size()));
            Glyph.merge(line, start, end);
            List<Glyph> old = new ArrayList<>(line.subList(start, end));
            int n = old.size();
            List<Glyph> now = new ArrayList<>(old.subList(n - right, n));
            now.addAll(old.subList(left, n - right));
            now.addAll(old.subList(0, left));
            if (first == 3) {
                Glyph.reverse(now, n - 2, n);
            }
            if (last == 3) {
                Glyph.reverse(now, 0, 2);
            }
            for (int i = 0; i < n; i++) {
                line.set(start + i, now.get(i));
            }
        }
    }

    /** Replaces the current glyph and one that was marked before. */
    private final class Contextual extends StateMachine {

        private final int none = wide ? NONE : 0;
        private boolean marked;
        private int mark;

        Contextual(Bytes in, boolean isWide, List<Glyph> line) {
            super(in, isWide, 4, font.glyphCount(), line);
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return in.u16(entry + 4) != none || in.u16(entry + 6) != none;
        }

        /** Which glyph a table makes of this one, or -1. */
        int replacement(int which, int glyph) {
            if (which == none) {
                return -1;
            }
            if (wide) {
                int tables = offset(4);
                return AppleLookup.value(in.from(tables + in.u32(tables + 4 * which)), glyph, 2, glyphCount, -1);
            }
            int place = 2 * ((which ^ 0x8000) - 0x8000 + glyph);
            boolean outside = place < offset(4) || place + 2 > in.length();
            return outside || in.u16(place) == 0 ? -1 : in.u16(place);
        }

        @Override
        void step(int entry) {
            if (at == line.size() && !marked || line.isEmpty()) {
                return;
            }
            replace(line.get(mark), replacement(in.u16(entry + 4), line.get(mark).id));
            Glyph g = line.get(Math.min(at, line.size() - 1));
            replace(g, replacement(in.u16(entry + 6), g.id));
            if (starts(entry) && at < line.size()) {
                marked = true;
                mark = at;
            }
        }
    }

    /** Makes one glyph of several. */
    private final class Ligatures extends StateMachine {

        private static final int LAST = 0x80000000;
        private static final int STORE = 0x40000000;

        /** Where the glyphs are that may become one. */
        private final int[] stack = new int[64];
        private int size;

        Ligatures(Bytes in, boolean isWide, List<Glyph> line) {
            super(in, isWide, isWide ? 2 : 0, font.glyphCount(), line);
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return (flags(entry) & (wide ? 0x2000 : 0x3FFF)) != 0;
        }

        /** Where the actions of an entry start. */
        int actions(int entry) {
            int all = offset(4);
            return wide ? all + 4 * in.u16(entry + 4) : aligned(flags(entry) & 0x3FFF, all, 4);
        }

        /** Older tables count from their start; what is before the list is far outside. */
        private int aligned(int place, int list, int size) {
            return place < list ? Integer.MAX_VALUE / 2 : place - (place - list) % size;
        }

        /** What a glyph adds to the place of the ligature, or -1 if the action does not fit it. */
        int component(int action, int glyph) {
            int offset = action << 2 >> 2;
            int place = wide ? offset(5) + 2 * (glyph + offset) : aligned(2 * (glyph + offset), offset(5), 2);
            return place < offset(5) || place + 2 > in.length() ? -1 : in.u16(place);
        }

        /** Where the ligature with this sum is, or -1. */
        int ligature(int sum) {
            int place = wide ? offset(6) + 2 * sum : aligned(sum, offset(6), 2);
            return place + 2 > in.length() ? -1 : place;
        }

        private int position(int i) {
            return stack[i % stack.length];
        }

        @Override
        void step(int entry) {
            if (starts(entry)) {
                if (size > 0 && position(size - 1) == at) {
                    size--;
                }
                stack[size++ % stack.length] = at;
            }
            if (!acts(entry) || size == 0 || at >= line.size()) {
                return;
            }
            int end = at;
            int cursor = size;
            int sum = 0;
            int action = 0;
            for (int next = actions(entry); (action & LAST) == 0; next += 4) {
                if (cursor == 0) {
                    size = 0;
                    break;
                }
                at = position(--cursor);
                if (next + 4 > in.length()) {
                    break;
                }
                action = in.i32(next);
                int part = at < line.size() ? component(action, line.get(at).id) : -1;
                if (part < 0) {
                    break;
                }
                sum += part;
                if ((action & (STORE | LAST)) != 0) {
                    int place = ligature(sum);
                    if (place < 0) {
                        break;
                    }
                    sum = wide ? sum : (place - offset(6)) / 2;
                    replace(line.get(at), in.u16(place));
                    int last = position(size - 1) + 1;
                    while (size - 1 > cursor) {
                        replace(line.get(position(--size)), DELETED);
                    }
                    Glyph.merge(line, position(cursor), last);
                }
            }
            at = end;
        }
    }

    /** Adds glyphs before or after the current one, and one that was marked before. */
    private final class Insertion extends StateMachine {

        private int mark;

        Insertion(Bytes in, boolean isWide, List<Glyph> line) {
            super(in, isWide, 4, font.glyphCount(), line);
        }

        @Override
        boolean starts(int entry) {
            return (flags(entry) & 0x8000) != 0;
        }

        @Override
        boolean acts(int entry) {
            return (flags(entry) & 0x3FF) != 0 && (in.u16(entry + 4) != NONE || in.u16(entry + 6) != NONE);
        }

        /** Those from this index in the list of all that are inserted. */
        int[] inserted(int first, int count) {
            int place = offset(4) + 2 * first;
            int[] glyphs = new int[first == NONE || place + 2 * count > in.length() ? 0 : count];
            for (int i = 0; i < glyphs.length; i++) {
                glyphs[i] = in.u16(place + 2 * i);
            }
            return glyphs;
        }

        @Override
        void step(int entry) {
            int flags = flags(entry);
            int here = at;
            if (in.u16(entry + 6) != NONE) {
                int count = flags & 0x1F;
                if (!spend(count + 2 * (at - mark))) {
                    return;
                }
                at = mark;
                insert(inserted(in.u16(entry + 6), count), (flags & 0x400) != 0);
                at = Math.min(here + count, line.size());
            }
            if ((flags & 0x8000) != 0) {
                mark = here;
            }
            if (in.u16(entry + 4) != NONE) {
                int count = flags >> 5 & 0x1F;
                if (!spend(count)) {
                    return;
                }
                int end = at;
                insert(inserted(in.u16(entry + 4), count), (flags & 0x800) != 0);
                at = (flags & DO_NOT_ADVANCE) != 0 ? end : Math.min(end + count, line.size());
            }
        }

        /** What is inserted takes all but the glyph from the one it goes next to. */
        private void insert(int[] glyphs, boolean before) {
            if (line.isEmpty()) {
                return;
            }
            boolean end = at == line.size();
            Glyph model = line.get(end ? at - 1 : at);
            int place = end || before ? at : at + 1;
            Glyph source = before && !end ? model : model.copy();
            for (int glyph : glyphs) {
                if (glyph == DELETED) {
                    source.delete();
                }
                Glyph added = source.copy();
                added.id = glyph;
                font.gdef().classify(added, added.kind);
                source.kind = added.kind;
                source.markClass = added.markClass;
                line.add(place++, added);
            }
        }
    }

    /** Adds all glyphs that these can become. */
    void close(GlyphSet glyphs) {
        for (int before = 0; before != glyphs.count(); ) {
            before = glyphs.count();
            for (Chain chain : chains()) {
                for (Part part : chain.parts) {
                    close(part, glyphs);
                }
            }
        }
    }

    private void close(Part part, GlyphSet glyphs) {
        StateMachine machine = machine(part, List.of());
        if (machine == null) {
            for (int glyph : part.type == 4 ? glyphs.all() : new int[0]) {
                glyphs.add(AppleLookup.value(part.in, glyph, 2, font.glyphCount(), -1));
            }
            return;
        }
        Map<Integer, List<Integer>> members = new HashMap<>();
        List<StateMachine.Step> steps = machine.steps(glyphs, members);
        Set<Integer> entries = new HashSet<>();
        for (StateMachine.Step step : steps) {
            entries.add(step.entry());
        }
        if (machine instanceof Contextual contextual) {
            Set<Integer> tables = new HashSet<>();
            for (int entry : entries) {
                tables.add(machine.in.u16(entry + 4));
                tables.add(machine.in.u16(entry + 6));
            }
            int[] all = glyphs.all();
            for (int which : tables) {
                for (int glyph : all) {
                    glyphs.add(contextual.replacement(which, glyph));
                }
            }
        } else if (machine instanceof Ligatures ligatures) {
            new LigatureClosure(ligatures, steps, members, glyphs).run();
        } else if (machine instanceof Insertion insertion) {
            for (int entry : entries) {
                for (int[] list : new int[][]{insertion.inserted(machine.in.u16(entry + 6), machine.flags(entry) & 0x1F),
                        insertion.inserted(machine.in.u16(entry + 4), machine.flags(entry) >> 5 & 0x1F)}) {
                    for (int glyph : list) {
                        glyphs.add(glyph);
                    }
                }
            }
        }
    }

    /** What may be at one place of the stack: classes, and ligatures as negative numbers; and what may be below it. */
    private static final class Place {

        private final Set<Integer> items;
        private final Set<Place> below;

        Place(Set<Integer> items, Set<Place> below) {
            this.items = items;
            this.below = below;
        }
    }

    /** Finds the ligatures that some glyphs can become: follows what may be on top of the stack in each state. */
    private static final class LigatureClosure {

        private static final int LONGEST = 64;

        private final Ligatures ligatures;
        private final List<StateMachine.Step> steps;
        private final Map<Integer, List<Integer>> members;
        private final GlyphSet glyphs;
        private final Map<Integer, Set<Place>> tops = new HashMap<>();
        private final Map<Integer, Place> pushed = new HashMap<>();
        private final Map<Integer, Place> made = new HashMap<>();
        private final Set<Integer> repeated = new HashSet<>();
        private boolean changed = true;

        LigatureClosure(Ligatures ligatures, List<StateMachine.Step> steps, Map<Integer, List<Integer>> members, GlyphSet glyphs) {
            this.ligatures = ligatures;
            this.steps = steps;
            this.members = members;
            this.glyphs = glyphs;
        }

        void run() {
            Map<Integer, Way> ways = new LinkedHashMap<>();
            for (StateMachine.Step step : steps) {
                if ((ligatures.flags(step.entry()) & StateMachine.DO_NOT_ADVANCE) != 0) {
                    repeated.add(step.next());
                }
                if (!tops.containsKey(step.state())) {
                    tops.put(step.state(), new LinkedHashSet<>());
                    pushed.put(step.state(), new Place(new HashSet<>(), new LinkedHashSet<>()));
                    made.put(step.state(), new Place(new HashSet<>(), new LinkedHashSet<>()));
                }
            }
            for (StateMachine.Step step : steps) {
                if (ligatures.starts(step.entry()) || ligatures.acts(step.entry()) || step.next() != step.state()) {
                    int key = step.state() << 16 | step.entry();
                    if (!ways.containsKey(key)) {
                        ways.put(key, new Way(step));
                    }
                    ways.get(key).kinds.add(step.kind());
                }
            }
            while (changed) {
                changed = false;
                for (Way way : ways.values()) {
                    way.go();
                }
            }
        }

        private <T> void add(Set<T> to, Set<T> more) {
            if (to != more) {
                changed |= to.addAll(more);
            }
        }

        /** All steps from one state with the same entry, and what they put on the stack. */
        private final class Way {

            private final StateMachine.Step step;
            private final Set<Place> before;
            private final Set<Place> after;
            private final Set<Integer> kinds = new HashSet<>();
            private final Set<Place> top;
            private int size = -1;

            Way(StateMachine.Step step) {
                this.step = step;
                before = tops.get(step.state());
                after = tops.get(step.next());
                top = !ligatures.starts(step.entry()) ? before
                        : Set.of(new Place(kinds, repeated.contains(step.state()) ? new LinkedHashSet<>() : before));
            }

            void go() {
                if (top == before) {
                    add(after, before);
                } else {
                    Set<Place> below = top.iterator().next().below;
                    if (below != before) {
                        add(below, before);
                        add(below, below(before));
                    }
                    put(pushed.get(step.next()), kinds, below);
                }
                if (ligatures.acts(step.entry())) {
                    act();
                }
            }

            /** Puts these items on top of the stack, in the place that the next state has for them. */
            private void put(Place place, Set<Integer> items, Set<Place> below) {
                add(place.items, items);
                add(place.below, below);
                add(after, Set.of(place));
            }

            private Set<Place> below(Set<Place> places) {
                Set<Place> all = new LinkedHashSet<>();
                for (Place place : places) {
                    all.addAll(place.below);
                }
                return all;
            }

            /** Takes one place after the other, unless nothing is new since the last time. */
            private void act() {
                List<Set<Place>> places = new ArrayList<>();
                List<Set<Integer>> items = new ArrayList<>();
                Set<Place> now = top;
                int sizes = 0;
                int action = 0;
                for (int at = ligatures.actions(step.entry()); (action & Ligatures.LAST) == 0 && !now.isEmpty()
                        && at + 4 <= ligatures.in.length() && places.size() < LONGEST; at += 4) {
                    action = ligatures.in.i32(at);
                    Set<Integer> all = new HashSet<>();
                    for (Place place : now) {
                        all.addAll(place.items);
                    }
                    now = below(now);
                    items.add(all);
                    places.add(now);
                    sizes += 1 + all.size() + now.size();
                }
                if (sizes == size) {
                    return;
                }
                size = sizes;
                Set<Integer> sums = new HashSet<>(List.of(0));
                for (int i = 0; i < places.size() && !sums.isEmpty(); i++) {
                    action = ligatures.in.i32(ligatures.actions(step.entry()) + 4 * i);
                    Set<Integer> parts = parts(action, items.get(i));
                    Set<Integer> more = new HashSet<>();
                    for (int sum : sums) {
                        for (int part : parts) {
                            more.add(sum + part);
                        }
                    }
                    sums = (action & (Ligatures.STORE | Ligatures.LAST)) == 0 ? more : store(more, places.get(i));
                }
            }

            /** What the glyphs that may be at one place add. */
            private Set<Integer> parts(int action, Set<Integer> items) {
                Set<Integer> parts = new HashSet<>();
                for (int which : items) {
                    for (int glyph : which < 0 ? List.of(-1 - which) : members.get(which)) {
                        parts.add(ligatures.component(action, glyph));
                    }
                }
                parts.remove(-1);
                return parts;
            }

            /** Keeps the ligatures with these sums, which then are on the stack above what is left. */
            private Set<Integer> store(Set<Integer> sums, Set<Place> left) {
                Set<Integer> found = new HashSet<>();
                Set<Integer> places = new HashSet<>();
                for (int sum : sums) {
                    int place = ligatures.ligature(sum);
                    if (place >= 0) {
                        glyphs.add(ligatures.in.u16(place));
                        found.add(-1 - ligatures.in.u16(place));
                        places.add(ligatures.wide ? sum : (place - ligatures.offset(6)) / 2);
                    }
                }
                if (!found.isEmpty()) {
                    put(made.get(step.next()), found, left);
                }
                return places;
            }
        }
    }
}
