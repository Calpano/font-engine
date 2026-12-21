package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/**
 * Korean: letters are put together to syllables, as characters if the font has them, or by its rules.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class HangulShaper extends ScriptShaper {

    static final String FEATURES = "ljmo vjmo tjmo";

    private static final String[] LETTERS = FEATURES.split(" ");

    @Override
    void features(Plan plan, Script script) {
        plan.addAll(FEATURES, 0);
    }

    @Override
    void override(Plan plan) {
        plan.add("calt", 0);
    }

    @Override
    Composition composition() {
        return Composition.NONE;
    }

    @Override
    MarkWidth markWidth() {
        return MarkWidth.KEPT;
    }

    private static boolean isLeading(int c) {
        return c >= 0x1100 && c <= 0x115F || c >= 0xA960 && c <= 0xA97C;
    }

    private static boolean isVowel(int c) {
        return c >= 0x1160 && c <= 0x11A7 || c >= 0xD7B0 && c <= 0xD7C6;
    }

    private static boolean isTrailing(int c) {
        return c >= 0x11A8 && c <= 0x11FF || c >= 0xD7CB && c <= 0xD7FB;
    }

    /** Whether it is a letter within a syllable, not one that starts it. */
    static boolean continues(int c) {
        return isVowel(c) || isTrailing(c);
    }

    private static boolean isSyllable(int c) {
        return c >= 0xAC00 && c <= 0xD7A3;
    }

    private static boolean isTone(int c) {
        return c == 0x302E || c == 0x302F;
    }

    private static int at(List<Glyph> in, int i) {
        return i < in.size() ? in.get(i).character : 0;
    }

    private static boolean isFlat(Font font, int c) {
        return font.glyph(c) != 0 && font.advance(font.glyph(c)) == 0;
    }

    @Override
    void prepare(ShapedRun run) {
        Font font = run.font;
        List<Glyph> in = run.line;
        List<Glyph> out = new ArrayList<>();
        run.line = out;
        int start = 0;
        int end = 0;
        for (int i = 0; i < in.size(); ) {
            int c = in.get(i).character;
            if (isTone(c)) {
                tone(font, in.get(i++), out, start < end && end == out.size() ? start : -1);
                start = end = out.size();
                continue;
            }
            start = out.size();
            int next = at(in, i + 1);
            if (isLeading(c) && isVowel(next)) {
                int last = isTrailing(at(in, i + 2)) ? at(in, i + 2) : 0;
                int size = last == 0 ? 2 : 3;
                int composed = Unicode.composed(c, next);
                composed = composed == 0 || last == 0 ? composed : Unicode.composed(composed, last);
                Glyph.merge(in, i, i + size);
                if (composed != 0 && font.glyph(composed) != 0) {
                    out.add(in.get(i));
                    in.get(i).character = composed;
                    end = start + 1;
                } else {
                    for (int k = 0; k < size; k++) {
                        in.get(i + k).place = k + 1;
                        out.add(in.get(i + k));
                    }
                    end = start + size;
                }
                i += size;
                continue;
            }
            Glyph g = in.get(i++);
            if (isSyllable(c)) {
                boolean open = (c - 0xAC00) % 28 == 0;
                boolean has = font.glyph(c) != 0;
                int composed = open && next != 0 ? Unicode.composed(c, next) : 0;
                if (composed != 0 && font.glyph(composed) != 0) {
                    Glyph.merge(in, i - 1, i + 1);
                    g.character = composed;
                    out.add(g);
                    i++;
                    end = start + 1;
                    continue;
                }
                if ((!has || open && isTrailing(next)) && takeApart(font, g, out)) {
                    if (has && open) {
                        in.get(i).place = 3;
                        out.add(in.get(i++));
                    }
                    end = out.size();
                    Glyph.merge(out, start, end);
                    continue;
                }
                end = has ? start + 1 : end;
            }
            out.add(g);
        }
    }

    /** Adds the letters of a syllable, if the font has them all. */
    private static boolean takeApart(Font font, Glyph g, List<Glyph> out) {
        int[] parts = Unicode.decomposed(g.character);
        int last = 0;
        if (isSyllable(parts[0])) {
            last = parts[1];
            parts = Unicode.decomposed(parts[0]);
        }
        if (font.glyph(parts[0]) == 0 || font.glyph(parts[1]) == 0 || last != 0 && font.glyph(last) == 0) {
            return false;
        }
        for (int k = 0; k < (last == 0 ? 2 : 3); k++) {
            Glyph part = g.copy();
            part.character = k < 2 ? parts[k] : last;
            part.place = k + 1;
            out.add(part);
        }
        return true;
    }

    /** Tone marks are written before their syllable. */
    private static void tone(Font font, Glyph tone, List<Glyph> out, int syllable) {
        boolean flat = isFlat(font, tone.character);
        if (syllable >= 0) {
            out.add(tone);
            if (!flat) {
                Glyph.merge(out, syllable, out.size());
                Glyph.move(out, out.size() - 1, syllable);
            }
        } else if (font.glyph(Unicode.DOTTED_CIRCLE) != 0) {
            Glyph circle = tone.copy();
            circle.character = Unicode.DOTTED_CIRCLE;
            out.add(flat ? circle : tone);
            out.add(flat ? tone : circle);
        } else {
            out.add(tone);
        }
    }

    @Override
    void masks(ShapedRun run) {
        int contextual = run.plan.mask("calt");
        for (Glyph g : run.line) {
            g.mask |= g.place == 0 ? 0 : run.plan.mask(LETTERS[g.place - 1]);
            if (isLeading(g.character) || isVowel(g.character) || isTrailing(g.character)) {
                g.mask &= ~contextual;
            }
        }
    }
}
