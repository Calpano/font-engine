package com.calpano.fontengine;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** The tables of a font file by their tags, unpacked if they were compressed. */
final class Tables {

    private static final int COLLECTION = 0x74746366;
    private static final int WOFF = 0x774F4646;
    private static final int WOFF2 = 0x774F4632;
    private static final int TRUE_TYPE = 0x00010000;
    private static final int APPLE = 0x74727565;
    private static final int OPEN_TYPE = 0x4F54544F;

    private final Map<String, Bytes> byTag = new HashMap<>();

    private Tables() {
    }

    static Tables read(byte[] file, int index) {
        Bytes in = new Bytes(file);
        int kind = in.i32(0);
        if (kind == WOFF2) {
            throw new IllegalArgumentException("this is WOFF2: read it with Woff2 of font-engine-woff2");
        }
        if (kind == COLLECTION) {
            if (index < 0 || index >= in.u32(8)) {
                throw new IllegalArgumentException("no font " + index + " in this collection");
            }
            return sfnt(in, in.u32(12 + 4 * index));
        }
        if (index != 0) {
            throw new IllegalArgumentException("no font " + index + " in this file, it has one");
        }
        return kind == WOFF ? woff(in) : sfnt(in, 0);
    }

    private static Tables sfnt(Bytes in, int at) {
        int kind = in.i32(at);
        if (kind != TRUE_TYPE && kind != APPLE && kind != OPEN_TYPE) {
            throw new IllegalArgumentException("this is no TTF, OTF or WOFF font");
        }
        Tables tables = new Tables();
        int n = in.u16(at + 4);
        for (int i = 0; i < n; i++) {
            int entry = at + 12 + 16 * i;
            tables.byTag.put(in.tag(entry), in.part(in.u32(entry + 8), in.u32(entry + 12)));
        }
        return tables;
    }

    private static Tables woff(Bytes in) {
        Tables tables = new Tables();
        int n = in.u16(12);
        for (int i = 0; i < n; i++) {
            int entry = 44 + 20 * i;
            String tag = in.tag(entry);
            int packed = in.u32(entry + 8);
            int size = in.u32(entry + 12);
            Bytes table = in.part(in.u32(entry + 4), packed);
            if (packed < size) {
                table = new Bytes(Inflate.zlib(table, size));
            }
            tables.byTag.put(tag, table);
        }
        return tables;
    }

    /** Null if there is none, or it is empty. */
    Bytes get(String tag) {
        Bytes table = byTag.get(tag);
        return table == null || table.length() == 0 ? null : table;
    }

    /** Whether there is one, which may be empty. */
    boolean has(String tag) {
        return byTag.containsKey(tag);
    }

    /** The tags, sorted, with the size of each table in bytes, unpacked. */
    Map<String, Integer> sizes() {
        Map<String, Integer> sizes = new TreeMap<>();
        for (Map.Entry<String, Bytes> e : byTag.entrySet()) {
            sizes.put(e.getKey(), e.getValue().length());
        }
        return sizes;
    }

    Bytes need(String tag) {
        Bytes table = get(tag);
        if (table == null) {
            throw new IllegalArgumentException("font has no table '" + tag + "'");
        }
        return table;
    }
}
