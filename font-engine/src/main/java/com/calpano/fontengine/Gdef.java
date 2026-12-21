package com.calpano.fontengine;

/** What kind each glyph is, and which marks go together: the table {@code GDEF}. */
final class Gdef {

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
