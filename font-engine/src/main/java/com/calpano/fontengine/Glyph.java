package com.calpano.fontengine;

/** A glyph while it is shaped. */
final class Glyph {

    static final int BASE = 2;
    static final int LIGATURE = 4;
    static final int MARK = 8;

    int character;
    int id;
    int cluster;
    /** {@link #BASE}, {@link #LIGATURE}, {@link #MARK}, or 0 for others; the same bits as in the flags of lookups. */
    int kind;
    int markClass;
    boolean substituted;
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

    Glyph(int character, int cluster) {
        this.character = character;
        this.cluster = cluster;
    }

    boolean isMark() {
        return kind == MARK;
    }

    boolean isIgnorable() {
        return !substituted && Unicode.isIgnorable(character);
    }

    /** How many parts it has, for a ligature that is made of ligatures. */
    int parts() {
        return kind == LIGATURE && component == 0 ? components : 1;
    }

    Glyph copy() {
        Glyph copy = new Glyph(character, cluster);
        copy.id = id;
        copy.kind = kind;
        copy.markClass = markClass;
        copy.substituted = substituted;
        copy.multiplied = multiplied;
        copy.ligature = ligature;
        copy.component = component;
        copy.components = components;
        return copy;
    }
}
