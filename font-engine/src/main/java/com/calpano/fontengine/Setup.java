package com.calpano.fontengine;

import java.util.List;
import java.util.Map;

/**
 * What shaping needs to know before it sees the text: which rules are applied, by the font, the script, the direction, the
 * language, and the features asked for. A {@link Font} keeps these, as texts share them; so nothing in here may change with a text.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Setup {

    private static final String COMMON = "abvm blwm ccmp locl rlig";
    private static final String JOINED = "mark mkmk";
    private static final String HORIZONTAL = "calt clig curs dist liga rclt";
    private static final String CHOSEN = "frac numr dnom";
    static final String USUAL = COMMON + ' ' + JOINED + ' ' + HORIZONTAL + ' ' + CHOSEN + " kern rvrn ltra ltrm rtla rtlm rand "
            + Vertical.FEATURE;

    private final Script script;
    private final ShapedRun.Way way;
    private final String language;
    private final Map<String, Integer> asked;

    final Plan plan;
    final ScriptShaper shaper;
    /** Apple's rules to replace glyphs, if the font has them and they are used. */
    final Morx morx;
    /** Whether the table {@code GPOS} moves the glyphs. */
    final boolean positioned;
    /** Whether Apple's table {@code kerx} is there and used, unless {@link #positioned}. */
    final boolean extended;
    /** Older kerning, or null if it is not used. */
    final List<Kern.Part> kern;
    /** Whether marks are put on letters by their boxes. */
    final boolean guessed;

    Setup(Font font, Script script, ShapedRun.Way way, String language, Map<String, Integer> asked) {
        this.script = script;
        this.way = way;
        this.language = language;
        this.asked = asked;
        boolean leftwards = way == ShapedRun.Way.LEFT;
        boolean down = way == ShapedRun.Way.DOWN;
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

    /** Whether it is for this; the script is null for characters that go with any. */
    boolean isFor(Script script, ShapedRun.Way way, String language, Map<String, Integer> asked) {
        return this.script == script && this.way == way
                && (language == null ? this.language == null : language.equals(this.language))
                && (this.asked == asked || this.asked.equals(asked));
    }
}
