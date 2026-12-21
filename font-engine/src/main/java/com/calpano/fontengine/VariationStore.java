package com.calpano.fontengine;

/** Changes of single numbers in a variable font, by an outer and an inner index: OpenType's ItemVariationStore. */
final class VariationStore {

    private final Bytes store;
    private final double[] at;
    private final double[] shares;

    /** @param at where in the space of the font, as {@link Variations#normalized} gives it */
    VariationStore(Bytes store, double[] at) {
        this.store = store;
        this.at = at;
        Bytes regions = store.from(store.u32(2));
        shares = new double[regions.u16(2)];
        int axes = regions.u16(0);
        for (int r = 0; r < shares.length; r++) {
            double share = 1;
            for (int a = 0; a < axes && share != 0; a++) {
                int entry = 4 + 6 * (r * axes + a);
                share *= Variations.share(a < at.length ? at[a] : 0,
                        regions.f2dot14(entry), regions.f2dot14(entry + 2), regions.f2dot14(entry + 4));
            }
            shares[r] = share;
        }
    }

    private Bytes data(int outer) {
        Bytes data = outer < 0 || outer >= store.u16(6) ? null : store.ref32(8 + 4 * outer);
        if (data == null) {
            throw new IllegalArgumentException("font has no variation data " + outer);
        }
        return data;
    }

    /** How many changes each number has in a part of the store, one for each region. */
    int regions(int outer) {
        return data(outer).u16(4);
    }

    /** How much the {@code i}th of these changes counts here. */
    double share(int outer, int i) {
        int region = data(outer).u16(6 + 2 * i);
        return region < shares.length ? shares[region] : 0;
    }

    double delta(int outer, int inner) {
        if (at.length == 0 || outer >= store.u16(6)) {
            return 0;
        }
        Bytes data = store.ref32(8 + 4 * outer);
        if (data == null || inner >= data.u16(0)) {
            return 0;
        }
        int words = data.u16(2) & 0x7FFF;
        boolean wide = (data.u16(2) & 0x8000) != 0;
        int n = data.u16(4);
        int small = wide ? 2 : 1;
        int entry = 6 + 2 * n + inner * small * (n + words);
        double sum = 0;
        for (int i = 0; i < n; i++) {
            int value;
            if (i < words) {
                value = wide ? data.i32(entry) : data.i16(entry);
                entry += 2 * small;
            } else {
                value = wide ? data.i16(entry) : data.i8(entry);
                entry += small;
            }
            int region = data.u16(6 + 2 * i);
            if (region < shares.length) {
                sum += value * shares[region];
            }
        }
        return sum;
    }

    /** By an index that a DeltaSetIndexMap gives for {@code i}; without a map, {@code i} is the inner index. */
    double mapped(Bytes map, int i) {
        int entry = map == null ? i : entry(map, i);
        return delta(entry >>> 16, entry & 0xFFFF);
    }

    /** What a DeltaSetIndexMap has for {@code i}: the outer index in the upper 16 bits, the inner in the lower. */
    static int entry(Bytes map, int i) {
        int format = map.u8(1);
        boolean wide = map.u8(0) == 1;
        int n = wide ? map.u32(2) : map.u16(2);
        if (n == 0) {
            return i;
        }
        int size = (format >> 4 & 3) + 1;
        int innerBits = (format & 15) + 1;
        int entry = map.unsigned((wide ? 6 : 4) + size * Math.min(i, n - 1), size);
        return entry >>> innerBits << 16 | entry & (1 << innerBits) - 1;
    }
}
