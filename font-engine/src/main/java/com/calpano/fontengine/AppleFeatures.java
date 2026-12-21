package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Apple's numbers for features, a type and a setting, by the tags that OpenType has for them.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class AppleFeatures {

    static final int LETTER_CASE = 3;
    static final int SMALL_CAPS = 3;
    static final int LOWER_CASE = 37;
    static final int LOWER_CASE_SMALL_CAPS = 1;
    static final int LANGUAGE = 39;
    private static final int ALTERNATIVES = 17;

    /** Tag, type, the setting that turns it on, and the one that turns it off. */
    private static final String MAPPED = "afrc,11,1,0 c2pc,38,2,0 c2sc,38,1,0 calt,36,0,1 case,33,0,1 clig,1,18,19 cpsp,33,2,3 "
            + "cswh,36,4,5 dlig,1,4,5 expt,20,10,16 frac,11,2,0 fwid,22,1,7 halt,22,6,7 hist,40,0,1 hkna,34,0,1 hlig,1,20,21 "
            + "hngl,23,1,0 hojo,20,12,16 hwid,22,2,7 ital,32,2,3 jp04,20,11,16 jp78,20,2,16 jp83,20,3,16 jp90,20,4,16 liga,1,2,3 "
            + "lnum,21,1,2 mgrk,15,10,11 nlck,20,13,16 onum,21,0,2 ordn,10,3,0 palt,22,5,7 pcap,37,2,0 pkna,22,0,7 pnum,6,1,4 "
            + "pwid,22,0,7 qwid,22,4,7 rlig,1,0,1 ruby,28,2,3 sinf,10,4,0 smcp,37,1,0 smpl,20,1,16 subs,10,2,0 sups,10,1,0 "
            + "swsh,36,2,3 titl,19,4,0 tnam,20,14,16 tnum,6,0,4 trad,20,0,16 twid,22,3,7 unic,3,14,15 valt,22,5,7 vert,4,0,1 "
            + "vhal,22,6,7 vkna,34,2,3 vpal,22,5,7 vrt2,4,0,1 vrtr,4,2,3 zero,14,4,5";

    private AppleFeatures() {
    }

    /** Null if there is no such feature; else type, on and off. */
    private static int[] mapped(String tag) {
        if (tag.length() == 4 && tag.startsWith("ss") && tag.compareTo("ss01") >= 0 && tag.compareTo("ss20") <= 0) {
            int n = 10 * (tag.charAt(2) - '0') + tag.charAt(3) - '0';
            return n < 1 || n > 20 ? null : new int[]{35, 2 * n, 2 * n + 1};
        }
        for (String entry : MAPPED.split(" ")) {
            if (entry.startsWith(tag + ",")) {
                String[] f = entry.split(",");
                return new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3])};
            }
        }
        return null;
    }

    /** The settings that these features ask for, as far as the font knows them: type and setting. */
    static List<int[]> asked(Bytes feat, Map<String, Integer> features) {
        List<int[]> all = new ArrayList<>();
        for (Map.Entry<String, Integer> e : new TreeMap<>(features).entrySet()) {
            boolean alternatives = e.getKey().equals("aalt");
            int[] to = alternatives ? new int[]{ALTERNATIVES, 0, 0} : mapped(e.getKey());
            if (to == null) {
                continue;
            }
            int flags = flags(feat, to[0]);
            if (flags < 0 && to[0] == LOWER_CASE && to[1] == LOWER_CASE_SMALL_CAPS) {
                flags = flags(feat, LETTER_CASE);
            }
            if (flags < 0) {
                continue;
            }
            int setting = alternatives ? e.getValue() : e.getValue() != 0 ? to[1] : to[2];
            boolean exclusive = alternatives || (flags & 0x8000) != 0;
            boolean there = false;
            for (int[] old : all) {
                there |= old[0] == to[0] && (exclusive || old[1] >> 1 == setting >> 1);
            }
            if (!there) {
                all.add(new int[]{to[0], setting});
            }
        }
        return all;
    }

    /** What the table {@code feat} says about a type, or -1 if it does not have it. */
    private static int flags(Bytes feat, int type) {
        for (int i = 0; feat != null && feat.i32(0) != 0 && i < feat.u16(4); i++) {
            int at = 12 + 12 * i;
            if (feat.u16(at) == type) {
                return feat.u16(at + 2) == 0 ? -1 : feat.u16(at + 8);
            }
        }
        return -1;
    }

    static boolean contains(List<int[]> settings, int type, int setting) {
        for (int[] s : settings) {
            if (s[0] == type && s[1] == setting) {
                return true;
            }
        }
        return false;
    }

    /** Whether the language with this number, from 1, in the table {@code ltag} is that of the text. */
    static boolean isLanguage(Bytes ltag, int number, String language) {
        if (ltag == null || language == null || number < 1 || number > ltag.u32(8)) {
            return false;
        }
        int from = ltag.u16(8 + 4 * number);
        int length = ltag.u16(10 + 4 * number);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < length; i++) {
            b.append((char) ltag.u8(from + i));
        }
        String name = b.toString().toLowerCase().replace('_', '-');
        String own = language.toLowerCase().replace('_', '-');
        return length > 0 && (own.equals(name) || own.startsWith(name + "-"));
    }
}
