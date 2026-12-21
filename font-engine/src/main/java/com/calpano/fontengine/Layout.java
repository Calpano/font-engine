package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What {@code GSUB} and {@code GPOS} have in common: which rules, called lookups, are for which script, language and feature. */
final class Layout {

    private final Bytes table;
    private final Bytes features;
    private final Bytes lookups;
    /** The replaced features of a variable font at this point, or null. */
    private final Bytes replaced;
    private final int extension;

    /** One rule: the parts of which the first that fits is applied. */
    record Lookup(int type, int flags, int markSet, List<Bytes> parts) {
    }

    /** A feature as chosen for a script and language. */
    record Feature(String tag, boolean required, List<Integer> lookups) {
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
            read[index] = new Lookup(type, flags, (flags & 0x10) != 0 ? in.u16(6 + 2 * n) : -1, parts);
        }
        return read[index];
    }

    /** The features for a script, or for {@code DFLT} if the font does not have it; none if it has neither. */
    List<Feature> features(Script script, String language) {
        List<Feature> result = new ArrayList<>();
        Bytes scripts = table.ref16(4);
        if (scripts == null || features == null) {
            return result;
        }
        Bytes found = script == null ? null : tagged(scripts, 0, script.tag());
        for (String tag : new String[]{"DFLT", "dflt", "latn"}) {
            found = found == null ? tagged(scripts, 0, tag) : found;
        }
        if (found == null) {
            return result;
        }
        Bytes system = language == null ? null : tagged(found, 2, language);
        system = system == null ? found.ref16(0) : system;
        if (system == null) {
            return result;
        }
        int required = system.u16(2);
        if (required != 0xFFFF) {
            result.add(feature(required, true));
        }
        int n = system.u16(4);
        for (int i = 0; i < n; i++) {
            result.add(feature(system.u16(6 + 2 * i), false));
        }
        return result;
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

    private Feature feature(int index, boolean required) {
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
            list.add(feature.u16(4 + 2 * i));
        }
        return new Feature(features.tag(2 + 6 * index), required, list);
    }

    /** By lookup, the value its feature is set to, or 0 if it is not to be applied. */
    int[] values(List<Feature> chosen, Map<String, Integer> settings) {
        int[] values = new int[read.length];
        for (Feature f : chosen) {
            Integer value = settings.get(f.tag());
            int v = value != null ? value : f.required() ? 1 : 0;
            for (int lookup : f.lookups()) {
                if (lookup < values.length && v != 0) {
                    values[lookup] = v;
                }
            }
        }
        return values;
    }
}
