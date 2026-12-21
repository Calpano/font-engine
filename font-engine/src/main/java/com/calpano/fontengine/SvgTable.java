package com.calpano.fontengine;

import java.nio.charset.StandardCharsets;

/** Color glyphs that are SVG files: the table {@code SVG}. */
final class SvgTable {

    private static final int GZIP = 0x1F8B;
    private static final String COLOR = "var(--color";

    private final Bytes list;
    private int lastEntry = -1;
    private SvgDocument last;

    SvgTable(Bytes table) {
        list = table.from(table.u32(2));
    }

    /** Where the entry for a glyph is, or -1. */
    private int entry(int glyph) {
        int low = 0;
        int high = list.u16(0);
        while (low < high) {
            int mid = low + high >>> 1;
            int at = 2 + 12 * mid;
            if (glyph < list.u16(at)) {
                high = mid;
            } else if (glyph > list.u16(at + 2)) {
                low = mid + 1;
            } else {
                return at;
            }
        }
        return -1;
    }

    boolean has(int glyph) {
        return entry(glyph) >= 0;
    }

    /** A document with only this glyph, whose element still has the id {@code glyph} and its number; or null if there is none. */
    String document(int glyph) {
        int at = entry(glyph);
        if (at < 0) {
            return null;
        }
        if (at != lastEntry) {
            Bytes data = list.part(list.u32(at + 4), list.u32(at + 8));
            byte[] text = new byte[data.length()];
            if (data.length() > 18 && data.u16(0) == GZIP) {
                text = Inflate.gzip(data);
            } else {
                data.copyTo(text, 0);
            }
            last = new SvgDocument(new String(text, StandardCharsets.UTF_8));
            lastEntry = at;
        }
        return last.only("glyph" + glyph);
    }

    /** Puts in the colors of a palette where the document has {@code var(--color0, red)}. */
    static String colored(String document, Bytes cpal, int palette) {
        StringBuilder b = new StringBuilder();
        int done = 0;
        for (int at = document.indexOf(COLOR); at >= 0; at = document.indexOf(COLOR, done)) {
            b.append(document, done, at);
            int digit = at + COLOR.length();
            int number = 0;
            while (digit < document.length() && Character.isDigit(document.charAt(digit)) && number < 0x10000) {
                number = 10 * number + document.charAt(digit++) - '0';
            }
            int depth = 1;
            int end = digit;
            int comma = -1;
            for (; end < document.length() && depth > 0; end++) {
                char c = document.charAt(end);
                depth += c == '(' ? 1 : c == ')' ? -1 : 0;
                comma = c == ',' && comma < 0 ? end : comma;
            }
            if (cpal != null && number < cpal.u16(2)) {
                b.append(color(cpal, palette, number));
            } else {
                b.append(comma < 0 ? "currentColor" : document.substring(comma + 1, end - 1).trim());
            }
            done = end;
        }
        return b.append(document, done, document.length()).toString();
    }

    private static String color(Bytes cpal, int palette, int number) {
        int record = cpal.u32(8) + 4 * (cpal.u16(12 + 2 * palette) + number);
        int alpha = cpal.u8(record + 3);
        if (alpha != 255) {
            return "rgba(" + cpal.u8(record + 2) + "," + cpal.u8(record + 1) + "," + cpal.u8(record) + ","
                    + Math.floor(alpha / 255.0 * 1000 + 0.5) / 1000 + ")";
        }
        StringBuilder b = new StringBuilder("#");
        for (int i = 2; i >= 0; i--) {
            b.append("0123456789abcdef".charAt(cpal.u8(record + i) >> 4)).append("0123456789abcdef".charAt(cpal.u8(record + i) & 15));
        }
        return b.toString();
    }

    /** Writes the table with a document for each glyph, or null if none is left. */
    byte[] write(GlyphSet glyphs) {
        Block entries = new Block();
        int n = 0;
        for (int glyph : glyphs.all()) {
            String document = document(glyph);
            if (document != null) {
                Bytes text = new Bytes(renamed(document, "glyph" + glyph, "glyph" + glyphs.now(glyph)).getBytes(StandardCharsets.UTF_8));
                entries.u16(glyphs.now(glyph)).u16(glyphs.now(glyph)).link(4, new Block().copy(text)).i32(text.length());
                n++;
            }
        }
        return n == 0 ? null : new Block().u16(0).link(4, new Block().u16(n).append(entries)).i32(0).pack();
    }

    /** With another id for the element of the glyph; one that has the new id already gets a longer one. */
    private static String renamed(String document, String from, String to) {
        if (from.equals(to)) {
            return document;
        }
        return id(id(document, to, to + "-other"), from, to);
    }

    /** Replaces an id where it is set and where it is referred to. */
    static String id(String document, String from, String to) {
        String s = document;
        for (String quote : new String[]{"\"", "'"}) {
            s = s.replace("id=" + quote + from + quote, "id=" + quote + to + quote)
                    .replace(quote + "#" + from + quote, quote + "#" + to + quote);
        }
        return s.replace("(#" + from + ")", "(#" + to + ")");
    }
}
