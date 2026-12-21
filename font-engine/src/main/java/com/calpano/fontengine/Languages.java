package com.calpano.fontengine;

import java.util.HashMap;
import java.util.Map;

/** OpenType's own names for languages, by ISO 639-1: those of Europe in the scripts we have. */
final class Languages {

    private static final Map<String, String> TAGS = new HashMap<>();

    static {
        String all = "az AZE,be BEL,bg BGR,br BRE,bs BOS,ca CAT,cs CSY,cy WEL,da DAN,de DEU,el ELL,en ENG,eo NTO,es ESP,et ETI,"
                + "eu EUQ,fi FIN,fo FOS,fr FRA,fy FRI,ga IRI,gd GAE,gl GAL,hr HRV,hu HUN,is ISL,it ITA,kk KAZ,lb LTZ,lt LTH,"
                + "lv LVI,mk MKD,mt MTS,nb NOR,nl NLD,nn NYN,no NOR,oc OCI,pl PLK,pt PTG,rm RMS,ro ROM,ru RUS,se NSM,sk SKY,"
                + "sl SLV,sq SQI,sr SRB,sv SVE,tr TRK,tt TAT,uk UKR";
        for (String entry : all.split(",")) {
            int space = entry.indexOf(' ');
            TAGS.put(entry.substring(0, space), (entry.substring(space + 1) + " ").substring(0, 4));
        }
        TAGS.put("mo", "MOL ");
        TAGS.put("ro-md", "MOL ");
    }

    private Languages() {
    }

    /** @param language such as {@code nl} or {@code de-AT}; null, or one not known here, gives null */
    static String tag(String language) {
        if (language == null) {
            return null;
        }
        String name = language.toLowerCase();
        String whole = TAGS.get(name);
        int dash = name.indexOf('-');
        return whole != null || dash < 0 ? whole : TAGS.get(name.substring(0, dash));
    }
}
