package com.calpano.fontengine;

/**
 * What is special about shaping a script. This one is for all scripts about which nothing is, like Latin, Greek, Cyrillic,
 * Georgian, Han, Hiragana and Katakana; others change a part of it. It is shared by all texts of a {@link Setup}: what belongs to
 * one text has to be in its {@link ShapedRun}.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
class ScriptShaper {

    /** How characters are composed and taken apart before their glyphs are looked up. */
    enum Composition {
        /** Taken apart if the font does not have them. */
        NONE,
        /** Letters and marks are one character where the font has it. */
        COMPOSED,
        /** The same, but all are taken apart first. */
        TAKEN_APART_FIRST
    }

    /** When the width of marks is set to 0. */
    enum MarkWidth {
        KEPT, BEFORE_POSITIONING, AFTER_POSITIONING
    }

    /** For fonts that have all that is special about the script in Apple's tables: then nothing else is done. */
    static final class ByFont extends ScriptShaper {

        @Override
        MarkWidth markWidth() {
            return MarkWidth.KEPT;
        }
    }

    /** The one for a script, by what the font calls the rules it has for it, or null if it has none. */
    static ScriptShaper of(Script script, String rules) {
        if (script == null) {
            return new ScriptShaper();
        }
        boolean common = "DFLT".equals(rules) || "latn".equals(rules);
        return switch (script) {
            case LATIN, GREEK, CYRILLIC -> new ScriptShaper();
            case ARABIC -> new ArabicShaper();
            case SYRIAC -> "DFLT".equals(rules) ? new ScriptShaper() : new ArabicShaper();
            case THAI, LAO -> new ThaiShaper();
            case HANGUL -> new HangulShaper();
            case HEBREW -> new HebrewShaper();
            case BENGALI, DEVANAGARI, GUJARATI, GURMUKHI, KANNADA, MALAYALAM, ORIYA, TAMIL, TELUGU ->
                    common ? new ScriptShaper() : rules != null && rules.endsWith("3") ? new UniversalShaper() : new IndicShaper(script);
            case KHMER -> new KhmerShaper();
            case MYANMAR -> common || "mymr".equals(rules) ? new ScriptShaper() : new MyanmarShaper();
            case ADLAM, AHOM, BALINESE, BATAK, BERIA_ERFE, BHAIKSUKI, BRAHMI, BUGINESE, BUHID, CHAKMA, CHAM, CHORASMIAN,
                 CYPRO_MINOAN, DIVES_AKURU, DOGRA, DUPLOYAN, EGYPTIAN_HIEROGLYPHS, ELYMAIC, GARAY, GRANTHA, GUNJALA_GONDI,
                 GURUNG_KHEMA, HANIFI_ROHINGYA, HANUNOO, JAVANESE, JURCHEN, KAITHI, KAWI, KAYAH_LI, KHAROSHTHI,
                 KHITAN_SMALL_SCRIPT, KHOJKI, KHUDAWADI, KIRAT_RAI, LEPCHA, LIMBU, MAHAJANI, MAKASAR, MANDAIC, MANICHAEAN,
                 MARCHEN, MASARAM_GONDI, MEDEFAIDRIN, MEETEI_MAYEK, MIAO, MODI, MONGOLIAN, MULTANI, NAG_MUNDARI,
                 NANDINAGARI, NEWA, NKO, NYIAKENG_PUACHUE_HMONG, OLD_SOGDIAN, OLD_UYGHUR, OL_ONAL, PAHAWH_HMONG, PHAGS_PA,
                 PROTO_CUNEIFORM, PSALTER_PAHLAVI, REJANG, SAURASHTRA, SEAL, SHARADA, SIDDHAM, SIDETIC, SINHALA, SOGDIAN,
                 SOYOMBO, SUNDANESE, SUNUWAR, SYLOTI_NAGRI, TAGALOG, TAGBANWA, TAI_LE, TAI_THAM, TAI_VIET, TAI_YO, TAKRI,
                 TANGSA, TIBETAN, TIFINAGH, TIRHUTA, TODHRI, TOLONG_SIKI, TOTO, TULU_TIGALARI, VITHKUQI, WANCHO, YEZIDI,
                 ZANABAZAR_SQUARE -> common ? new ScriptShaper() : new UniversalShaper();
            default -> new ScriptShaper();
        };
    }

    /** Whether the shaper cuts text into syllables: then it takes symbols apart, and puts circles where a letter is missing. */
    static boolean hasSyllables(Script script) {
        ScriptShaper shaper = of(script, "");
        return shaper.composition() == Composition.TAKEN_APART_FIRST;
    }

    /** Adds the features of the script. */
    void features(Plan plan, Script script) {
    }

    /** Changes the features, once also those for all scripts and those asked for are there. */
    void override(Plan plan) {
    }

    /** Changes characters, before they are composed. */
    void prepare(ShapedRun run) {
    }

    Composition composition() {
        return Composition.COMPOSED;
    }

    /** As {@link Unicode#decomposed}. */
    int[] decomposed(ShapedRun run, int c) {
        return Unicode.decomposed(c);
    }

    /** As {@link Unicode#composed}. */
    int composed(ShapedRun run, int a, int b) {
        return Unicode.composed(a, b);
    }

    /** Changes the order of the marks from {@code start} up to before {@code end}, which are sorted. */
    void reorderMarks(ShapedRun run, int start, int end) {
    }

    /** Chooses to which glyphs the features of the script are applied. */
    void masks(ShapedRun run) {
    }

    MarkWidth markWidth() {
        return MarkWidth.AFTER_POSITIONING;
    }

    /** Whether marks are put on letters by their boxes, and old kerning is used, if the font has no rules for that. */
    boolean placesItself() {
        return true;
    }

    /** Under which script the rules that move glyphs have to be in the font, or null. */
    String positioningScript() {
        return null;
    }

    /** Changes the line once it is complete, and in the order in which it is drawn. */
    void finish(ShapedRun run) {
    }
}
