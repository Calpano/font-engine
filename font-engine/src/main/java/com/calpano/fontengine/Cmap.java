package com.calpano.fontengine;

/** Which glyph is for which character: the table {@code cmap}, in its formats 0, 4, 6, 10, 12, 13 and 14. */
final class Cmap {

    private final Bytes best;
    private final Bytes selectors;
    private final boolean symbol;

    Cmap(Bytes table) {
        Bytes found = null;
        Bytes variants = null;
        int rank = 0;
        int n = table.u16(2);
        for (int i = 0; i < n; i++) {
            int platform = table.u16(4 + 8 * i);
            int encoding = table.u16(6 + 8 * i);
            Bytes sub = table.from(table.u32(8 + 8 * i));
            int format = sub.u16(0);
            if (format == 14) {
                variants = sub;
                continue;
            }
            int r = rank(platform, encoding);
            if (r > rank && (format == 0 || format == 4 || format == 6 || format == 10 || format == 12 || format == 13)) {
                rank = r;
                found = sub;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("font has no character table for Unicode");
        }
        best = found;
        selectors = variants;
        symbol = rank == 10;
    }

    /** That of symbol fonts first, then tables with all of Unicode before those with its first 65536 characters. */
    private static int rank(int platform, int encoding) {
        if (platform == 3) {
            return encoding == 10 ? 9 : encoding == 1 ? 6 : encoding == 0 ? 10 : 0;
        }
        return platform != 0 || encoding == 5 ? 0 : encoding == 6 ? 8 : encoding == 4 ? 7 : 2 + encoding;
    }

    /** 0 if there is none. */
    int glyph(int c) {
        int glyph = lookup(c);
        return glyph == 0 && symbol && c <= 0xFF ? lookup(0xF000 + c) : glyph;
    }

    private int lookup(int c) {
        return switch (best.u16(0)) {
            case 0 -> c < 256 ? best.u8(6 + c) : 0;
            case 4 -> segments(c);
            case 6 -> {
                int i = c - best.u16(6);
                yield i >= 0 && i < best.u16(8) ? best.u16(10 + 2 * i) : 0;
            }
            case 10 -> {
                int i = c - best.u32(12);
                yield i >= 0 && i < best.u32(16) ? best.u16(20 + 2 * i) : 0;
            }
            default -> groups(c);
        };
    }

    private int segments(int c) {
        if (c > 0xFFFF) {
            return 0;
        }
        int twice = best.u16(6);
        int low = 0;
        int high = twice / 2;
        while (low < high) {
            int mid = low + high >> 1;
            if (best.u16(14 + 2 * mid) < c) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        if (low == twice / 2) {
            return 0;
        }
        int starts = 16 + twice + 2 * low;
        int start = best.u16(starts);
        if (c < start) {
            return 0;
        }
        int delta = best.u16(starts + twice);
        int offsetAt = starts + 2 * twice;
        int offset = best.u16(offsetAt);
        if (offset == 0) {
            return c + delta & 0xFFFF;
        }
        int at = offsetAt + offset + 2 * (c - start);
        int glyph = offset == 0xFFFF || at + 2 > best.length() ? 0 : best.u16(at);
        return glyph == 0 ? 0 : glyph + delta & 0xFFFF;
    }

    private int groups(int c) {
        int low = 0;
        int high = best.u32(12);
        while (low < high) {
            int mid = low + high >> 1;
            int group = 16 + 12 * mid;
            if (c > best.u32(group + 4)) {
                low = mid + 1;
            } else if (c < best.u32(group)) {
                high = mid;
            } else {
                return best.u32(group + 8) + (best.u16(0) == 13 ? 0 : c - best.u32(group));
            }
        }
        return 0;
    }

    /** The glyph of a character followed by a variation selector, or 0 if the font does not know the two together. */
    int glyph(int c, int selector) {
        if (selectors == null) {
            return 0;
        }
        int n = selectors.u32(6);
        for (int i = 0; i < n; i++) {
            int record = 10 + 11 * i;
            if (selectors.u24(record) != selector) {
                continue;
            }
            Bytes usual = selectors.ref32(record + 3);
            if (usual != null) {
                int ranges = usual.u32(0);
                for (int r = 0; r < ranges; r++) {
                    int first = usual.u24(4 + 4 * r);
                    if (c >= first && c <= first + usual.u8(7 + 4 * r)) {
                        return glyph(c);
                    }
                }
            }
            Bytes other = selectors.ref32(record + 7);
            if (other != null) {
                int mappings = other.u32(0);
                for (int m = 0; m < mappings; m++) {
                    if (other.u24(4 + 5 * m) == c) {
                        return other.u16(7 + 5 * m);
                    }
                }
            }
        }
        return 0;
    }
}
