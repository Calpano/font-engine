package com.calpano.fontengine;

/**
 * All scripts of Unicode.
 * Written by {@code tools/gen-unicode.py} from Unicode 18.0.0.
 * Copyright (c) 1991-2026 Unicode, Inc., Unicode License v3, see {@code licenses/unicode.txt}.
 */
public enum Script {
    ADLAM("adlm", null, Way.LEFTWARDS),
    AHOM("ahom"),
    ANATOLIAN_HIEROGLYPHS("hluw"),
    ARABIC("arab", null, Way.LEFTWARDS),
    ARMENIAN("armn"),
    AVESTAN("avst", null, Way.LEFTWARDS),
    BALINESE("bali"),
    BAMUM("bamu"),
    BASSA_VAH("bass"),
    BATAK("batk"),
    BENGALI("beng", "bng2", Way.RIGHTWARDS),
    BERIA_ERFE("berf"),
    BHAIKSUKI("bhks"),
    BOPOMOFO("bopo"),
    BRAHMI("brah"),
    BRAILLE("brai"),
    BUGINESE("bugi"),
    BUHID("buhd"),
    CANADIAN_ABORIGINAL("cans"),
    CARIAN("cari"),
    CAUCASIAN_ALBANIAN("aghb"),
    CHAKMA("cakm"),
    CHAM("cham"),
    CHEROKEE("cher"),
    CHORASMIAN("chrs", null, Way.LEFTWARDS),
    COPTIC("copt"),
    CUNEIFORM("xsux"),
    CYPRIOT("cprt", null, Way.LEFTWARDS),
    CYPRO_MINOAN("cpmn"),
    CYRILLIC("cyrl"),
    DESERET("dsrt"),
    DEVANAGARI("deva", "dev2", Way.RIGHTWARDS),
    DIVES_AKURU("diak"),
    DOGRA("dogr"),
    DUPLOYAN("dupl"),
    EGYPTIAN_HIEROGLYPHS("egyp"),
    ELBASAN("elba"),
    ELYMAIC("elym", null, Way.LEFTWARDS),
    ETHIOPIC("ethi"),
    GARAY("gara", null, Way.LEFTWARDS),
    GEORGIAN("geor"),
    GLAGOLITIC("glag"),
    GOTHIC("goth"),
    GRANTHA("gran"),
    GREEK("grek"),
    GUJARATI("gujr", "gjr2", Way.RIGHTWARDS),
    GUNJALA_GONDI("gong"),
    GURMUKHI("guru", "gur2", Way.RIGHTWARDS),
    GURUNG_KHEMA("gukh"),
    HAN("hani"),
    HANGUL("hang"),
    HANIFI_ROHINGYA("rohg", null, Way.LEFTWARDS),
    HANUNOO("hano"),
    HATRAN("hatr", null, Way.LEFTWARDS),
    HEBREW("hebr", null, Way.LEFTWARDS),
    HIRAGANA("kana"),
    IMPERIAL_ARAMAIC("armi", null, Way.LEFTWARDS),
    INSCRIPTIONAL_PAHLAVI("phli", null, Way.LEFTWARDS),
    INSCRIPTIONAL_PARTHIAN("prti", null, Way.LEFTWARDS),
    JAVANESE("java"),
    JURCHEN("jurc"),
    KAITHI("kthi"),
    KANNADA("knda", "knd2", Way.RIGHTWARDS),
    KATAKANA("kana"),
    KAWI("kawi"),
    KAYAH_LI("kali"),
    KHAROSHTHI("khar", null, Way.LEFTWARDS),
    KHITAN_SMALL_SCRIPT("kits"),
    KHMER("khmr"),
    KHOJKI("khoj"),
    KHUDAWADI("sind"),
    KIRAT_RAI("krai"),
    LAO("lao "),
    LATIN("latn"),
    LEPCHA("lepc"),
    LIMBU("limb"),
    LINEAR_A("lina"),
    LINEAR_B("linb"),
    LISU("lisu"),
    LYCIAN("lyci"),
    LYDIAN("lydi", null, Way.LEFTWARDS),
    MAHAJANI("mahj"),
    MAKASAR("maka"),
    MALAYALAM("mlym", "mlm2", Way.RIGHTWARDS),
    MANDAIC("mand", null, Way.LEFTWARDS),
    MANICHAEAN("mani", null, Way.LEFTWARDS),
    MARCHEN("marc"),
    MASARAM_GONDI("gonm"),
    MEDEFAIDRIN("medf"),
    MEETEI_MAYEK("mtei"),
    MENDE_KIKAKUI("mend", null, Way.LEFTWARDS),
    MEROITIC_CURSIVE("merc", null, Way.LEFTWARDS),
    MEROITIC_HIEROGLYPHS("mero", null, Way.LEFTWARDS),
    MIAO("plrd"),
    MODI("modi"),
    MONGOLIAN("mong"),
    MRO("mroo"),
    MULTANI("mult"),
    MYANMAR("mymr", "mym2", Way.RIGHTWARDS),
    NABATAEAN("nbat", null, Way.LEFTWARDS),
    NAG_MUNDARI("nagm"),
    NANDINAGARI("nand"),
    NEWA("newa"),
    NEW_TAI_LUE("talu"),
    NKO("nko ", null, Way.LEFTWARDS),
    NUSHU("nshu"),
    NYIAKENG_PUACHUE_HMONG("hmnp"),
    OGHAM("ogam"),
    OLD_HUNGARIAN("hung", null, Way.ANY),
    OLD_ITALIC("ital", null, Way.ANY),
    OLD_NORTH_ARABIAN("narb", null, Way.LEFTWARDS),
    OLD_PERMIC("perm"),
    OLD_PERSIAN("xpeo"),
    OLD_SOGDIAN("sogo", null, Way.LEFTWARDS),
    OLD_SOUTH_ARABIAN("sarb", null, Way.LEFTWARDS),
    OLD_TURKIC("orkh", null, Way.LEFTWARDS),
    OLD_UYGHUR("ougr", null, Way.LEFTWARDS),
    OL_CHIKI("olck"),
    OL_ONAL("onao"),
    ORIYA("orya", "ory2", Way.RIGHTWARDS),
    OSAGE("osge"),
    OSMANYA("osma"),
    PAHAWH_HMONG("hmng"),
    PALMYRENE("palm", null, Way.LEFTWARDS),
    PAU_CIN_HAU("pauc"),
    PHAGS_PA("phag"),
    PHOENICIAN("phnx", null, Way.LEFTWARDS),
    PROTO_CUNEIFORM("pcun"),
    PSALTER_PAHLAVI("phlp", null, Way.LEFTWARDS),
    REJANG("rjng"),
    RUNIC("runr", null, Way.ANY),
    SAMARITAN("samr", null, Way.LEFTWARDS),
    SAURASHTRA("saur"),
    SEAL("seal"),
    SHARADA("shrd"),
    SHAVIAN("shaw"),
    SIDDHAM("sidd"),
    SIDETIC("sidt", null, Way.LEFTWARDS),
    SIGNWRITING("sgnw"),
    SINHALA("sinh"),
    SOGDIAN("sogd", null, Way.LEFTWARDS),
    SORA_SOMPENG("sora"),
    SOYOMBO("soyo"),
    SUNDANESE("sund"),
    SUNUWAR("sunu"),
    SYLOTI_NAGRI("sylo"),
    SYRIAC("syrc", null, Way.LEFTWARDS),
    TAGALOG("tglg"),
    TAGBANWA("tagb"),
    TAI_LE("tale"),
    TAI_THAM("lana"),
    TAI_VIET("tavt"),
    TAI_YO("tayo"),
    TAKRI("takr"),
    TAMIL("taml", "tml2", Way.RIGHTWARDS),
    TANGSA("tnsa"),
    TANGUT("tang"),
    TELUGU("telu", "tel2", Way.RIGHTWARDS),
    THAANA("thaa", null, Way.LEFTWARDS),
    THAI("thai"),
    TIBETAN("tibt"),
    TIFINAGH("tfng", null, Way.ANY),
    TIRHUTA("tirh"),
    TODHRI("todr"),
    TOLONG_SIKI("tols"),
    TOTO("toto"),
    TULU_TIGALARI("tutg"),
    UGARITIC("ugar"),
    VAI("vai "),
    VITHKUQI("vith"),
    WANCHO("wcho"),
    WARANG_CITI("wara"),
    YEZIDI("yezi", null, Way.LEFTWARDS),
    YI("yi  "),
    ZANABAZAR_SQUARE("zanb");

    /** In which direction a script is written. */
    enum Way {
        RIGHTWARDS, LEFTWARDS, ANY
    }

    private final String tag;
    private final String newer;
    private final Way way;

    Script(String tag) {
        this(tag, null, Way.RIGHTWARDS);
    }

    Script(String tag, String newer, Way way) {
        this.tag = tag;
        this.newer = newer;
        this.way = way;
    }

    /** As OpenType calls it. */
    public String tag() {
        return tag;
    }

    /** Whether it is written from right to left. */
    public boolean isRightToLeft() {
        return way == Way.LEFTWARDS;
    }

    Way way() {
        return way;
    }

    /** What rules for this script can be listed under in a font, the best first: some scripts got new rules later. */
    String[] tags() {
        return newer == null ? new String[]{tag}
                : this == MYANMAR ? new String[]{newer, tag} : new String[]{newer.substring(0, 3) + "3", newer, tag};
    }
}
