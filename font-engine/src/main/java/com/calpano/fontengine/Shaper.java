package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Makes glyphs of text: finds the glyph of each character, then lets the font replace and move them. Immutable.
 * It follows HarfBuzz, so that the result is that of most browsers.
 * Follows the algorithms of HarfBuzz closely; its license is in {@code licenses/harfbuzz.txt}, see {@code CREDITS.txt}.
 */
public final class Shaper {

    private static final String[] ALWAYS = {"abvm", "blwm", "calt", "ccmp", "clig", "curs", "dist", "kern", "liga", "locl",
            "ltra", "ltrm", "mark", "mkmk", "rclt", "rlig"};

    private final Font font;
    private final String language;
    private final Map<String, Integer> features;

    Shaper(Font font, String language, Map<String, Integer> features) {
        this.font = font;
        this.language = language;
        this.features = features;
    }

    /** Those that are applied unless they are set to 0, and that of variable fonts. */
    static Set<String> usualFeatures() {
        Set<String> tags = new HashSet<>();
        tags.add("rvrn");
        for (String tag : ALWAYS) {
            tags.add(tag);
        }
        return tags;
    }

    /** For letters that differ by language, such as those of Bulgarian: as in HTML, like {@code bg}; null for none. */
    public Shaper withLanguage(String language) {
        return new Shaper(font, language, features);
    }

    /** Sets a feature of the font by its tag, like {@code smcp} for small capitals: 0 is off, 1 on; some know more. */
    public Shaper withFeature(String tag, int value) {
        Map<String, Integer> more = new HashMap<>(features);
        more.put(tag, value);
        return new Shaper(font, language, more);
    }

    /** One line of text: line breaks are not interpreted. Where the script changes, the rules of the next one start. */
    public GlyphRun shape(String text) {
        List<PlacedGlyph> result = new ArrayList<>();
        int start = 0;
        Script script = null;
        for (int i = 0; i < text.length(); i += Character.charCount(text.codePointAt(i))) {
            Script next = Unicode.script(text.codePointAt(i));
            if (next != null && script != null && next != script) {
                shape(text, start, i, script, result);
                start = i;
            }
            script = next == null ? script : next;
        }
        shape(text, start, text.length(), script, result);
        return new GlyphRun(font, text, result);
    }

    private void shape(String text, int start, int end, Script script, List<PlacedGlyph> result) {
        List<Glyph> line = characters(text, start, end);
        for (Glyph g : line) {
            boolean mark = Unicode.isNonspacing(g.character) && !Unicode.isIgnorable(g.character);
            font.gdef().classify(g, mark ? Glyph.MARK : Glyph.BASE);
        }
        String system = Languages.tag(language);
        Map<String, Integer> settings = new HashMap<>();
        for (String tag : ALWAYS) {
            settings.put(tag, 1);
        }
        settings.putAll(features);
        Layout gsub = font.gsub();
        if (gsub != null) {
            Gsub rules = new Gsub(gsub, font.gdef());
            List<Layout.Feature> chosen = gsub.features(script, system);
            List<Layout.Feature> early = new ArrayList<>();
            List<Layout.Feature> late = new ArrayList<>();
            for (Layout.Feature f : chosen) {
                (f.tag().equals("rvrn") ? early : late).add(f);
            }
            rules.run(line, gsub.values(early, Map.of("rvrn", 1)));
            rules.run(line, gsub.values(late, settings));
        }
        position(line, script, system, settings);
        for (Glyph g : line) {
            result.add(new PlacedGlyph(g.id, g.cluster, g.advance, g.dx, g.dy));
        }
    }

    private void position(List<Glyph> line, Script script, String system, Map<String, Integer> settings) {
        for (Glyph g : line) {
            g.advance = font.advance(g.id);
        }
        Layout gpos = font.gpos();
        boolean kerned = false;
        if (gpos != null) {
            List<Layout.Feature> chosen = gpos.features(script, system);
            for (Layout.Feature f : chosen) {
                kerned |= f.tag().equals("kern");
            }
            new Gpos(gpos, font.gdef()).run(line, gpos.values(chosen, settings));
        }
        if (!kerned && font.kern() != null && settings.get("kern") != 0) {
            Kern.apply(font.kern(), line);
        }
        int space = font.glyph(' ');
        for (Glyph g : line) {
            if (g.isMark()) {
                g.dx -= gpos == null ? g.advance : 0;
                g.advance = 0;
            }
            if (g.isIgnorable()) {
                g.advance = 0;
                g.dx = 0;
            }
        }
        for (int i = 0; i < line.size(); i++) {
            settle(line, i);
        }
        if (gpos == null) {
            MarkFallback.apply(font, line);
        }
        for (int i = line.size() - 1; i >= 0; i--) {
            if (line.get(i).isIgnorable()) {
                if (space != 0) {
                    line.get(i).id = space;
                } else {
                    line.remove(i);
                }
            }
        }
    }

