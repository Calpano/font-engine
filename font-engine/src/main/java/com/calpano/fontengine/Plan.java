package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Which rules of a font are applied to which glyphs, and in which order: features come in stages, and each that is not for
 * all glyphs has bits of its own in {@link Glyph#mask}.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Plan {

    /** A feature for all glyphs, not only for those that the shaper of the script chooses. */
    static final int GLOBAL = 1;
    /** Rules must not pass over the characters that join, or keep apart. */
    static final int MANUAL_NON_JOINER = 2;
    static final int MANUAL_JOINER = 4;
    static final int MANUAL_JOINERS = MANUAL_NON_JOINER | MANUAL_JOINER;
    /** Rules only see one syllable at a time. */
    static final int SYLLABLE = 8;
    /** The shaper has something else if the font does not have it. */
    static final int FALLBACK = 16;
    /** Chooses among alternatives by chance. */
    static final int RANDOM = 32;

    /** Taken from any script of the font, if it does not have it for this one. */
    static final int ANYWHERE = 64;

    /** The bit that all glyphs have. */
    static final int ALL = 1 << 30;
    private static final int MOST = 255;

    /** What happens between two stages. */
    interface Pause {
        void run(ShapedRun run);
    }

    /** A lookup, and which glyphs it is for. */
    static final class Step {
        final int lookup;
        int mask;
        boolean passesNonJoiner;
        boolean passesJoiner;
        final boolean syllable;
        final boolean random;

        Step(int lookup, int mask, int flags) {
            this.lookup = lookup;
            this.mask = mask;
            passesNonJoiner = (flags & MANUAL_NON_JOINER) == 0;
            passesJoiner = (flags & MANUAL_JOINER) == 0;
            syllable = (flags & SYLLABLE) != 0;
            random = (flags & RANDOM) != 0;
        }
    }

    private static final class Setting {
        int flags;
        int most;
        int value;
        int stage;
        int bits;
        int shift;
        int number = -1;
        int position = -1;

        Setting(int flags, int value, int stage) {
            this.flags = flags;
            this.most = value;
            this.value = (flags & GLOBAL) != 0 ? value : 0;
            this.stage = stage;
        }
    }

    final Layout.Chosen gsub;
    final Layout.Chosen gpos;
    private final Layout substitution;
    private final Layout positioning;
    private final Map<String, Setting> settings = new TreeMap<>();
    private final List<Pause> pauses = new ArrayList<>();
    private final List<List<Step>> stages = new ArrayList<>();
    private List<Step> positions = new ArrayList<>();
    private int everywhere = ALL;

    Plan(Font font, Script script, List<String> languages) {
        String[] tags = script == null ? new String[0] : script.tags();
        substitution = font.gsub();
        positioning = font.gpos();
        Layout.Chosen none = new Layout.Chosen(null, false, -1, new HashMap<>());
        gsub = substitution == null ? none : substitution.choose(tags, languages);
        gpos = positioning == null ? none : positioning.choose(tags, languages);
    }

    /** Whether the font has the feature for this script. */
    boolean has(String tag) {
        return gsub.features().containsKey(tag) || gpos.features().containsKey(tag);
    }

    /** For all glyphs. */
    void enable(String tag, int flags) {
        add(tag, GLOBAL | flags, 1);
    }

    /** The same for several, with spaces between them. */
    void enableAll(String tags, int flags) {
        addAll(tags, GLOBAL | flags);
    }

    void addAll(String tags, int flags) {
        for (String tag : tags.split(" ")) {
            add(tag, flags, 1);
        }
    }

    /** For those glyphs that get its {@link #mask(String)}. */
    void add(String tag, int flags) {
        add(tag, flags, 1);
    }

    /** What is said last about a feature counts, but it stays where it was first. */
    void add(String tag, int flags, int value) {
        Setting now = new Setting(flags, value, pauses.size());
        Setting old = settings.get(tag);
        if (old == null) {
            settings.put(tag, now);
            return;
        }
        if ((flags & GLOBAL) != 0) {
            old.flags |= GLOBAL;
            old.most = now.most;
            old.value = now.value;
        } else {
            old.flags &= ~GLOBAL;
            old.most = Math.max(old.most, now.most);
        }
        old.flags |= flags & FALLBACK;
    }

    /** Ends a stage. */
    void pause(Pause pause) {
        pauses.add(pause);
    }

    /** To be called once all features are there. */
    void compile() {
        int next = 0;
        for (Map.Entry<String, Setting> e : settings.entrySet()) {
            Setting s = e.getValue();
            boolean plain = (s.flags & GLOBAL) != 0 && s.most == 1;
            int most = Math.min(s.most, MOST);
            int size = plain ? 0 : 32 - Integer.numberOfLeadingZeros(most);
            if (s.most == 0 || next + size >= 30) {
                continue;
            }
            Integer number = gsub.features().get(e.getKey());
            Integer position = gpos.features().get(e.getKey());
            if (number == null && position == null && (s.flags & ANYWHERE) != 0) {
                number = substitution == null ? null : substitution.feature(e.getKey());
                position = positioning == null ? null : positioning.feature(e.getKey());
            }
            s.number = number == null ? -1 : number;
            s.position = position == null ? -1 : position;
            if (number == null && position == null && (s.flags & FALLBACK) == 0) {
                continue;
            }
            if (plain) {
                s.bits = ALL;
                s.shift = 30;
            } else {
                s.shift = next;
                s.bits = (1 << next + size) - (1 << next);
                next += size;
                everywhere |= s.value << s.shift & s.bits;
            }
        }
        pause(null);
        for (int stage = 0; stage < pauses.size(); stage++) {
            stages.add(steps(substitution, gsub, stage, true));
        }
        positions = steps(positioning, gpos, 0, false);
    }

    private List<Step> steps(Layout layout, Layout.Chosen chosen, int stage, boolean substitutes) {
        Map<Integer, Step> steps = new TreeMap<>();
        if (chosen.required() >= 0) {
            Setting s = settings.get(layout.tag(chosen.required()));
            if (!substitutes || stage == (s == null || s.most == 0 ? 0 : s.stage)) {
                add(steps, layout.lookups(chosen.required()), ALL, 0);
            }
        }
        for (Setting s : settings.values()) {
            int number = substitutes ? s.number : s.position;
            if (s.bits != 0 && number >= 0 && (!substitutes || s.stage == stage)) {
                add(steps, layout.lookups(number), s.bits, s.flags);
            }
        }
        return new ArrayList<>(steps.values());
    }

    private static void add(Map<Integer, Step> steps, List<Integer> lookups, int mask, int flags) {
        for (int lookup : lookups) {
            Step step = new Step(lookup, mask, flags);
            Step old = steps.get(lookup);
            if (old == null) {
                steps.put(lookup, step);
            } else {
                old.mask |= mask;
                old.passesNonJoiner &= step.passesNonJoiner;
                old.passesJoiner &= step.passesJoiner;
            }
        }
    }

    /** What every glyph has from the start. */
    int everywhere() {
        return everywhere;
    }

    /** What a glyph needs so that the feature is applied to it; 0 if the font does not have it, or it is off. */
    int mask(String tag) {
        Setting s = settings.get(tag);
        return s == null || s.bits == 0 ? 0 : 1 << s.shift;
    }

    /** Whether the font has the feature to move glyphs, and it is on. */
    boolean moves(String tag) {
        Setting s = settings.get(tag);
        return s != null && s.bits != 0 && s.position >= 0;
    }

    /** Whether the feature is wanted, but not in the font. */
    boolean lacks(String tag) {
        Setting s = settings.get(tag);
        return s != null && s.bits != 0 && s.number < 0 && s.position < 0;
    }

    int stages() {
        return stages.size();
    }

    List<Step> stage(int i) {
        return stages.get(i);
    }

    /** What to do after a stage, or null. */
    Pause pause(int i) {
        return pauses.get(i);
    }

    List<Step> positions() {
        return positions;
    }

    /** The rules of the stage in which a feature is. */
    List<Step> stageOf(String tag) {
        Setting s = settings.get(tag);
        return s == null || s.bits == 0 ? Collections.emptyList() : stages.get(s.stage);
    }
}
