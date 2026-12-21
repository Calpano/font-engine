package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Writes a smaller font file with only some characters, that shapes and draws their text as the whole font does. Immutable.
 *
 * <p>The new font is a TTF or OTF file. A variable font stays variable on all its axes, whatever {@link Font#withAxes} has
 * set. Left out are hinting, tables for vertical text, and glyph names.
 *
 * <p>Whether a font may be changed and passed on is up to its license. Many under the SIL Open Font License reserve their name:
 * a changed font must have another one.
 */
public final class Subsetter {

    private static final String[] COPIED = {"BASE", "CPAL", "MVAR", "STAT", "avar", "fvar", "gasp", "meta", "name"};

    private final Font font;
    private final Tables tables;
    private final Set<Integer> characters;
    /** Null for all. */
    private final Set<String> features;

    Subsetter(Font font, Tables tables, Set<Integer> characters, Set<String> features) {
        this.font = font;
        this.tables = tables;
        this.characters = characters;
        this.features = features;
    }

    /**
     * Keeps the characters of this text too, and what its letters with marks are composed to. Those the font does not have
     * are left out.
     */
    public Subsetter withText(String text) {
        Set<Integer> more = new TreeSet<>(characters);
        Set<Integer> letter = new TreeSet<>();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            letter.add(c);
            if (i == text.length() || !Unicode.isMark(text.codePointAt(i))) {
                if (letter.size() > 1) {
                    for (int part : List.copyOf(letter)) {
                        takeApart(part, letter);
                    }
                    Unicode.compose(letter);
                }
                more.addAll(letter);
                letter.clear();
            }
        }
        return new Subsetter(font, tables, more, features);
    }

    /** Keeps this feature too, like {@code smcp}, with its glyphs. Those that are on by default always stay. */
    public Subsetter withFeature(String tag) {
        Set<String> more = features == null ? null : new HashSet<>(features);
        if (more != null) {
            more.add(tag);
        }
        return new Subsetter(font, tables, characters, more);
    }

    /** Keeps all features of the font, with their glyphs: easily several for each character. */
    public Subsetter withAllFeatures() {
        return new Subsetter(font, tables, characters, null);
    }

    /** The new font file, a TTF or OTF. */
    public byte[] toBytes() throws IllegalArgumentException {
        Set<Integer> kept = closed();
        GlyphSet shaped = new GlyphSet(font.glyphCount());
        shaped.add(0);
        for (int c : kept) {
            shaped.add(font.glyph(c));
            for (int selector : kept) {
                if (Unicode.isVariationSelector(selector)) {
                    shaped.add(font.glyph(c, selector));
                }
            }
        }
        LayoutWriter gsub = tables.get("GSUB") == null ? null : new LayoutWriter(tables.get("GSUB"), false, features);
        LayoutWriter gpos = tables.get("GPOS") == null ? null : new LayoutWriter(tables.get("GPOS"), true, features);
        if (gsub != null) {
            gsub.close(shaped);
        }
        GlyphSet all = new GlyphSet(shaped);
        ColrWriter colr = tables.get("COLR") == null || tables.get("CPAL") == null ? null : new ColrWriter(tables.get("COLR"));
        if (colr != null) {
            colr.close(all);
        }
        SvgTable svg = tables.get("SVG ") == null ? null : new SvgTable(tables.get("SVG "));
        Pictures pictures = Font.pictures(tables, font.glyphCount(), font.unitsPerEm());
        if (pictures != null) {
            pictures.close(all);
        }
        boolean trueType = tables.get("glyf") != null;
        if (trueType) {
            GlyfWriter.close(font, tables, all);
        }
        Map<String, byte[]> out = new TreeMap<>();
        layout(gsub, gpos, new GlyphSet(all, shaped), out);
        put(out, "COLR", colr == null ? null : colr.write());
        for (String tag : COPIED) {
            put(out, tag, tables.get(tag) == null ? null : new Block().copy(tables.get(tag)).toBytes());
        }
        if (trueType) {
            GlyfWriter.write(font, tables, all, out);
        } else if (tables.get("CFF2") != null || tables.get("CFF ") != null) {
            String tag = tables.get("CFF2") != null ? "CFF2" : "CFF ";
            Bytes in = tables.get(tag);
            out.put(tag, new CffWriter(in, new Cff(in, new double[0]), all).write());
        }
        put(out, "SVG ", svg == null ? null : svg.write(all));
        if (pictures instanceof Pictures.Sbix sbix) {
            out.put("sbix", sbix.write(all));
        } else if (pictures instanceof Pictures.Cbdt cbdt) {
            List<byte[]> written = cbdt.write(all);
            put(out, "CBDT", written == null ? null : written.get(0));
            put(out, "CBLC", written == null ? null : written.get(1));
        }
        out.put("cmap", cmap(kept, all));
        metrics(all, trueType, out);
        kern(all, out);
        others(kept, out);
        return file(out, !out.containsKey("CFF ") && !out.containsKey("CFF2"));
    }

    private static void put(Map<String, byte[]> out, String tag, byte[] table) {
        if (table != null) {
            out.put(tag, table);
        }
    }

    /** Those the font has, with a space, and what the shaper puts in the place of those it does not have. */
    private Set<Integer> closed() {
        Set<Integer> wanted = new TreeSet<>(characters);
        wanted.add((int) ' ');
        if (characters.contains(0x2011)) {
            wanted.add(0x2010);
        }
        for (int c : characters) {
            if (font.glyph(c) == 0) {
                takeApart(c, wanted);
            }
        }
        Set<Integer> there = new TreeSet<>();
        for (int c : wanted) {
            if (font.glyph(c) != 0 || Unicode.isVariationSelector(c)) {
                there.add(c);
            }
        }
        return there;
    }

    private static void takeApart(int c, Set<Integer> to) {
        int[] parts = Unicode.decomposed(c);
        if (parts != null) {
            to.add(parts[1]);
            takeApart(parts[1], to);
            if (parts[2] != 0) {
                to.add(parts[2]);
            }
        }
    }

    /** @param glyphs only those that text leads to, not parts of others */
    private void layout(LayoutWriter gsub, LayoutWriter gpos, GlyphSet glyphs, Map<String, byte[]> out) {
        Bytes gdef = tables.get("GDEF");
        Bytes in = gdef == null || gdef.u16(2) < 3 ? null : gdef.ref32(14);
        StoreWriter store = in == null ? null : new StoreWriter(in);
        if (gsub != null) {
            gsub.prepare(glyphs, null);
            out.put("GSUB", gsub.write());
        }
        if (gpos != null) {
            gpos.prepare(glyphs, store);
            out.put("GPOS", gpos.write());
        }
        if (gdef != null) {
            put(out, "GDEF", LayoutWriter.definitions(gdef, glyphs, store));
        }
    }

    private byte[] cmap(Set<Integer> kept, GlyphSet glyphs) {
        List<int[]> pairs = new ArrayList<>();
        boolean large = false;
        for (int c : kept) {
            if (font.glyph(c) != 0) {
                pairs.add(new int[]{c, glyphs.now(font.glyph(c))});
                large |= c > 0xFFFF;
            }
        }
        Block selectors = selectors(kept, glyphs);
        Block small = segments(pairs);
        Block groups = large || small == null ? groups(pairs) : null;
        int n = (small == null ? 0 : 2) + (groups == null ? 0 : 2) + (selectors == null ? 0 : 1);
        Block b = new Block().u16(0).u16(n);
        if (small != null) {
            b.u16(0).u16(3).link(4, small);
        }
        if (groups != null) {
            b.u16(0).u16(4).link(4, groups);
        }
        if (selectors != null) {
            b.u16(0).u16(5).link(4, selectors);
        }
        if (small != null) {
            b.u16(3).u16(1).link(4, small);
        }
        if (groups != null) {
            b.u16(3).u16(10).link(4, groups);
        }
        return b.pack();
    }

    /** Format 4: runs of characters, whose glyphs are a run too, or are listed. Null if that gets too large. */
    private static Block segments(List<int[]> pairs) {
        List<int[]> runs = new ArrayList<>();
        for (int i = 0; i < pairs.size() && pairs.get(i)[0] < 0xFFFF; ) {
            int start = i++;
            boolean even = true;
            while (i < pairs.size() && pairs.get(i)[0] == pairs.get(i - 1)[0] + 1 && pairs.get(i)[0] < 0xFFFF) {
                even &= pairs.get(i)[1] == pairs.get(i - 1)[1] + 1;
                i++;
            }
            runs.add(new int[]{start, i, even ? 1 : 0});
        }
        int n = runs.size() + 1;
        int power = 1;
        int log = 0;
        while (2 * power <= n) {
            power *= 2;
            log++;
        }
        Block b = new Block().u16(4).u16(0).u16(0).u16(2 * n).u16(2 * power).u16(log).u16(2 * (n - power));
        for (int[] run : runs) {
            b.u16(pairs.get(run[1] - 1)[0]);
        }
        b.u16(0xFFFF).u16(0);
        for (int[] run : runs) {
            b.u16(pairs.get(run[0])[0]);
        }
        b.u16(0xFFFF);
        for (int[] run : runs) {
            b.u16(run[2] == 1 ? pairs.get(run[0])[1] - pairs.get(run[0])[0] : 0);
        }
        b.u16(1);
        Block listed = new Block();
        for (int i = 0; i < runs.size(); i++) {
            int[] run = runs.get(i);
            b.u16(run[2] == 1 ? 0 : 2 * (n - i) + listed.size());
            for (int k = run[0]; k < run[1] && run[2] == 0; k++) {
                listed.u16(pairs.get(k)[1]);
            }
        }
        b.u16(0).copy(listed);
        if (b.size() > 0xFFFF) {
            return null;
        }
        b.set16(2, b.size());
        return b;
    }

    /** Format 12: runs of characters whose glyphs are a run too. */
    private static Block groups(List<int[]> pairs) {
        Block b = new Block().u16(12).u16(0).i32(0).i32(0).i32(0);
        int n = 0;
        for (int i = 0; i < pairs.size(); n++) {
            int start = i++;
            while (i < pairs.size() && pairs.get(i)[0] == pairs.get(i - 1)[0] + 1 && pairs.get(i)[1] == pairs.get(i - 1)[1] + 1) {
                i++;
            }
            b.i32(pairs.get(start)[0]).i32(pairs.get(i - 1)[0]).i32(pairs.get(start)[1]);
        }
        b.set32(4, b.size());
        b.set32(12, n);
        return b;
    }

    /** Format 14: characters with a variation selector after them. Null if there are none. */
    private Block selectors(Set<Integer> kept, GlyphSet glyphs) {
        Block records = new Block();
        int n = 0;
        for (int selector : kept) {
            if (!Unicode.isVariationSelector(selector)) {
                continue;
            }
            Block usual = new Block();
            Block other = new Block();
            for (int c : kept) {
                int glyph = font.glyph(c, selector);
                if (glyph != 0 && glyph == font.glyph(c)) {
                    usual.u24(c).u8(0);
                } else if (glyph != 0) {
                    other.u24(c).u16(glyphs.now(glyph));
                }
            }
            if (usual.size() + other.size() > 0) {
                records.u24(selector).link(4, usual.size() == 0 ? null : new Block().i32(usual.size() / 4).append(usual))
                        .link(4, other.size() == 0 ? null : new Block().i32(other.size() / 5).append(other));
                n++;
            }
        }
        if (n == 0) {
            return null;
        }
        byte[] table = new Block().u16(14).i32(0).i32(n).append(records).pack();
        Block b = new Block().copy(new Bytes(table));
        b.set32(2, b.size());
        return b;
    }

    private void metrics(GlyphSet glyphs, boolean trueType, Map<String, byte[]> out) {
        int[] all = glyphs.all();
        Metrics metrics = font.metrics();
        int full = all.length;
        while (full > 1 && metrics.advance(all[full - 1]) == metrics.advance(all[full - 2])) {
            full--;
        }
        Block hmtx = new Block();
        for (int i = 0; i < all.length; i++) {
            if (i < full) {
                hmtx.u16(metrics.advance(all[i]));
            }
            hmtx.u16(metrics.leftBearing(all[i]));
        }
        out.put("hmtx", hmtx.toBytes());
        Block hhea = new Block().copy(tables.need("hhea"));
        hhea.set16(34, full);
        out.put("hhea", hhea.toBytes());
        Block maxp = new Block().copy(tables.need("maxp"));
        maxp.set16(4, all.length);
        if (trueType && maxp.size() >= 32) {
            maxp.set16(14, 1);
            for (int at = 16; at <= 26; at += 2) {
                maxp.set16(at, 0);
            }
        }
        out.put("maxp", maxp.toBytes());
        Bytes hvar = tables.get("HVAR");
        if (hvar != null && hvar.ref32(4) != null) {
            StoreWriter store = new StoreWriter(hvar.ref32(4));
            Bytes map = hvar.ref32(8);
            Block indices = new Block().u8(0).u8(0x3F).u16(all.length);
            for (int glyph : all) {
                int index = map == null ? glyph : VariationStore.entry(map, glyph);
                int inner = store.use(index >>> 16, index & 0xFFFF);
                indices.i32(inner < 0 ? -1 : index & 0xFFFF0000 | inner);
            }
            out.put("HVAR", new Block().i32(0x10000).link(4, store.block()).link(4, indices).i32(0).i32(0).pack());
        }
    }

    private void kern(GlyphSet glyphs, Map<String, byte[]> out) {
        Bytes in = tables.get("kern");
        if (in == null) {
            return;
        }
        Block tables = new Block();
        int count = 0;
        for (Bytes part : Kern.tables(in)) {
            Block pairs = new Block();
            int n = part.u16(0);
            for (int i = 0; i < n && 14 + 6 * i <= part.length(); i++) {
                int at = 8 + 6 * i;
                if (glyphs.has(part.u16(at)) && glyphs.has(part.u16(at + 2))) {
                    pairs.u16(glyphs.now(part.u16(at))).u16(glyphs.now(part.u16(at + 2))).u16(part.u16(at + 4));
                }
            }
            int left = pairs.size() / 6;
            if (left > 0) {
                int power = 1;
                int log = 0;
                while (2 * power <= left) {
                    power *= 2;
                    log++;
                }
                tables.i32(16 + pairs.size()).u16(0).u16(0).u16(left).u16(6 * power).u16(log).u16(6 * (left - power)).copy(pairs);
                count++;
            }
        }
        if (count > 0) {
            out.put("kern", kern(tables, count));
        }
    }

    /** With 16 bit lengths, as all programs read them, if that is enough; else as Apple has it, with 32 bits. */
    private static byte[] kern(Block apple, int count) {
        Bytes in = new Bytes(apple.toBytes());
        Block b = new Block().u16(0).u16(count);
        for (int at = 0, i = 0; i < count; i++) {
            int length = in.u32(at);
            if (length - 2 > 0xFFFF && count > 1) {
                return new Block().i32(0x10000).i32(count).copy(apple).toBytes();
            }
            b.u16(0).u16(length - 2).u16(1).copy(in.part(at + 8, length - 8));
            at += length;
        }
        return b.toBytes();
    }

    private void others(Set<Integer> kept, Map<String, byte[]> out) {
        Bytes post = tables.get("post");
        Block names = new Block().i32(0x30000);
        out.put("post", (post == null || post.length() < 32 ? names.i32(0).i32(0).i32(0).i32(0).i32(0).i32(0).i32(0)
                : names.copy(post.part(4, 28))).toBytes());
        if (tables.get("OS/2") != null) {
            Block os2 = new Block().copy(tables.get("OS/2"));
            int first = 0xFFFF;
            int last = 0;
            for (int c : kept) {
                first = Math.min(first, c);
                last = Math.max(last, Math.min(0xFFFF, c));
            }
            if (os2.size() >= 68) {
                os2.set16(64, first);
                os2.set16(66, last);
            }
            out.put("OS/2", os2.toBytes());
        }
        if (!out.containsKey("head")) {
            out.put("head", new Block().copy(tables.need("head")).toBytes());
        }
    }

    private static int sum(byte[] table) {
        int sum = 0;
        for (int i = 0; i < table.length; i++) {
            sum += (table[i] & 0xFF) << 24 - 8 * (i % 4);
        }
        return sum;
    }

    private static byte[] file(Map<String, byte[]> tables, boolean trueType) {
        Block head = new Block().copy(new Bytes(tables.get("head")));
        head.set32(8, 0);
        tables.put("head", head.toBytes());
        int n = tables.size();
        int power = 1;
        int log = 0;
        while (2 * power <= n) {
            power *= 2;
            log++;
        }
        Block out = new Block().i32(trueType ? 0x10000 : 0x4F54544F).u16(n).u16(16 * power).u16(log).u16(16 * (n - power));
        int at = 12 + 16 * n;
        int headAt = 0;
        for (Map.Entry<String, byte[]> table : tables.entrySet()) {
            int length = table.getValue().length;
            headAt = table.getKey().equals("head") ? at : headAt;
            out.tag(table.getKey()).i32(sum(table.getValue())).i32(at).i32(length);
            at += length + 3 & ~3;
        }
        for (byte[] table : tables.values()) {
            out.copy(new Bytes(table)).align(4);
        }
        out.set32(headAt + 8, 0xB1B0AFBA - sum(out.toBytes()));
        return out.toBytes();
    }
}