    /** Moves a glyph with the one it hangs on, once that is in its place. */
    private static void settle(List<Glyph> line, int i) {
        Glyph g = line.get(i);
        if (g.parent == 0) {
            return;
        }
        int p = i + g.parent;
        g.parent = 0;
        settle(line, p);
        Glyph parent = line.get(p);
        g.dy += parent.dy;
        if (g.cursive) {
            return;
        }
        g.dx += parent.dx;
        for (int k = p; k < i; k++) {
            g.dx -= line.get(k).advance;
        }
    }

    /**
     * The glyphs of the characters. Letters with their marks are composed as far as the font has a glyph for that, and
     * taken apart where it has not.
     */
    private List<Glyph> characters(String text, int start, int end) {
        List<Glyph> all = new ArrayList<>();
        for (int i = start; i < end; ) {
            int c = text.codePointAt(i);
            boolean mark = Unicode.isMark(c) && !all.isEmpty();
            all.add(new Glyph(c, mark || c == 0x200D && !all.isEmpty() ? all.get(all.size() - 1).cluster : i));
            i += Character.charCount(c);
        }
        List<Glyph> line = new ArrayList<>();
        for (int i = 0; i < all.size(); ) {
            int next = i + 1;
            while (next < all.size() && Unicode.isMark(all.get(next).character)) {
                next++;
            }
            if (next == i + 1) {
                simple(all.get(i), line);
            } else {
                line.addAll(marked(all.subList(i, next)));
            }
            i = next;
        }
        return line;
    }

    private void simple(Glyph g, List<Glyph> line) {
        g.id = font.glyph(g.character);
        if (g.id != 0 || !takeApart(g.character, g.cluster, line)) {
            g.id = g.id != 0 ? g.id : substitute(g.character);
            line.add(g);
        }
    }

    /** For characters that look like others. */
    private int substitute(int c) {
        return c == 0xA0 ? font.glyph(' ') : c == 0x2011 ? font.glyph(0x2010) : 0;
    }

    /** Adds the parts of a character if the font has glyphs for them all, taken apart as far as possible. */
    private boolean takeApart(int c, int cluster, List<Glyph> line) {
        int[] parts = Unicode.decomposed(c);
        if (parts == null || parts[2] != 0 && font.glyph(parts[2]) == 0) {
            return false;
        }
        if (!takeApart(parts[1], cluster, line)) {
            if (font.glyph(parts[1]) == 0) {
                return false;
            }
            add(parts[1], cluster, line);
        }
        if (parts[2] != 0) {
            add(parts[2], cluster, line);
        }
        return true;
    }

    private void add(int c, int cluster, List<Glyph> line) {
        Glyph g = new Glyph(c, cluster);
        g.id = font.glyph(c);
        line.add(g);
    }

    private List<Glyph> marked(List<Glyph> letter) {
        List<Glyph> parts = new ArrayList<>();
        for (int i = 0; i < letter.size(); i++) {
            Glyph g = letter.get(i);
            int selected = i + 1 < letter.size() && Unicode.isVariationSelector(letter.get(i + 1).character)
                    ? font.glyph(g.character, letter.get(i + 1).character) : 0;
            if (selected != 0) {
                g.id = selected;
                parts.add(g);
                i++;
            } else if (!takeApart(g.character, g.cluster, parts)) {
                g.id = font.glyph(g.character);
                g.id = g.id != 0 ? g.id : substitute(g.character);
                parts.add(g);
            }
        }
        for (int i = 1; i < parts.size(); i++) {
            Glyph g = parts.get(i);
            int order = Unicode.combiningClass(g.character);
            int k = i;
            while (order != 0 && k > 0 && Unicode.combiningClass(parts.get(k - 1).character) > order) {
                parts.set(k, parts.get(k - 1));
                k--;
            }
            parts.set(k, g);
        }
        List<Glyph> result = new ArrayList<>();
        int starter = 0;
        for (Glyph g : parts) {
            int order = Unicode.combiningClass(g.character);
            if (!result.isEmpty() && Unicode.isMark(g.character) && (starter == result.size() - 1
                    || Unicode.combiningClass(result.get(result.size() - 1).character) < order)) {
                Glyph base = result.get(starter);
                int composed = Unicode.composed(base.character, g.character);
                int id = composed == 0 ? 0 : font.glyph(composed);
                if (id != 0) {
                    base.character = composed;
                    base.id = id;
                    continue;
                }
            }
            result.add(g);
            if (order == 0) {
                starter = result.size() - 1;
            }
        }
        return result;
    }
}
