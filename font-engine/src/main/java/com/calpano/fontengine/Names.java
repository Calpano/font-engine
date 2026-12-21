package com.calpano.fontengine;

/** Texts about the font: the table {@code name}. */
final class Names {

    private static final int ENGLISH = 0x409;

    private Names() {
    }

    /** The text with this number, in English if there is one, else in any language; or null. */
    static String find(Bytes table, int id) {
        String found = null;
        int best = 0;
        int n = table.u16(2);
        int texts = table.u16(4);
        for (int i = 0; i < n; i++) {
            int record = 6 + 12 * i;
            int platform = table.u16(record);
            int language = table.u16(record + 4);
            int rank = platform == 3 ? language == ENGLISH ? 4 : 2 : platform == 0 ? 3 : platform == 1 && language == 0 ? 1 : 0;
            if (table.u16(record + 6) == id && rank > best) {
                String text = text(table.part(texts + table.u16(record + 10), table.u16(record + 8)), platform != 1);
                if (!text.isEmpty()) {
                    best = rank;
                    found = text;
                }
            }
        }
        return found;
    }

    /** Of the old encoding of the Macintosh, only ASCII is read. */
    private static String text(Bytes in, boolean wide) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i + (wide ? 2 : 1) <= in.length(); i += wide ? 2 : 1) {
            int c = wide ? in.u16(i) : in.u8(i);
            b.append(wide || c < 128 ? (char) c : '?');
        }
        return b.toString();
    }
}
