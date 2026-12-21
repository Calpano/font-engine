package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Writes the table {@code COLR} for a part of the glyphs. */
final class ColrWriter {

    /** Of the paints of each format, in bytes, from format 1. */
    private static final int[] SIZES = {6, 5, 9, 16, 20, 16, 20, 12, 16, 6, 3, 7, 7, 8, 12, 8, 12, 12, 16, 6, 10, 10, 14, 6, 10,
            10, 14, 8, 12, 12, 16, 8};
    private static final int MOST = 1_000_000;

    private final Bytes colr;
    private final Bytes baseGlyphs;
    private final Bytes layers;
    private final Bytes clips;
    private final Set<Integer> seen = new HashSet<>();
    private final Map<String, Integer> runs = new HashMap<>();
    private final List<Block> newLayers = new ArrayList<>();
    private GlyphSet glyphs;
    private int count;

    ColrWriter(Bytes colr) {
        this.colr = colr;
        boolean paints = colr.u16(0) >= 1;
        baseGlyphs = paints ? colr.ref32(14) : null;
        layers = paints ? colr.ref32(18) : null;
        clips = paints ? colr.ref32(22) : null;
    }

    /** Adds the glyphs that color glyphs consist of. */
    void close(GlyphSet set) {
        glyphs = set;
        for (int glyph : set.all()) {
            closeGlyph(glyph);
        }
    }

    private void closeGlyph(int glyph) {
        if (!seen.add(glyph)) {
            return;
        }
        glyphs.add(glyph);
        int record = layered(glyph);
        for (int i = record < 0 ? 0 : colr.u16(record + 4); i > 0; i--) {
            glyphs.add(colr.u16(colr.u32(8) + 4 * (colr.u16(record + 2) + i - 1)));
        }
        Bytes paint = paintOf(glyph);
        if (paint != null) {
            closePaint(paint);
        }
    }

    private void limit() {
        if (++count > MOST) {
            throw new IllegalArgumentException("the color glyphs of the font have too many paints");
        }
    }

    private void closePaint(Bytes in) {
        limit();
        int format = in.u8(0);
        if (format == 1) {
            int n = in.u8(1);
            int first = in.u32(2);
            if (runs.put(first + "+" + n, 0) == null) {
                for (int i = 0; i < n; i++) {
                    closePaint(layer(first + i));
                }
            }
        } else if (format == 10) {
            glyphs.add(in.u16(4));
            closePaint(in.from(in.u24(1)));
        } else if (format == 11) {
            closeGlyph(in.u16(1));
        } else if (format == 32) {
            closePaint(in.from(in.u24(1)));
            closePaint(in.from(in.u24(5)));
        } else if (format >= 12) {
            closePaint(in.from(in.u24(1)));
        }
    }

    private Bytes layer(int i) {
        if (layers == null || i >= layers.u32(0)) {
            throw new IllegalArgumentException("a color glyph has layers that are not there");
        }
        return layers.from(layers.u32(4 + 4 * i));
    }

    private int layered(int glyph) {
        int n = colr.u32(4) == 0 ? 0 : colr.u16(2);
        for (int i = 0; i < n; i++) {
            if (colr.u16(colr.u32(4) + 6 * i) == glyph) {
                return colr.u32(4) + 6 * i;
            }
        }
        return -1;
    }

    private Bytes paintOf(int glyph) {
        int n = baseGlyphs == null ? 0 : baseGlyphs.u32(0);
        for (int i = 0; i < n; i++) {
            if (baseGlyphs.u16(4 + 6 * i) == glyph) {
                return baseGlyphs.from(baseGlyphs.u32(6 + 6 * i));
            }
        }
        return null;
    }

    private Bytes clipOf(int glyph) {
        int n = clips == null ? 0 : clips.u32(1);
        for (int i = 0; i < n; i++) {
            if (glyph >= clips.u16(5 + 7 * i) && glyph <= clips.u16(7 + 7 * i)) {
                return clips.from(clips.u24(9 + 7 * i));
            }
        }
        return null;
    }

