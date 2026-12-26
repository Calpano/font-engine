package com.calpano.fontengine.bench;

import com.calpano.fontengine.Font;
import com.calpano.fontengine.GlyphRun;
import com.calpano.fontengine.PlacedGlyph;
import com.calpano.fontengine.Shaper;
import com.calpano.fontengine.woff2.Woff2;
import jsinterop.annotations.JsType;

import java.util.Map;

/** What is measured: the same work on the JVM and in JavaScript. */
@JsType(namespace = "fontbench")
public final class Workload {

    private static final String LATIN = "The quick brown fox jumps over the lazy dog; AVATAR, Te. To office affinity: 1234 (first) flow. "
            + "Zwölf Boxkämpfer jagen Viktor quer über den großen Sylter Deich.";
    private static final String CODE = "if (a != b && c >= 0) { return x -> x === y ? www : /* ... */ 0xFF; } // <= => ++ :: |> done";
    private static final String ARABIC = "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0645 "
            + "\u0628\u0650\u0633\u0652\u0645\u0650 \u0671\u0644\u0644\u064e\u0651\u0647\u0650 \u0644\u0627 \u0635";
    private static final String DEVANAGARI = "\u0939\u093f\u0928\u094d\u0926\u0940 \u0915\u094d\u0937\u0924\u094d\u0930\u093f\u092f "
            + "\u0930\u094d\u0915\u093f \u0936\u094d\u0930\u0940\u092e\u093e\u0928\u094d \u0938\u094d\u0924\u094d\u0930\u0940";

    private static final String SANS = "font-engine-j2cl/src/demo/fonts/OpenSans-wdth-wght.ttf";
    private static final String SERIF = "font-engine-j2cl/src/demo/fonts/Alegreya-wght.woff";
    private static final String MONO = "font-engine-j2cl/src/demo/fonts/JetBrainsMono-wght.woff2";
    private static final String ROUND = "font-engine-j2cl/src/demo/fonts/OpenRunde-Regular.otf";
    private static final String TESTS = "font-engine/src/test/resources/fonts/";

    /** Name, font, weight or 0, what is done, and with which text. The first is no work of the engine: it shows how steady the machine is. */
    private static final String[][] CASES = {
            {"control", SANS, "0", "control", LATIN},
            {"sans line", SANS, "0", "line", LATIN},
            {"sans words", SANS, "0", "words", LATIN},
            {"sans first", SANS, "0", "first", "Hello"},
            {"sans path", SANS, "0", "path", LATIN},
            {"sans bold line", SANS, "650", "line", LATIN},
            {"sans bold path", SANS, "650", "path", LATIN},
            {"serif line", SERIF, "0", "line", LATIN},
            {"code line", MONO, "0", "line", CODE},
            {"cff line", ROUND, "0", "line", LATIN},
            {"cff path", ROUND, "0", "path", LATIN},
            {"cff2 bold path", TESTS + "postscript-variable.otf", "650", "path", "AVATAR fi ffi To, Te. mount kissen starker formen"},
            {"arabic line", TESTS + "arabic.ttf", "0", "line", ARABIC},
            {"devanagari line", TESTS + "devanagari.ttf", "0", "line", DEVANAGARI},
            {"devanagari words", TESTS + "devanagari.ttf", "0", "words", DEVANAGARI},
            {"devanagari first", TESTS + "devanagari.ttf", "0", "first", "\u0939\u093f\u0928\u094d\u0926\u0940"},
    };

    private final byte[] file;
    private final Shaper shaper;
    private final GlyphRun run;
    private final String work;
    private final String text;
    private final String[] words;

    private Workload(byte[] file, String[] fields) {
        this.file = file;
        Font font = Woff2.isWoff2(file) ? Woff2.parse(file) : Font.parse(file);
        double weight = Double.parseDouble(fields[2]);
        shaper = (weight == 0 ? font : font.withAxes(Map.of("wght", weight))).shaper().withLanguage("en");
        work = fields[3];
        text = fields[4];
        words = text.split(" ");
        run = shaper.shape(text);
    }

    /** One line for each case: its name, a tab, and the path of its font. */
    public static String cases() {
        StringBuilder b = new StringBuilder();
        for (String[] fields : CASES) {
            b.append(b.length() == 0 ? "" : "\n").append(fields[0]).append('\t').append(fields[1]);
        }
        return b.toString();
    }

    /** @param file the bytes of the font, one in each {@code char} */
    public static Workload open(String name, String file) throws IllegalArgumentException {
        byte[] bytes = new byte[file.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) file.charAt(i);
        }
        for (String[] fields : CASES) {
            if (fields[0].equals(name)) {
                return new Workload(bytes, fields);
            }
        }
        throw new IllegalArgumentException("no case " + name);
    }

    /** Does the work so many times. The result depends on all of it, so that no compiler can leave it out, and is the same everywhere. */
    public int run(int times) {
        int sum = 0;
        for (int i = 0; i < times; i++) {
            sum = 31 * sum + once();
        }
        return sum;
    }

    private int once() {
        switch (work) {
            case "line":
                return sum(shaper.shape(text));
            case "words":
                int all = 0;
                for (String word : words) {
                    all = 31 * all + sum(shaper.shape(word));
                }
                return all;
            case "first":
                return sum(Font.parse(file).shape(text));
            case "path":
                return run.path(16).commands().size();
            default:
                int x = 1;
                for (int i = 0; i < 20000; i++) {
                    x = x * 48271 + file[i];
                    x ^= x >>> 15;
                }
                return x;
        }
    }

    private static int sum(GlyphRun run) {
        int sum = 0;
        for (PlacedGlyph g : run.glyphs()) {
            sum = 31 * sum + g.glyph() + (int) g.advance() + (int) g.dx();
        }
        return sum;
    }
}
