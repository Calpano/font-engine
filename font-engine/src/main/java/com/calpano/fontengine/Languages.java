package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenType's own names for languages, by ISO 639-1, and for some by ISO 639-3.
 * The list is that of HarfBuzz; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
final class Languages {

    private static final Map<String, String[]> TAGS = new HashMap<>();

    static {
        String all = "aa AFR,ab ABK,af AFK,ak AKA,am AMH,an ARG,ar ARA,as ASM,av AVR,ay AYM,az AZE,ba BSH,be BEL,bg BGR,"
                + "bi BIS CPP,bm BMB,bn BEN,bo TIB,br BRE,bs BOS,ca CAT,ce CHE,ch CHA,ckb KUR,cmn ZHS,co COS,cr CRE,cs CSY,"
                + "cu CSL,cv CHU,cy WEL,da DAN,de DEU,dv DIV DHV,dz DZN,ee EWE,el ELL,en ENG,eo NTO,es ESP,et ETI,eu EUQ,"
                + "fa FAR,ff FUL,fi FIN,fil PIL,fj FJI,fo FOS,fr FRA,fy FRI,ga IRI IRT,gd GAE,gl GAL,gn GUA,gu GUJ,gv MNX,"
                + "ha HAU,he IWR,hi HIN,ho HMO CPP,hr HRV,ht HAI CPP,hu HUN,hy HYE0 HYE,hz HER,ia INA,id IND MLY,ie ILE,"
                + "ig IBO,ii YIM,ik IPK,in IND MLY,io IDO,is ISL,it ITA,iu INU INUK,iw IWR,ja JAN,ji JII,jv JAV,jw JAV,"
                + "ka KAT,kg KON0,ki KIK,kj KUA,kk KAZ,kl GRN,km KHM,kn KAN,ko KOR KOH,kr KNR,ks KSH,ku KUR,kv KOM,kw COR,"
                + "ky KIR,la LAT,lb LTZ,lg LUG,li LIM,ln LIN,lo LAO,lt LTH,lu LUB,lv LVI,mg MLG,mh MAH,mi MRI,mk MKD,"
                + "ml MAL MLR,mn MNG,mo MOL ROM,mr MAR,ms MLY,mt MTS,my BRM,na NAU,nb NOR,nd NDB,ne NEP,ng NDG,nl NLD,nn NYN,"
                + "no NOR,nr NDB,nv NAV ATH,ny CHI,oc OCI,oj OJB,om ORO,or ORI,os OSS,pa PAN,pi PAL,pl PLK,ps PAS,pt PTG,"
                + "qu QUZ,rm RMS,rn RUN,ro ROM,ru RUS,rw RUA,sa SAN,sc SRD,sd SND,se NSM,sg SGO,sh BOS HRV SRB,si SNH,sk SKY,"
                + "sl SLV,sm SMO,sn SNA0,so SML,sq SQI,sr SRB,ss SWZ,st SOT,su SUN,sv SVE,sw SWK,ta TAM,te TEL,tg TAJ,th THA,"
                + "ti TGY,tk TKM,tl TGL,tn TNA,to TGN,tr TRK,ts TSG,tt TAT,tw TWI AKA,ty THT,ug UYG,uk UKR,ur URD,uz UZB,"
                + "ve VEN,vi VIT,vo VOL,wa WLN,wo WLF,xh XHS,yi JII,yo YBA,yue ZHH,za ZHA,zh ZHS,zu ZUL";
        for (String entry : all.split(",")) {
            int space = entry.indexOf(' ');
            TAGS.put(entry.substring(0, space), entry.substring(space + 1).split(" "));
        }
    }

    private Languages() {
    }

    /** @param language such as {@code nl} or {@code de-AT}; null gives none. The best is the first. */
    static List<String> tags(String language) {
        List<String> tags = new ArrayList<>();
        if (language == null || language.isEmpty()) {
            return tags;
        }
        String name = language.toLowerCase();
        int dash = name.indexOf('-');
        String first = dash < 0 ? name : name.substring(0, dash);
        String rest = dash < 0 ? "-" : name.substring(dash) + "-";
        if (first.equals("zh") || first.equals("yue") || first.equals("cmn")) {
            chinese(first, rest, tags);
        } else if (first.equals("ro") && rest.contains("-md-") || first.equals("mo")) {
            add(tags, "MOL", "ROM");
        } else if (TAGS.containsKey(first)) {
            add(tags, TAGS.get(first));
        } else if (first.length() == 3) {
            add(tags, first.toUpperCase());
        }
        return tags;
    }

    /** What counts is how it is written: in simplified or in traditional characters, and these differ by place. */
    private static void chinese(String first, String rest, List<String> tags) {
        boolean simplified = rest.contains("-hans-");
        if (!simplified && rest.contains("-mo-")) {
            add(tags, "ZHTM", "ZHH");
        } else if (!simplified && (rest.contains("-hk-") || first.equals("yue"))) {
            add(tags, "ZHH");
        } else if (!simplified && (rest.contains("-hant-") || rest.contains("-tw-"))) {
            add(tags, "ZHT");
        } else {
            add(tags, "ZHS");
        }
    }

    private static void add(List<String> tags, String... more) {
        for (String tag : more) {
            tags.add((tag + " ").substring(0, 4));
        }
    }
}
