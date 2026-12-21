package com.calpano.fontengine;

/** What kind each glyph is, and which marks go together: the table {@code GDEF}. */
final class Gdef {

    /**
     * Fonts in which letters are said to be marks, by the lengths of their tables GDEF, GSUB and GPOS: versions of Times New
     * Roman, Courier New, Tahoma, Padauk and others. The list is that of HarfBuzz.
     */
    private static final int[][] WRONG = {
            {442, 2874, 42038}, {430, 2874, 40662}, {442, 2874, 39116}, {430, 2874, 39374}, {490, 3046, 41638},
            {478, 3046, 41902}, {898, 12554, 46470}, {910, 12566, 47732}, {928, 23298, 59332}, {940, 23310, 60732},
            {964, 23836, 60072}, {976, 23832, 61456}, {994, 24474, 60336}, {1006, 24470, 61740}, {1006, 24576, 61346},
            {1018, 24572, 62828}, {1006, 24576, 61352}, {1018, 24572, 62834}, {832, 7324, 47162}, {844, 7302, 45474},
            {180, 13054, 7254}, {192, 12638, 7254}, {192, 12690, 7254}, {188, 248, 3852}, {188, 264, 3426},
            {1058, 47032, 11818}, {1046, 47030, 12600}, {1058, 71796, 16770}, {1046, 71790, 17862}, {1046, 71788, 17112},
            {1058, 71794, 17514}, {1330, 109904, 57938}, {1330, 109904, 58972}, {1004, 59092, 14836}, {588, 5078, 14418},
            {588, 5078, 14238}, {894, 17162, 33960}, {894, 17154, 34472}, {816, 7868, 17052}, {816, 7868, 17138}};

    private final Bytes kinds;
    private final Bytes markClasses;
    private final Bytes markSets;
    private final VariationStore variations;

    /** @param table null if the font has none */
    Gdef(Bytes table, double[] at) {
        int minor = table == null ? 0 : table.u16(2);
        kinds = table == null ? null : table.ref16(4);
        markClasses = table == null ? null : table.ref16(10);
        markSets = minor < 2 ? null : table.ref16(12);
        Bytes store = minor < 3 || at.length == 0 ? null : table.ref32(14);
        variations = store == null ? null : new VariationStore(store, at);
    }

    /** Whether what the font says about its glyphs is known to be wrong. */
    static boolean isWrong(Bytes gdef, Bytes gsub, Bytes gpos) {
        for (int[] lengths : WRONG) {
            if (gdef != null && gsub != null && gpos != null && gdef.length() == lengths[0] && gsub.length() == lengths[1]
                    && gpos.length() == lengths[2]) {
                return true;
            }
        }
        return false;
    }

    /** Sets the kind for the glyph's id; {@code guess} is for fonts that do not say it. */
    void classify(Glyph g, int guess) {
        if (kinds == null) {
            g.kind = guess;
        } else {
            g.kind = switch (Coverage.classOf(kinds, g.id)) {
                case 1 -> Glyph.BASE;
                case 2 -> Glyph.LIGATURE;
                case 3 -> Glyph.MARK;
                default -> 0;
            };
        }
        g.markClass = g.isMark() ? Coverage.classOf(markClasses, g.id) : 0;
    }

    boolean inMarkSet(int set, int glyph) {
        return markSets != null && set < markSets.u16(2) && Coverage.index(markSets.ref32(4 + 4 * set), glyph) >= 0;
    }

    /** The change that a device table at {@code device} of {@code base} asks for; those for pixels ask for none. */
    double delta(Bytes base, int device) {
        if (variations == null || device == 0) {
            return 0;
        }
        Bytes d = base.from(device);
        return d.u16(4) != 0x8000 ? 0 : variations.delta(d.u16(0), d.u16(2));
    }
}
