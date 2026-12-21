package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;

/** A number for each character, where many in a row have the same. */
final class Runs {

    private final int[] ends;
    private final int[] values;

    /** @param data pairs of how many characters, and their number, as {@link Digits} */
    Runs(String data) {
        Digits in = new Digits(data);
        List<int[]> all = new ArrayList<>();
        int end = 0;
        while (in.more()) {
            end += in.next();
            all.add(new int[]{end, in.next()});
        }
        ends = new int[all.size()];
        values = new int[all.size()];
        for (int i = 0; i < ends.length; i++) {
            ends[i] = all.get(i)[0];
            values[i] = all.get(i)[1];
        }
    }

    int of(int c) {
        int low = 0;
        int high = ends.length - 1;
        while (low < high) {
            int mid = low + high >> 1;
            if (c < ends[mid]) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        return values[low];
    }
}
