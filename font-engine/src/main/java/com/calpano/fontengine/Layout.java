package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What {@code GSUB} and {@code GPOS} have in common: which rules, called lookups, are for which script, language and feature. */
final class Layout {

    private static final String[] DEFAULTS = {"DFLT", "dflt", "latn"};

    private final Bytes table;
    private final Bytes features;
    private final Bytes lookups;
    /** The replaced features of a variable font at this point, or null. */
    private final Bytes replaced;
    private final int extension;

    /** One rule: the parts of which the first that fits is applied. */
    static final class Lookup {

        /** For how many glyphs a rule is tried before it is worth to prepare {@link Starts}. */
        private static final int OFTEN = 100;

        private final int type;
        private final int flags;
        private final int markSet;
        private final List<Bytes> parts;
        private final int chained;
        /** Threads may count wrong, or prepare the same twice: neither changes a result. */
        private int tried;
        private Starts starts;

        /** @param chained the type of lookup for rules with a look around */
        Lookup(int type, int flags, int markSet, List<Bytes> parts, int chained) {
            this.type = type;
            this.flags = flags;
            this.markSet = markSet;
            this.parts = parts;
            this.chained = chained;
        }

        int type() {
            return type;
        }

        int flags() {
            return flags;
        }

        int markSet() {
            return markSet;
        }

        List<Bytes> parts() {
            return parts;
        }

        /** With which glyphs it can start, or null as long as it is rarely used; to be asked once for a line. */
        Starts starts(int glyphs) {
            Starts known = starts;
            if (known == null && (tried += glyphs) > OFTEN) {
                known = new Starts(type, chained, parts);
                starts = known;
            }
            return known;
        }
    }

    /**
     * What a font has for a script and language.
     *
     * @param script   as the font calls it, or null if it has nothing for it, not even for all
     * @param known    whether that is the script asked for
     * @param required the feature that is always applied, or -1
     * @param features by tag, the number of the feature
     */
    record Chosen(String script, boolean known, int required, Map<String, Integer> features) {
    }

    private final Lookup[] read;

    /** @param extension the type of lookup that only points to one of another type */
    Layout(Bytes table, int extension, double[] at) {
        this.table = table;
        this.extension = extension;
        features = table.ref16(6);
        lookups = table.ref16(8);
        read = new Lookup[lookups == null ? 0 : lookups.u16(0)];
        Bytes variations = table.u16(2) == 0 ? null : table.ref32(10);
        replaced = variations == null ? null : replaced(variations, at);
    }

    private static Bytes replaced(Bytes variations, double[] at) {
        int n = variations.u32(4);
        for (int i = 0; i < n; i++) {
            Bytes conditions = variations.ref32(8 + 8 * i);
            boolean met = true;
            int count = conditions == null ? 0 : conditions.u16(0);
            for (int c = 0; c < count && met; c++) {
                Bytes condition = conditions.ref32(2 + 4 * c);
                int axis = condition.u16(2);
                double v = axis < at.length ? at[axis] : 0;
                met = condition.u16(0) == 1 && v >= condition.f2dot14(4) && v <= condition.f2dot14(6);
            }
            if (met) {
                return variations.ref32(12 + 8 * i);
            }
        }
        return null;
    }

    int lookupCount() {
        return read.length;
    }

    Lookup lookup(int index) {
        if (index >= read.length) {
            return null;
        }
        if (read[index] == null) {
            Bytes in = lookups.from(lookups.u16(2 + 2 * index));
            int type = in.u16(0);
            int flags = in.u16(2);
            int n = in.u16(4);
            List<Bytes> parts = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Bytes part = in.from(in.u16(6 + 2 * i));
                if (in.u16(0) == extension) {
                    type = part.u16(2);
                    part = part.from(part.u32(4));
                }
                parts.add(part);
            }
            read[index] = new Lookup(type, flags, (flags & 0x10) != 0 ? in.u16(6 + 2 * n) : -1, parts, extension - 1);
        }
        return read[index];
    }

    /** The features for the first of the scripts that the font has, or for {@code DFLT}, in the first of the languages. */
    Chosen choose(String[] tags, List<String> languages) {
        Map<String, Integer> result = new HashMap<>();
        Bytes scripts = table.ref16(4);
        Bytes found = null;
        String script = null;
        boolean known = false;
        for (int i = 0; i < tags.length + 3 && scripts != null && found == null; i++) {
            known = i < tags.length;
            script = known ? tags[i] : DEFAULTS[i - tags.length];
            found = tagged(scripts, 0, script);
        }
        if (found == null) {
            return new Chosen(null, false, -1, result);
        }
        Bytes system = null;
        for (int i = 0; i <= languages.size() && system == null; i++) {
            system = tagged(found, 2, i < languages.size() ? languages.get(i) : "dflt");
        }
        system = system == null ? found.ref16(0) : system;
        if (system == null || features == null) {
            return new Chosen(script, known, -1, result);
        }
        for (int i = system.u16(4) - 1; i >= 0; i--) {
            int feature = system.u16(6 + 2 * i);
            if (feature < features.u16(0)) {
                result.put(tag(feature), feature);
            }
        }
        int required = system.u16(2);
        return new Chosen(script, known, required < features.u16(0) ? required : -1, result);
    }

    /** The number of the first feature with this tag, for whatever script; or null. */
    Integer feature(String tag) {
        int n = features == null ? 0 : features.u16(0);
        for (int i = 0; i < n; i++) {
            if (tag(i).equals(tag)) {
                return i;
            }
        }
        return null;
    }

    /** Of the feature with this number. */
    String tag(int feature) {
        return features.tag(2 + 6 * feature);
    }

    /** In a list of tags and offsets that starts with its size. */
    private static Bytes tagged(Bytes in, int at, String tag) {
        int n = in.u16(at);
        for (int i = 0; i < n; i++) {
            if (in.tag(at + 2 + 6 * i).equals(tag)) {
                return in.ref16(at + 6 + 6 * i);
            }
        }
        return null;
    }

    /** The numbers of the lookups of a feature. */
    List<Integer> lookups(int index) {
        Bytes feature = features.from(features.u16(6 + 6 * index));
        if (replaced != null) {
            int n = replaced.u16(4);
            for (int i = 0; i < n; i++) {
                if (replaced.u16(6 + 6 * i) == index) {
                    feature = replaced.from(replaced.u32(8 + 6 * i));
                }
            }
        }
        List<Integer> list = new ArrayList<>();
        int n = feature.u16(2);
        for (int i = 0; i < n; i++) {
            if (feature.u16(4 + 2 * i) < read.length) {
                list.add(feature.u16(4 + 2 * i));
            }
        }
        return list;
    }
}
