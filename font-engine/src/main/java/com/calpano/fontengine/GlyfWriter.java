package com.calpano.fontengine;

import java.util.Map;

/** Writes TrueType outlines, and how they vary, for a part of the glyphs, without instructions for hinting. */
final class GlyfWriter {

    private static final int INSTRUCTIONS = 0x100;
    private static final int MORE = 0x20;

    private GlyfWriter() {
    }

    private static Bytes data(Tables tables, int glyph) {
        return Glyf.data(tables.get("glyf"), tables.need("loca"), tables.need("head").u16(50) != 0, glyph);
    }

    /** Adds the glyphs that others are composed of. */
    static void close(Font font, Tables tables, GlyphSet glyphs) {
        for (int before = 0; before != glyphs.count(); ) {
            before = glyphs.count();
            for (int glyph : glyphs.all()) {
                Bytes in = data(tables, glyph);
                if (in == null || in.i16(0) >= 0) {
                    continue;
                }
                int flags = MORE;
                for (int at = 10; (flags & MORE) != 0; at += Glyf.size(flags)) {
                    flags = in.u16(at);
                    if (in.u16(at + 2) >= font.glyphCount()) {
                        throw new IllegalArgumentException("font has no glyph " + in.u16(at + 2));
                    }
                    glyphs.add(in.u16(at + 2));
                }
            }
        }
    }

    static void write(Font font, Tables tables, GlyphSet glyphs, Map<String, byte[]> out) {
        int[] all = glyphs.slots();
        Block glyf = new Block();
        int[] offsets = new int[all.length + 1];
        for (int i = 0; i < all.length; i++) {
            Bytes in = all[i] < 0 ? null : data(tables, all[i]);
            if (in != null) {
                glyph(in, glyphs, glyf);
                glyf.align(2);
            }
            offsets[i + 1] = glyf.size();
        }
        if (glyf.size() == 0) {
            glyf.u8(0);
        }
        out.put("glyf", glyf.toBytes());
        boolean wide = glyf.size() >= 0x20000;
        out.put("loca", offsets(offsets, wide).toBytes());
        Block head = new Block().copy(tables.need("head"));
        head.set16(50, wide ? 1 : 0);
        out.put("head", head.toBytes());
        if (tables.get("gvar") != null) {
            out.put("gvar", variations(tables.get("gvar"), all).pack());
        }
    }

    private static Block offsets(int[] offsets, boolean wide) {
        Block b = new Block();
        for (int offset : offsets) {
            b.unsigned(wide ? offset : offset / 2, wide ? 4 : 2);
        }
        return b;
    }

    private static void glyph(Bytes in, GlyphSet glyphs, Block out) {
        int contours = in.i16(0);
        if (contours == 0) {
            return;
        }
        if (contours > 0) {
            int at = 10 + 2 * contours;
            int length = in.u16(at);
            out.copy(in.part(0, at)).u16(0).copy(in.from(at + 2 + length));
            return;
        }
        out.copy(in.part(0, 10));
        int flags = MORE;
        for (int at = 10; (flags & MORE) != 0; at += Glyf.size(flags)) {
            flags = in.u16(at);
            out.u16(flags & ~INSTRUCTIONS).u16(glyphs.now(in.u16(at + 2))).copy(in.part(at + 4, Glyf.size(flags) - 4));
        }
    }

    private static Block variations(Bytes in, int[] all) {
        int axes = in.u16(4);
        int shared = in.u16(6);
        int n = in.u16(12);
        boolean wide = (in.u16(14) & 1) != 0;
        Block data = new Block();
        int[] offsets = new int[all.length + 1];
        for (int i = 0; i < all.length; i++) {
            int glyph = all[i];
            if (glyph >= 0 && glyph < n) {
                int from = wide ? in.u32(20 + 4 * glyph) : 2 * in.u16(20 + 2 * glyph);
                int to = wide ? in.u32(24 + 4 * glyph) : 2 * in.u16(22 + 2 * glyph);
                if (to > from) {
                    data.copy(in.part(in.u32(16) + from, to - from)).align(2);
                }
            }
            offsets[i + 1] = data.size();
        }
        boolean large = data.size() >= 0x20000;
        Block b = new Block().i32(0x10000).u16(axes).u16(shared)
                .link(4, new Block().copy(in.part(shared == 0 ? 0 : in.u32(8), 2 * axes * shared)))
                .u16(all.length).u16(large ? 1 : 0).link(4, data);
        return b.copy(offsets(offsets, large));
    }
}
