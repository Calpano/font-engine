package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Where in the space of a variable font we are, from the tables {@code fvar} and {@code avar}. */
final class Variations {

    /** One for all fonts that do not vary, or are at their default. */
    static final double[] NONE = {};

    private Variations() {
    }

    static List<Axis> axes(Bytes fvar) {
        List<Axis> axes = new ArrayList<>();
        if (fvar != null) {
            int start = fvar.u16(4);
            int n = fvar.u16(8);
            int size = fvar.u16(10);
            for (int i = 0; i < n; i++) {
                int at = start + i * size;
                axes.add(new Axis(fvar.tag(at), fvar.fixed(at + 4), fvar.fixed(at + 8), fvar.fixed(at + 12)));
            }
        }
        return axes;
    }

    /** From -1 over 0, the default, to 1 for each axis, in steps of 1/16384; {@link #NONE} if all are 0. */
    static double[] normalized(List<Axis> axes, Bytes avar, Map<String, Double> values) {
        double[] result = new double[axes.size()];
        boolean varies = false;
        for (int i = 0; i < result.length; i++) {
            Axis axis = axes.get(i);
            Double value = values.get(axis.tag());
            double v = value == null ? axis.defaultValue() : Math.max(axis.min(), Math.min(axis.max(), value));
            double low = axis.defaultValue() - axis.min();
            double high = axis.max() - axis.defaultValue();
            v -= axis.defaultValue();
            result[i] = steps(v < 0 ? low == 0 ? 0 : v / low : high == 0 ? 0 : v / high, 65536);
        }
        if (avar != null) {
            if (avar.u16(0) != 1) {
                throw new IllegalArgumentException("font has a table 'avar' of version 2, which is not supported");
            }
            int at = 8;
            int n = Math.min(result.length, avar.u16(6));
            for (int i = 0; i < n; i++) {
                int pairs = avar.u16(at);
                result[i] = steps(mapped(avar, at + 2, pairs, result[i]), 65536);
                at += 2 + 4 * pairs;
            }
        }
        for (int i = 0; i < result.length; i++) {
            result[i] = steps(result[i], 16384);
            varies |= result[i] != 0;
        }
        return varies ? result : NONE;
    }

    private static double steps(double v, int perUnit) {
        return Math.floor(v * perUnit + 0.5) / perUnit;
    }

    private static double mapped(Bytes avar, int at, int pairs, double v) {
        if (pairs < 2) {
            return v;
        }
        int i = 0;
        while (i < pairs - 1 && avar.f2dot14(at + 4 * i) < v) {
            i++;
        }
        double from = avar.f2dot14(at + 4 * i);
        double to = avar.f2dot14(at + 4 * i + 2);
        if (i == 0 || from == v) {
            return v - from + to;
        }
        double from0 = avar.f2dot14(at + 4 * i - 4);
        double to0 = avar.f2dot14(at + 4 * i - 2);
        return from == from0 ? to0 : to0 + (to - to0) * (v - from0) / (from - from0);
    }

    /** How much a change counts that is strongest at {@code peak} and ends at {@code start} and {@code end}, on one axis. */
    static double share(double v, double start, double peak, double end) {
        if (peak == 0 || v == peak || start > peak || peak > end || start < 0 && end > 0) {
            return 1;
        }
        if (v <= start || v >= end) {
            return 0;
        }
        return v < peak ? (v - start) / (peak - start) : (end - v) / (end - peak);
    }

    /** To the nearest whole number, as HarfBuzz does it. */
    static int round(double v) {
        return (int) Math.floor(v + 0.5);
    }
}
