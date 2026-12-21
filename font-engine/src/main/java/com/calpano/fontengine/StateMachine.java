package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walks over a line of glyphs as Apple's tables say: each glyph has a class, and by that and the state before, an entry of
 * the table says what to do and which state is next. What an entry does is up to the kind of table.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
abstract class StateMachine {

    static final int DELETED = 0xFFFF;
    static final int DO_NOT_ADVANCE = 0x4000;
    private static final int END_OF_TEXT = 0;
    private static final int OUT_OF_BOUNDS = 1;
    private static final int DELETED_GLYPH = 2;
    private static final int MOST_CLASSES = 512;
    private static final int OPERATIONS = 65536;

    /** From the start of the state table; it may go on after its end. */
    final Bytes in;
    /** Whether it is of the newer kind, with larger numbers. */
    final boolean wide;
    final int glyphCount;
    final List<Glyph> line;
    /** Where we are in the line; at its end, once all glyphs are done. */
    int at;
    /** How much more may be done, to end if a font never does: shared by all tables that change the line. */
    int[] budget = budget(0);
    private final int extra;
    private final int classes;
    private final Bytes classTable;
    private final int states;
    private final int entries;

    /** @param extra how many bytes an entry has for the kind of table */
    StateMachine(Bytes in, boolean wide, int extra, int glyphCount, List<Glyph> line) {
        this.in = in;
        this.wide = wide;
        this.extra = extra;
        this.glyphCount = glyphCount;
        this.line = line;
        classes = offset(0);
        classTable = in.from(offset(1));
        states = offset(2);
        entries = offset(3);
        if (classes < 4) {
            throw new IllegalArgumentException("font has a state table with " + classes + " classes");
        }
    }

    /** The number with this index of those at the start, most of which are offsets. */
    final int offset(int i) {
        return wide ? in.u32(4 * i) : in.u16(2 * i);
    }

    /** Whether an entry remembers something. */
    abstract boolean starts(int entry);

    /** Whether an entry changes something. */
    abstract boolean acts(int entry);

    /** Does what an entry says, but does not go on to the next glyph. */
    abstract void step(int entry);

    /** How much may be done for a line of so many glyphs. */
    static int[] budget(int glyphs) {
        return new int[]{Math.max(OPERATIONS, 4096 * glyphs)};
    }

    /** Whether something of this size may still be done. */
    final boolean spend(int size) {
        budget[0] -= size;
        return budget[0] > 0;
    }

    final int flags(int entry) {
        return in.u16(entry + 2);
    }

    /** The class that the table gives a glyph, or -1. */
    private int named(int glyph) {
        if (glyph == DELETED) {
            return DELETED_GLYPH;
        }
        if (wide) {
            return AppleLookup.value(classTable, glyph, 2, glyphCount, -1);
        }
        int i = glyph - classTable.u16(0);
        int own = i < 0 || i >= classTable.u16(2) ? OUT_OF_BOUNDS : classTable.u8(4 + i);
        return own == OUT_OF_BOUNDS ? -1 : own;
    }

    private int classOf(int glyph) {
        int own = named(glyph);
        return own < 0 ? OUT_OF_BOUNDS : own;
    }

    /** Where the entry is. */
    private int entry(int state, int kind) {
        int i = state * classes + (kind >= classes ? OUT_OF_BOUNDS : kind);
        return entries + (4 + extra) * (wide ? in.u16(states + 2 * i) : in.u8(states + i));
    }

    private int next(int entry) {
        return wide ? in.u16(entry) : (in.u16(entry) - states) / classes;
    }

    /** Whether the table has anything to do for one of the glyphs. */
    final boolean concerns() {
        for (Glyph g : line) {
            int kind = named(g.id);
            if (kind < 0) {
                continue;
            }
            if (classes > MOST_CLASSES) {
                return true;
            }
            int entry = kind < classes ? entry(0, kind) : -1;
            if (entry >= 0 && (next(entry) != 0 || starts(entry) || acts(entry))) {
                return true;
            }
        }
        return false;
    }

    final void run() {
        int state = 0;
        at = 0;
        while (true) {
            int entry = entry(state, at < line.size() ? classOf(line.get(at).id) : END_OF_TEXT);
            boolean stays = (flags(entry) & DO_NOT_ADVANCE) != 0;
            step(entry);
            state = next(entry);
            if (at == line.size()) {
                return;
            }
            if (!stays || budget[0]-- <= 0) {
                at++;
            }
        }
    }

    /** A way from one state to the next, by glyphs of one class, or the end of the text. */
    record Step(int state, int kind, int entry, int next) {
    }

    /** All ways that a text of these glyphs can take; to {@code members}, it adds the glyphs of each class. */
    final List<Step> steps(GlyphSet glyphs, Map<Integer, List<Integer>> members) {
        members.put(END_OF_TEXT, new ArrayList<>());
        members.put(OUT_OF_BOUNDS, new ArrayList<>());
        members.put(DELETED_GLYPH, new ArrayList<>(List.of(DELETED)));
        for (int glyph : glyphs.all()) {
            int kind = classOf(glyph) >= classes ? OUT_OF_BOUNDS : classOf(glyph);
            if (!members.containsKey(kind)) {
                members.put(kind, new ArrayList<>());
            }
            members.get(kind).add(glyph);
        }
        List<Step> steps = new ArrayList<>();
        Set<Integer> seen = new HashSet<>(List.of(0));
        List<Integer> open = new ArrayList<>(seen);
        while (!open.isEmpty()) {
            int state = open.remove(open.size() - 1);
            for (int kind : members.keySet()) {
                int entry = entry(state, kind);
                steps.add(new Step(state, kind, entry, next(entry)));
                if (seen.add(next(entry))) {
                    open.add(next(entry));
                }
            }
        }
        return steps;
    }
}
