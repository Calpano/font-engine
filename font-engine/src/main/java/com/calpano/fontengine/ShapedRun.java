package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A piece of text in one script and one direction, on its way from characters to placed glyphs.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class ShapedRun {

    private static final int FRACTION_SLASH = 0x2044;
    private static final String COMMON = "abvm blwm ccmp locl rlig";
    private static final String JOINED = "mark mkmk";
    private static final String HORIZONTAL = "calt clig curs dist liga rclt";
    private static final String CHOSEN = "frac numr dnom";
    static final String USUAL = COMMON + ' ' + JOINED + ' ' + HORIZONTAL + ' ' + CHOSEN + " kern rvrn ltra ltrm rtla rtlm rand "
            + Vertical.FEATURE;

    /** Which way the glyphs go. */
    enum Way {
        RIGHT, LEFT, DOWN
    }

    final Font font;
    /** Null if all characters go with any script. */
    final Script script;
    /** Glyphs in the order of the text; once they are placed, from left to right, or from top to bottom. */
    List<Glyph> line = new ArrayList<>();
    /** Whether the glyphs go from right to left. */
    boolean leftwards;
    /** Whether they go down, and stand upright. Then advances are negative, as y goes upwards. */
    final boolean down;
    /** What is around the piece in the text. */
    String before = "";
    String after = "";
    final Plan plan;
    final ScriptShaper shaper;
    private final Gsub gsub;
    private final String language;
    private final Map<String, Integer> asked;
    /** Apple's rules to replace glyphs, if the font has them and they are used. */
    private final Morx morx;
    /** Whether the table {@code GPOS} moves the glyphs. */
    private final boolean positioned;
    /** Whether Apple's table {@code kerx} is there and used, unless {@link #positioned}. */
    private final boolean extended;
    /** Older kerning, or null if it is not used. */
    private final List<Kern.Part> kern;
    /** Whether marks are put on letters by their boxes. */
    private final boolean guessed;

    ShapedRun(Font font, Script script, Way way, String language, Map<String, Integer> asked) {
        this.font = font;
        this.script = script;
        this.language = language;
        this.asked = asked;
        leftwards = way == Way.LEFT;
        down = way == Way.DOWN;
        plan = new Plan(font, script, Languages.tags(language));
        morx = down && font.gsub() != null ? null : Morx.of(font);
        ScriptShaper usual = down && (script == Script.ARABIC || script == Script.SYRIAC) ? new ScriptShaper()
                : ScriptShaper.of(script, plan.gsub.script());
        shaper = morx == null || usual.getClass() == ScriptShaper.class ? usual : new ScriptShaper.ByFont();
        plan.enable("rvrn", 0);
        plan.pause(null);
        if (leftwards) {
            plan.enable("rtla", 0);
            plan.add("rtlm", 0);
        } else if (!down) {
            plan.enable("ltra", 0);
            plan.enable("ltrm", 0);
        }
        plan.addAll(CHOSEN, 0);
        plan.add("rand", Plan.GLOBAL | Plan.RANDOM, 255);
        shaper.features(plan, script);
        plan.enableAll(COMMON, 0);
        plan.enableAll(JOINED, Plan.MANUAL_JOINERS);
        if (down) {
            plan.enable(Vertical.FEATURE, Plan.ANYWHERE);
        } else {
            plan.enableAll(HORIZONTAL, 0);
            plan.enable("kern", Plan.FALLBACK);
        }
        for (Map.Entry<String, Integer> e : asked.entrySet()) {
            plan.add(e.getKey(), Plan.GLOBAL, e.getValue());
        }
        shaper.override(plan);
        plan.compile();
        gsub = font.gsub() == null ? null : new Gsub(font.gsub(), font.gdef());
        boolean rules = font.gpos() != null
                && (shaper.positioningScript() == null || shaper.positioningScript().equals(plan.gpos.script()));
        boolean apple = Kern.parts(font.table("kerx"), true) != null;
        boolean instead = apple && (morx != null || font.gsub() == null || !rules);
        positioned = rules && !instead;
        boolean kerned = positioned && plan.moves(down ? "vkrn" : "kern");
        extended = apple && !kerned;
        kern = extended || kerned || !usual.placesItself() ? null : Kern.parts(font.table("kern"), false);
        guessed = !positioned && !extended && (kern == null || !Kern.hasCross(kern)) && usual.placesItself();
    }

    /** Shapes the part of the text from {@code start} up to before {@code end}. */
    void shape(String text, int start, int end) {
        before = text.substring(0, start);
        after = text.substring(end);
        boolean mirrored = leftwards;
        characters(text, start, end);
        turn();
        shaper.prepare(this);
        if (mirrored) {
            mirror();
        }
        if (down && plan.mask(Vertical.FEATURE) == 0) {
            stand();
        }
        Normalizer.apply(this);
        fractions();
        shaper.masks(this);
        if (guessed) {
            MarkFallback.simplify(line);
        }
        for (Glyph g : line) {
            boolean mark = g.category == Unicode.NONSPACING_MARK && !g.isIgnorable();
            font.gdef().classify(g, mark ? Glyph.MARK : Glyph.BASE);
        }
        if (morx != null) {
            morx.apply(this, language, asked);
        }
        if (positioned) {
            removeDeleted();
        }
        for (int i = 0; morx == null && i < plan.stages(); i++) {
            if (gsub != null) {
                gsub.run(line, plan.stage(i));
            }
            if (plan.pause(i) != null) {
                plan.pause(i).run(this);
            }
        }
        position();
        if (leftwards) {
            Glyph.reverse(line, 0, line.size());
        }
        removeDeleted();
        hide();
        shaper.finish(this);
    }

    /** Whether the rules in the stage of a feature would change these glyphs. */
    boolean would(String feature, boolean withoutContext, int... glyphs) {
        return gsub != null && gsub.would(plan.stageOf(feature), glyphs, withoutContext);
    }

    private void characters(String text, int start, int end) {
        for (int i = start; i < end; ) {
            int c = text.codePointAt(i);
            Glyph g = new Glyph(c, i);
            g.mask = plan.everywhere();
            Glyph before = line.isEmpty() ? null : line.get(line.size() - 1);
            if (c >= 0x1F3FB && c <= 0x1F3FF || g.isJoiner() || c == 0xFF9E || c == 0xFF9F || c >= 0xE0020 && c <= 0xE007F) {
                g.continuation = true;
            } else if (before != null && Unicode.isRegional(c)) {
                g.continuation = Unicode.isRegional(before.character) && !before.continuation;
            } else if (before != null && before.isJoiner() && Unicode.isPicture(c)) {
                g.continuation = true;
            }
            line.add(g);
            i += Character.charCount(c);
        }
        if (start == 0 && line.get(0).isMarkCharacter() && font.glyph(Unicode.DOTTED_CIRCLE) != 0) {
            Glyph circle = new Glyph(Unicode.DOTTED_CIRCLE, start);
            circle.mask = line.get(0).mask;
            line.add(0, circle);
        }
        for (int i = 0; i < line.size(); ) {
            int next = grapheme(i);
            Glyph.merge(line, i, next);
            i = next;
        }
    }

    /** Where the characters that belong together end. */
    private int grapheme(int i) {
        int end = i + 1;
        while (end < line.size() && line.get(end).continuation) {
            end++;
        }
        return end;
    }

    /** Rules expect glyphs in the usual direction of the script; only numbers go to the right in all scripts. */
    private void turn() {
        Script.Way usual = script == null ? Script.Way.RIGHTWARDS : script.way();
        if (usual == Script.Way.LEFTWARDS && !leftwards) {
            boolean number = false;
            boolean letter = false;
            for (Glyph g : line) {
                letter |= Unicode.isLetterCategory(g.category);
                number |= g.category == Unicode.DIGIT || Unicode.isRegional(g.character);
            }
            usual = number && !letter ? Script.Way.RIGHTWARDS : usual;
        }
        if (down || usual == Script.Way.ANY || leftwards == (usual == Script.Way.LEFTWARDS)) {
            return;
        }
        for (int i = 0; i < line.size(); ) {
            int next = grapheme(i);
            Glyph.reverse(line, i, next);
            i = next;
        }
        Glyph.reverse(line, 0, line.size());
        leftwards = !leftwards;
    }

    /** The font has no feature for vertical text, but maybe characters. */
    private void stand() {
        for (Glyph g : line) {
            int c = Vertical.form(g.character);
            if (font.glyph(c) != 0) {
                g.character = c;
            }
        }
    }

    private void mirror() {
        int mask = plan.mask("rtlm");
        for (Glyph g : line) {
            int c = Unicode.mirrored(g.character);
            if (c != g.character && font.glyph(c) != 0) {
                g.character = c;
            } else {
                g.mask |= mask;
            }
        }
    }

    /** Numbers around the slash for fractions get its features. */
    private void fractions() {
        int all = plan.mask("frac");
        int above = plan.mask("numr");
        int below = plan.mask("dnom");
        if (all == 0 && (above == 0 || below == 0)) {
            return;
        }
        for (int i = 0; i < line.size(); i++) {
            if (line.get(i).character != FRACTION_SLASH) {
                continue;
            }
            int start = i;
            while (start > 0 && line.get(start - 1).category == Unicode.DIGIT) {
                start--;
            }
            int end = i + 1;
            while (end < line.size() && line.get(end).category == Unicode.DIGIT) {
                end++;
            }
            if (start == i || end == i + 1) {
                continue;
            }
            for (int k = start; k < end; k++) {
                line.get(k).mask |= all | (k == i ? 0 : k < i == !leftwards ? above : below);
            }
            i = end - 1;
        }
    }

    private void position() {
        for (Glyph g : line) {
            if (down) {
                g.advance = -font.verticalAdvance(g.id);
                g.dx = -((int) font.advance(g.id) / 2);
                g.dy = -font.verticalOrigin(g.id);
            } else {
                g.advance = font.advance(g.id);
            }
        }
        Spaces.widen(font, line, down);
        boolean flat = !extended && (kern == null || !Kern.hasWalk(kern));
        boolean shifts = morx == null && !positioned && !extended && (kern == null || !Kern.hasCross(kern)) && !leftwards;
        if (flat && shaper.markWidth() == ScriptShaper.MarkWidth.BEFORE_POSITIONING) {
            flatten(shifts);
        }
        if (positioned) {
            new Gpos(font.gpos(), font.gdef(), way()).run(line, plan.positions());
        }
        List<Kern.Part> parts = extended && !positioned ? Kern.parts(font.table("kerx"), true) : kern;
        if (parts != null) {
            Kern.apply(parts, this, plan.mask(down ? "vkrn" : "kern") != 0);
        }
        track();
        if (flat && shaper.markWidth() == ScriptShaper.MarkWidth.AFTER_POSITIONING) {
            flatten(shifts);
        }
        for (Glyph g : line) {
            if (g.isIgnorable()) {
                g.advance = 0;
                g.dx = down ? g.dx : 0;
                g.dy = down ? 0 : g.dy;
            }
        }
        for (int i = 0; i < line.size(); i++) {
            settle(leftwards ? line.size() - 1 - i : i);
        }
        if (guessed) {
            MarkFallback.apply(font, line, way());
        }
    }

    /** Adds what the font wants between letters, once for all characters that belong together. */
    private void track() {
        int more = Tracking.of(font, down);
        for (int i = 0; more != 0 && i < line.size(); i = grapheme(i)) {
            line.get(i).advance += more;
        }
    }

    private Way way() {
        return down ? Way.DOWN : leftwards ? Way.LEFT : Way.RIGHT;
    }

    /** Marks take no space. */
    private void flatten(boolean shifts) {
        for (Glyph g : line) {
            if (g.isMark()) {
                g.dx -= shifts && !down ? g.advance : 0;
                g.dy -= shifts && down ? g.advance : 0;
                g.advance = 0;
            }
        }
    }

    /** Moves a glyph with the one it hangs on, once that is in its place. */
    private void settle(int i) {
        Glyph g = line.get(i);
        if (g.parent == 0) {
            return;
        }
        int p = i + g.parent;
        g.parent = 0;
        if (p < 0 || p >= line.size()) {
            return;
        }
        settle(p);
        Glyph parent = line.get(p);
        if (g.cursive) {
            g.dx += down ? parent.dx : 0;
            g.dy += down ? 0 : parent.dy;
            return;
        }
        double back = down ? parent.dy : parent.dx;
        for (int k = p; k < i; k++) {
            back += leftwards ? line.get(k + 1).advance : -line.get(k).advance;
        }
        for (int k = i; k < p; k++) {
            back -= leftwards ? line.get(k + 1).advance : -line.get(k).advance;
        }
        g.dx += down ? 0 : back;
        g.dy += down ? back : 0;
    }

    /** Takes out what Apple's rules have removed. */
    private void removeDeleted() {
        for (int i = 0; morx != null && i < line.size(); i++) {
            if (line.get(i).deleted) {
                Glyph.remove(line, i--);
            }
        }
    }

    /** Characters that are not seen become empty. */
    private void hide() {
        int space = font.glyph(' ');
        for (int i = 0; i < line.size(); i++) {
            if (line.get(i).isIgnorable()) {
                if (space != 0) {
                    line.get(i).id = space;
                } else {
                    Glyph.remove(line, i--);
                }
            }
        }
    }
}
