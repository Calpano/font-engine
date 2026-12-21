package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;

import java.util.ArrayList;
import java.util.List;

/** Color glyphs that are pictures: the tables {@code sbix}, and {@code CBDT} with {@code CBLC}. */
abstract class Pictures {

    private static final int PNG = 0x89504E47;

    /** Null if there is none. */
    abstract Paint paint(int glyph);

    /** Adds the glyphs whose pictures others use. */
    abstract void close(GlyphSet glyphs);

    /** The width and height in pixels, or null if it is no PNG or JPEG. */
    private static int[] size(Bytes in) {
        if (in.length() > 24 && in.i32(0) == PNG) {
            return new int[]{in.u32(16), in.u32(20)};
        }
        if (in.length() < 4 || in.u16(0) != 0xFFD8) {
            return null;
        }
        for (int at = 2; at + 9 <= in.length() && in.u8(at) == 0xFF; at += 2 + in.u16(at + 2)) {
            int kind = in.u8(at + 1);
            if (kind >= 0xC0 && kind <= 0xCF && kind != 0xC4 && kind != 0xC8 && kind != 0xCC) {
                return new int[]{in.u16(at + 7), in.u16(at + 5)};
            }
        }
        return null;
    }

    /** @param unit how large a pixel is, in units of the font */
    private static Paint picture(Bytes in, double left, double bottom, double unit) {
        int[] size = size(in);
        if (size == null) {
            return null;
        }
        byte[] data = new byte[in.length()];
        in.copyTo(data, 0);
        return new Paint.Picture(in.u8(0) == 0xFF ? "image/jpeg" : "image/png", data, left * unit, bottom * unit, size[0] * unit,
                size[1] * unit);
    }

    /** The table {@code sbix}, of Apple. */
    static final class Sbix extends Pictures {
        private static final int DEEPEST = 8;

        private final Bytes table;
        private final int glyphCount;
        private final int unitsPerEm;
        /** The one with the largest pictures. */
        private final Bytes strike;

        Sbix(Bytes table, int glyphCount, int unitsPerEm) {
            this.table = table;
            this.glyphCount = glyphCount;
            this.unitsPerEm = unitsPerEm;
            Bytes best = null;
            int n = table.u32(4);
            for (int i = 0; i < n; i++) {
                Bytes next = table.from(table.u32(8 + 4 * i));
                best = best == null || next.u16(0) > best.u16(0) ? next : best;
            }
            strike = best == null || best.u16(0) == 0 ? null : best;
        }

        private Bytes record(Bytes strike, int glyph) {
            if (strike == null || glyph >= glyphCount) {
                return null;
            }
            int from = strike.u32(4 + 4 * glyph);
            int to = strike.u32(8 + 4 * glyph);
            return to < from + 8 ? null : strike.part(from, to - from);
        }

        private static boolean isReference(Bytes record) {
            String type = record.tag(4);
            return record.length() >= 10 && (type.equals("dupe") || type.equals("flip"));
        }

        @Override
        Paint paint(int glyph) {
            return paint(glyph, 0);
        }

        /** {@code flip} is not in the specification, but in Apple's own font: the picture of another glyph, mirrored. */
        private Paint paint(int glyph, int depth) {
            Bytes in = depth > DEEPEST ? null : record(strike, glyph);
            if (in == null) {
                return null;
            }
            if (isReference(in)) {
                Paint other = paint(in.u16(8), depth + 1);
                if (in.tag(4).equals("dupe") || !(other instanceof Paint.Picture p)) {
                    return other;
                }
                return new Paint.Moved(new Affine(-1, 0, 0, 1, 2 * p.x() + p.width(), 0), p);
            }
            return picture(in.from(8), in.i16(0), in.i16(2), (double) unitsPerEm / strike.u16(0));
        }

        @Override
        void close(GlyphSet glyphs) {
            int n = table.u32(4);
            for (int before = 0; before != glyphs.count(); ) {
                before = glyphs.count();
                for (int i = 0; i < n; i++) {
                    for (int glyph : glyphs.all()) {
                        Bytes in = record(table.from(table.u32(8 + 4 * i)), glyph);
                        if (in != null && isReference(in)) {
                            glyphs.add(in.u16(8));
                        }
                    }
                }
            }
        }

        byte[] write(GlyphSet glyphs) {
            int n = table.u32(4);
            int[] slots = glyphs.slots();
            Block list = new Block().copy(table.part(0, 4)).i32(n);
            for (int i = 0; i < n; i++) {
                Bytes old = table.from(table.u32(8 + 4 * i));
                Block data = new Block();
                int start = 8 + 4 * slots.length;
                Block strike = new Block().copy(old.part(0, 4)).i32(start);
                for (int glyph : slots) {
                    Bytes in = glyph < 0 ? null : record(old, glyph);
                    if (in != null && isReference(in)) {
                        data.copy(in.part(0, 8)).u16(glyphs.now(in.u16(8)));
                    } else if (in != null) {
                        data.copy(in);
                    }
                    strike.i32(start + data.size());
                }
                list.link(4, strike.copy(data));
            }
            return list.pack();
        }
    }

