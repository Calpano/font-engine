package com.calpano.fontengine.check;

import com.calpano.fontengine.Axis;
import com.calpano.fontengine.Font;
import com.calpano.fontengine.woff2.Woff2;
import jsinterop.annotations.JsType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Whether a font has the characters that languages need, as JSON: the rules of {@code pipeline/qualify.py} of cloudeurope.eu,
 * which also provides the characters. Only the table {@code cmap} counts, not how the font shapes text.
 */
@JsType(namespace = "fontcheck")
public final class LanguageCheck {

    private final Map<String, int[]> languages = new LinkedHashMap<>();
    private final TreeSet<Integer> optional = new TreeSet<>();
    private final TreeSet<Integer> all = new TreeSet<>();

    private LanguageCheck() {
    }

    /**
     * @param languages one line for each: its code, a tab, and all characters it needs, optional ones included
     * @param optional  characters that a font may lack and still pass
     * @throws IllegalArgumentException if a line has no tab, or there is none
     */
    public static LanguageCheck of(String languages, String optional) throws IllegalArgumentException {
        LanguageCheck check = new LanguageCheck();
        for (String line : languages.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab < 1) {
                throw new IllegalArgumentException("a language needs a code, a tab and its characters");
            }
            int[] characters = characters(line.substring(tab + 1));
            check.languages.put(line.substring(0, tab), characters);
            for (int c : characters) {
                check.all.add(c);
            }
        }
        for (int c : characters(optional)) {
            check.optional.add(c);
        }
        return check;
    }

    /** Whether {@link #report} needs the dictionary of Brotli to read this file. */
    public static boolean needsDictionary(String file) {
        return file.startsWith("wOF2");
    }

    /** The message of what another method threw, for a page to show. */
    public static String message(Object thrown) {
        return thrown instanceof Throwable t && t.getMessage() != null ? t.getMessage() : String.valueOf(thrown);
    }

    /**
     * What the font is and lacks: {@code passes} if it lacks at most optional characters, {@code complete} if it lacks none,
     * {@code coverage} in percent of the characters of all languages, and for each language those {@code missing} and
     * {@code optional}. {@code empty} are characters that the font claims to have, but draws nothing for; they do not count as
     * missing.
     *
     * @param file       the bytes of a font, one in each {@code char}
     * @param dictionary the same for that of Brotli; may be null unless {@link #needsDictionary}
     * @throws IllegalArgumentException if the font is broken, or of another format
     */
    public String report(String file, String dictionary) throws IllegalArgumentException {
        byte[] bytes = bytes(file);
        if (needsDictionary(file) && dictionary == null) {
            throw new IllegalArgumentException("WOFF2 needs the dictionary of Brotli");
        }
        Font font = needsDictionary(file) ? Woff2.parse(bytes, bytes(dictionary)) : Font.parse(bytes);

        TreeSet<Integer> lacking = new TreeSet<>();
        List<Integer> empty = new ArrayList<>();
        for (int c : all) {
            int glyph = font.glyph(c);
            if (glyph == 0) {
                lacking.add(c);
            } else if (!isSpace(c) && !font.isColored(glyph) && font.outline(glyph).commands().isEmpty()) {
                empty.add(c);
            }
        }

        boolean passes = true;
        StringBuilder perLanguage = new StringBuilder();
        for (Map.Entry<String, int[]> language : languages.entrySet()) {
            StringBuilder missing = new StringBuilder();
            StringBuilder missingOptional = new StringBuilder();
            for (int c : language.getValue()) {
                if (lacking.contains(c)) {
                    (optional.contains(c) ? missingOptional : missing).append(Character.toChars(c));
                }
            }
            passes &= missing.length() == 0;
            perLanguage.append(perLanguage.length() == 0 ? "" : ",").append("{\"code\":").append(quoted(language.getKey()))
                    .append(",\"missing\":").append(quoted(missing.toString()))
                    .append(",\"optional\":").append(quoted(missingOptional.toString())).append('}');
        }

        StringBuilder drawnEmpty = new StringBuilder();
        for (int c : empty) {
            drawnEmpty.append(Character.toChars(c));
        }
        StringBuilder axes = new StringBuilder();
        for (Axis axis : font.axes()) {
            axes.append(axes.length() == 0 ? "" : ",").append(quoted(axis.tag()));
        }
        return "{\"family\":" + quoted(font.family()) + ",\"style\":" + quoted(style(font)) + ",\"version\":" + quoted(font.name(5))
                + ",\"license\":" + quoted(font.name(13)) + ",\"licenseUrl\":" + quoted(font.name(14))
                + ",\"weight\":" + (int) Math.round(font.weight()) + ",\"italic\":" + font.italic() + ",\"glyphs\":" + font.glyphCount()
                + ",\"axes\":[" + axes + "],\"passes\":" + passes + ",\"complete\":" + lacking.isEmpty()
                + ",\"required\":" + all.size() + ",\"lacking\":" + lacking.size() + ",\"coverage\":" + coverage(lacking.size())
                + ",\"empty\":" + quoted(drawnEmpty.toString()) + ",\"languages\":[" + perLanguage + "]}";
    }

    /** In percent, with up to two decimals; never 100 if something is lacking. */
    private String coverage(int lacking) {
        long hundredths = Math.round(10000.0 * (all.size() - lacking) / all.size());
        if (lacking > 0 && hundredths == 10000) {
            hundredths = 9999;
        }
        int whole = (int) (hundredths / 100);
        int rest = (int) (hundredths % 100);
        return rest == 0 ? "" + whole : whole + (rest < 10 ? ".0" : ".") + (rest % 10 == 0 ? rest / 10 : rest);
    }

    private static String style(Font font) {
        String typographic = font.name(17);
        return typographic == null ? font.name(2) : typographic;
    }

    /** Characters that are rightly drawn as nothing. */
    private static boolean isSpace(int c) {
        return c == 0x20 || c == 0xA0 || c == 0xAD || c >= 0x2000 && c <= 0x200F || c == 0x202F || c == 0x205F || c == 0x2060 || c == 0x3000;
    }

    private static int[] characters(String text) {
        int[] characters = new int[text.length()];
        int n = 0;
        for (int i = 0; i < text.length(); n++) {
            characters[n] = text.codePointAt(i);
            i += characters[n] > 0xFFFF ? 2 : 1;
        }
        int[] exact = new int[n];
        System.arraycopy(characters, 0, exact, 0, n);
        return exact;
    }

    private static byte[] bytes(String file) {
        byte[] bytes = new byte[file.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) file.charAt(i);
        }
        return bytes;
    }

    private static String quoted(String text) {
        if (text == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                b.append(c < 0x10 ? "\\u000" : "\\u00").append(Integer.toHexString(c));
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
