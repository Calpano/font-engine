package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/** Writes an ItemVariationStore with only those rows that are still used. They get new inner indices, not new outer ones. */
final class StoreWriter {

    private final Bytes store;
    private final int[][] now;
    private final List<List<Integer>> rows = new ArrayList<>();

    StoreWriter(Bytes store) {
        this.store = store;
        now = new int[store.u16(6)][];
        for (int i = 0; i < now.length; i++) {
            Bytes data = store.ref32(8 + 4 * i);
            now[i] = new int[data == null ? 0 : data.u16(0)];
            rows.add(new ArrayList<>());
        }
    }

    void useAll() {
        for (int outer = 0; outer < now.length; outer++) {
            for (int inner = 0; inner < now[outer].length; inner++) {
                use(outer, inner);
            }
        }
    }

    /** Keeps a row and returns its new inner index, or -1 if there is no such row. */
    int use(int outer, int inner) {
        if (outer >= now.length || inner >= now[outer].length) {
            return -1;
        }
        if (now[outer][inner] == 0) {
            rows.get(outer).add(inner);
            now[outer][inner] = rows.get(outer).size();
        }
        return now[outer][inner] - 1;
    }

    Block block() {
        Bytes regions = store.from(store.u32(2));
        Block block = new Block().u16(1)
                .link(4, new Block().copy(regions.part(0, 4 + 6 * regions.u16(0) * regions.u16(2)))).u16(now.length);
        for (int outer = 0; outer < now.length; outer++) {
            Bytes data = store.ref32(8 + 4 * outer);
            if (data == null) {
                block.link(4, null);
                continue;
            }
            int n = data.u16(4);
            int size = ((data.u16(2) & 0x8000) != 0 ? 2 : 1) * (n + (data.u16(2) & 0x7FFF));
            Block part = new Block().u16(rows.get(outer).size()).copy(data.part(2, 4 + 2 * n));
            for (int inner : rows.get(outer)) {
                part.copy(data.part(6 + 2 * n + inner * size, size));
            }
            block.link(4, part);
        }
        return block;
    }
}