    /** The tables {@code CBDT} and {@code CBLC}, of Google. */
    static final class Cbdt extends Pictures {
        private final Bytes data;
        private final Bytes places;
        private final int unitsPerEm;
        private int largest = -1;

        /** A picture: its format, how large it is and where, and the file. */
        private record Entry(int format, Bytes metrics, Bytes file) {
        }

        Cbdt(Bytes data, Bytes places, int unitsPerEm) {
            this.data = data;
            this.places = places;
            this.unitsPerEm = unitsPerEm;
            for (int i = 0; i < sizes(); i++) {
                if (ppem(i) > 0 && (largest < 0 || ppem(i) > ppem(largest))) {
                    largest = i;
                }
            }
        }

        private int sizes() {
            return places.u32(4);
        }

        private int ppem(int size) {
            return places.u8(8 + 48 * size + 44);
        }

        private Entry entry(int size, int glyph) {
            int record = 8 + 48 * size;
            Bytes list = places.from(places.u32(record));
            int n = places.u32(record + 8);
            for (int i = 0; i < n; i++) {
                int first = list.u16(8 * i);
                if (glyph >= first && glyph <= list.u16(8 * i + 2)) {
                    return entry(list.from(list.u32(8 * i + 4)), glyph, glyph - first);
                }
            }
            return null;
        }

        private Entry entry(Bytes index, int glyph, int i) {
            int from = -1;
            int to = -1;
            switch (index.u16(0)) {
                case 1 -> {
                    from = index.u32(8 + 4 * i);
                    to = index.u32(12 + 4 * i);
                }
                case 2 -> {
                    from = index.u32(8) * i;
                    to = from + index.u32(8);
                }
                case 3 -> {
                    from = index.u16(8 + 2 * i);
                    to = index.u16(10 + 2 * i);
                }
                case 4 -> {
                    int n = index.u32(8);
                    for (int k = 0; k < n; k++) {
                        if (index.u16(12 + 4 * k) == glyph) {
                            from = index.u16(14 + 4 * k);
                            to = index.u16(18 + 4 * k);
                        }
                    }
                }
                case 5 -> {
                    int n = index.u32(20);
                    for (int k = 0; k < n; k++) {
                        if (index.u16(24 + 2 * k) == glyph) {
                            from = index.u32(8) * k;
                            to = from + index.u32(8);
                        }
                    }
                }
                default -> {
                }
            }
            int format = index.u16(2);
            if (to <= from || format < 17 || format > 19) {
                return null;
            }
            Bytes in = data.part(index.u32(4) + from, to - from);
            int metrics = format == 17 ? 5 : format == 18 ? 8 : 0;
            return new Entry(format, format == 19 ? index.part(12, 8) : in.part(0, metrics), in.part(metrics + 4, in.u32(metrics)));
        }

        @Override
        Paint paint(int glyph) {
            Entry e = largest < 0 ? null : entry(largest, glyph);
            return e == null ? null : picture(e.file, e.metrics.i8(2), e.metrics.i8(3) - e.metrics.u8(0),
                    (double) unitsPerEm / ppem(largest));
        }

        @Override
        void close(GlyphSet glyphs) {
        }

        /** The two tables, first {@code CBDT}; or null if no picture is left. */
        List<byte[]> write(GlyphSet glyphs) {
            Block pictures = new Block().copy(data.part(0, 4));
            Block records = new Block();
            int[] all = glyphs.all();
            int n = 0;
            for (int size = 0; size < sizes(); size++) {
                Block list = new Block();
                int runs = 0;
                int first = -1;
                int last = -1;
                for (int i = 0; i < all.length; ) {
                    Entry e = entry(size, all[i]);
                    if (e == null) {
                        i++;
                        continue;
                    }
                    int format = Math.min(18, e.format);
                    int start = i;
                    int place = pictures.size();
                    Block index = new Block().u16(1).u16(format).i32(place).i32(0);
                    while (e != null && Math.min(18, e.format) == format) {
                        pictures.copy(e.metrics).i32(e.file.length()).copy(e.file);
                        index.i32(pictures.size() - place);
                        i++;
                        e = i < all.length && glyphs.now(all[i]) == glyphs.now(all[i - 1]) + 1 ? entry(size, all[i]) : null;
                    }
                    first = first < 0 ? glyphs.now(all[start]) : first;
                    last = glyphs.now(all[i - 1]);
                    list.u16(glyphs.now(all[start])).u16(last).link(4, index);
                    runs++;
                }
                if (runs > 0) {
                    int old = 8 + 48 * size;
                    records.link(4, list).i32(list.size() + indexSize(list)).i32(runs).copy(places.part(old + 12, 28)).u16(first).u16(last)
                            .copy(places.part(old + 44, 4));
                    n++;
                }
            }
            return n == 0 ? null : List.of(pictures.toBytes(), new Block().copy(places.part(0, 4)).i32(n).append(records).pack());
        }

        private static int indexSize(Block list) {
            return list.pack().length - list.size();
        }
    }
}
