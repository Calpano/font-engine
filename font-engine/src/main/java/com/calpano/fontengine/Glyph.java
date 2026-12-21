package com.calpano.fontengine;

import java.util.List;

/** A glyph while it is shaped. */
final class Glyph {

    static final int BASE = 2;
    static final int LIGATURE = 4;
    static final int MARK = 8;

    int character;
    int id;
    int cluster;
    /** Which features are applied to it, by the bits that {@link Plan} gives them. */
    int mask;

    /** The general category of the character, see {@link Unicode}. */
    int category;
    /** Where it goes among the marks of a letter; 0 for all that is no mark. */
    int order;
    /** Whether the character is one that is not seen. */
    private boolean ignorable;
    /** Whether rules that replace glyphs see it all the same. */
    boolean hidden;
    /** Whether it belongs to the character before, also when the direction changes. */
    boolean continuation;
    /** For a space that the font does not have: how wide it is, see {@link Spaces}. */
    int space;

    /** Which syllable it is in, and in the lowest 4 bits, the kind of that; 0 for none. */
    int syllable;
    /** What it is to the rules of its script. */
    int type;
    /** Where it goes in its syllable, or how it joins others. */
    int place;

    /** {@link #BASE}, {@link #LIGATURE}, {@link #MARK}, or 0 for others; the same bits as in the flags of lookups. */
    int kind;
    int markClass;
    boolean substituted;
    boolean ligated;
    boolean multiplied;

    /** What was made from one ligature or sequence has the same number; 0 for none. */
    int ligature;
    /** Which part of that a mark belongs to or this is, from 1; 0 for the ligature itself. */
    int component;
    /** How many parts a ligature has. */
    int components = 1;

    double advance;
    double dx;
    double dy;
    /** How far away in the list the glyph is that this one hangs on, or 0. */
    int parent;
    boolean cursive;
    /** Whether Apple's rules have removed it: it stays until all glyphs are placed. */
    boolean deleted;

    Glyph(int character, int cluster) {
        this.cluster = cluster;
        become(character);
    }

    /** Makes it another character, with all that follows from that. */
    void become(int c) {
        character = c;
        category = Unicode.category(c);
        order = Unicode.isMarkCategory(category) ? Unicode.order(c) : 0;
        ignorable = Unicode.isIgnorable(c);
        hidden = Unicode.isMongolianSelector(c) || c >= 0xE0020 && c <= 0xE007F || c == Unicode.GRAPHEME_JOINER;
        continuation = Unicode.isMarkCategory(category);
    }

    /** Marks it as removed. */
    void delete() {
        deleted = true;
        hidden = true;
        category = Unicode.FORMAT;
        order = 0;
    }

    boolean isMark() {
        return kind == MARK;
    }

    /** Whether the character is a mark, whatever the font makes of it. */
    boolean isMarkCharacter() {
        return Unicode.isMarkCategory(category);
    }

    boolean isIgnorable() {
        return ignorable && !substituted;
    }

    boolean isNonJoiner() {
        return character == Unicode.NON_JOINER;
    }

    boolean isJoiner() {
        return character == Unicode.JOINER;
    }

    /** Whether it was made of several, and is still whole. */
    boolean isLigated() {
        return ligated && !multiplied;
    }

    /** How many parts it has, for a ligature that is made of ligatures. */
    int parts() {
        return kind == LIGATURE && component == 0 ? components : 1;
    }

    /** The same as a part of a ligature: of glyphs that were made from one, only the first counts. */
    int partsInLigature() {
        return multiplied && component != 0 ? 0 : parts();
    }

    Glyph copy() {
        Glyph copy = new Glyph(character, cluster);
        copy.id = id;
        copy.mask = mask;
        copy.category = category;
        copy.order = order;
        copy.hidden = hidden;
        copy.continuation = continuation;
        copy.space = space;
        copy.syllable = syllable;
        copy.type = type;
        copy.place = place;
        copy.kind = kind;
        copy.markClass = markClass;
        copy.substituted = substituted;
        copy.ligated = ligated;
        copy.multiplied = multiplied;
        copy.ligature = ligature;
        copy.component = component;
        copy.components = components;
        copy.advance = advance;
        copy.dx = dx;
        copy.dy = dy;
        copy.deleted = deleted;
        return copy;
    }

    /** Gives all from {@code from} up to before {@code to} the first cluster, and all that share one with them. */
    static void merge(List<Glyph> line, int from, int to) {
        if (to - from < 2) {
            return;
        }
        int cluster = line.get(from).cluster;
        for (int i = from; i < to; i++) {
            cluster = Math.min(cluster, line.get(i).cluster);
        }
        int end = to;
        while (end < line.size() && line.get(end - 1).cluster == line.get(end).cluster) {
            end++;
        }
        int start = from;
        while (start > 0 && line.get(start - 1).cluster == line.get(start).cluster) {
            start--;
        }
        for (int i = start; i < end; i++) {
            line.get(i).cluster = cluster;
        }
    }

    /** Turns the order of all from {@code from} up to before {@code to} around. */
    static void reverse(List<Glyph> line, int from, int to) {
        for (int a = from, b = to - 1; a < b; a++, b--) {
            line.set(a, line.set(b, line.get(a)));
        }
    }

    /** Puts the one at {@code from} at {@code to}, and moves those between. */
    static void move(List<Glyph> line, int from, int to) {
        line.add(to, line.remove(from));
    }

    /** Removes one. Its cluster goes to a neighbour, unless that has it already. */
    static void remove(List<Glyph> line, int i) {
        int cluster = line.get(i).cluster;
        boolean shared = i + 1 < line.size() && line.get(i + 1).cluster == cluster
                || i > 0 && line.get(i - 1).cluster == cluster;
        if (!shared) {
            if (i > 0) {
                int old = line.get(i - 1).cluster;
                for (int k = i - 1; cluster < old && k >= 0 && line.get(k).cluster == old; k--) {
                    line.get(k).cluster = cluster;
                }
            } else if (i + 1 < line.size()) {
                merge(line, i, i + 2);
            }
        }
        line.remove(i);
    }
}