    /** After {@link #close}; null if no glyph has colors. */
    byte[] write() {
        runs.clear();
        count = 0;
        Block old = new Block();
        Block oldLayers = new Block();
        Block paints = new Block();
        Block boxes = new Block();
        int layered = 0;
        int painted = 0;
        int boxed = 0;
        for (int glyph : glyphs.all()) {
            int record = layered(glyph);
            if (record >= 0) {
                int first = colr.u16(record + 2);
                int n = colr.u16(record + 4);
                old.u16(glyphs.now(glyph)).u16(oldLayers.size() / 4).u16(n);
                for (int i = 0; i < n; i++) {
                    int layer = colr.u32(8) + 4 * (first + i);
                    oldLayers.u16(glyphs.now(colr.u16(layer))).u16(colr.u16(layer + 2));
                }
                layered++;
            }
            Bytes paint = paintOf(glyph);
            if (paint != null) {
                paints.u16(glyphs.now(glyph)).link(4, paint(paint));
                painted++;
            }
            Bytes box = paint == null ? null : clipOf(glyph);
            if (box != null) {
                boxes.u16(glyphs.now(glyph)).u16(glyphs.now(glyph)).link(3, new Block().copy(box.part(0, box.u8(0) == 2 ? 13 : 9)));
                boxed++;
            }
        }
        if (layered + painted == 0) {
            return null;
        }
        Block b = new Block().u16(painted == 0 ? 0 : 1).u16(layered).link(4, layered == 0 ? null : old)
                .link(4, layered == 0 ? null : oldLayers).u16(oldLayers.size() / 4);
        if (painted > 0) {
            Block list = new Block().i32(newLayers.size());
            for (Block layer : newLayers) {
                list.link(4, layer);
            }
            b.link(4, new Block().i32(painted).append(paints)).link(4, newLayers.isEmpty() ? null : list)
                    .link(4, boxed == 0 ? null : new Block().u8(1).i32(boxed).append(boxes)).link(4, map()).link(4, store());
        }
        byte[] result = b.pack();
        if (result == null) {
            throw new IllegalArgumentException("the color glyphs of the font are too large to be written");
        }
        return result;
    }

    private Block map() {
        Bytes map = colr.ref32(26);
        if (map == null) {
            return null;
        }
        boolean wide = map.u8(0) == 1;
        int n = wide ? map.u32(2) : map.u16(2);
        return new Block().copy(map.part(0, (wide ? 6 : 4) + n * ((map.u8(1) >> 4 & 3) + 1)));
    }

    private Block store() {
        Bytes in = colr.ref32(30);
        if (in == null) {
            return null;
        }
        StoreWriter store = new StoreWriter(in);
        store.useAll();
        return store.block();
    }

    private Block paint(Bytes in) {
        limit();
        int format = in.u8(0);
        if (format < 1 || format > SIZES.length) {
            throw new IllegalArgumentException("a color glyph has the unknown paint " + format);
        }
        Block b = new Block().u8(format);
        int size = SIZES[format - 1];
        switch (format) {
            case 1 -> {
                return b.u8(in.u8(1)).i32(run(in.u32(2), in.u8(1)));
            }
            case 2, 3 -> {
                return b.copy(in.part(1, size - 1));
            }
            case 4, 5, 6, 7, 8, 9 -> {
                Bytes line = in.from(in.u24(1));
                b.link(3, new Block().copy(line.part(0, 3 + line.u16(1) * (format % 2 == 0 ? 6 : 10))));
            }
            case 10 -> {
                return b.link(3, paint(in.from(in.u24(1)))).u16(glyphs.now(in.u16(4)));
            }
            case 11 -> {
                return b.u16(glyphs.now(in.u16(1)));
            }
            case 12, 13 -> {
                return b.link(3, paint(in.from(in.u24(1))))
                        .link(3, new Block().copy(in.from(in.u24(4)).part(0, format == 12 ? 24 : 28)));
            }
            case 32 -> {
                return b.link(3, paint(in.from(in.u24(1)))).u8(in.u8(4)).link(3, paint(in.from(in.u24(5))));
            }
            default -> b.link(3, paint(in.from(in.u24(1))));
        }
        return b.copy(in.part(4, size - 4));
    }

    /** Where the same layers are in the new list. */
    private int run(int first, int n) {
        Integer known = runs.get(first + "+" + n);
        if (known != null) {
            return known;
        }
        int start = newLayers.size();
        runs.put(first + "+" + n, start);
        for (int i = 0; i < n; i++) {
            newLayers.add(null);
        }
        for (int i = 0; i < n; i++) {
            newLayers.set(start + i, paint(layer(first + i)));
        }
        return start;
    }
}
