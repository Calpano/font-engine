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

    private final Font font;
    private final String language;
    private final Direction direction;
    private final boolean vertical;
    private final Map<String, Integer> features;

    /** How a line of text runs as a whole; within it, each script has its own direction. */
    public enum Direction {
        /** By the first letter of the text. */
        BY_TEXT, LEFT_TO_RIGHT, RIGHT_TO_LEFT
    }

    Shaper(Font font, String language, Direction direction, boolean vertical, Map<String, Integer> features) {
        this.font = font;
        this.language = language;
        this.direction = direction;
        this.vertical = vertical;
        this.features = features;
    }

    /** Those that are applied unless they are set to 0. */
    static Set<String> usualFeatures() {
        Set<String> tags = new HashSet<>();
        for (String list : new String[]{ShapedRun.USUAL, ArabicShaper.FEATURES, HangulShaper.FEATURES, IndicShaper.FEATURES,
                KhmerShaper.FEATURES, MyanmarShaper.FEATURES, UniversalShaper.FEATURES}) {
            for (String tag : list.split(" ")) {
                tags.add(tag);
            }
        }
        return tags;
    }

    /** Which way the line as a whole goes: this counts where text of both directions is mixed. */
    public Shaper withDirection(Direction direction) {
        return new Shaper(font, language, direction, vertical, features);
    }

    /**
     * Whether the line goes from top to bottom, as Chinese, Japanese and Korean can: their characters stand upright, in the
     * shapes that the font has for that, and those of most other scripts are turned to the right, by Unicode's UAX #50.
     */
    public Shaper withVertical(boolean vertical) {
        return new Shaper(font, language, direction, vertical, features);
    }

    /** For letters that differ by language, such as those of Bulgarian: as in HTML, like {@code bg}; null for none. */
    public Shaper withLanguage(String language) {
        return new Shaper(font, language, direction, vertical, features);
    }

    /** Sets a feature of the font by its tag, like {@code smcp} for small capitals: 0 is off, 1 on; some know more. */
    public Shaper withFeature(String tag, int value) {
        Map<String, Integer> more = new HashMap<>(features);
        more.put(tag, value);
        return new Shaper(font, language, direction, vertical, more);
    }

    /**
     * One line of text: line breaks are not interpreted. The glyphs are in the order in which they are seen, from left to
     * right, also those of Arabic and Hebrew, or from top to bottom. Where the script changes, the rules of the next one start.
     */
    public GlyphRun shape(String text) {
        List<String> languages = Languages.tags(language);
        List<int[]> order = new ArrayList<>();
        List<ShapedRun> lines = new ArrayList<>();
        for (Piece piece : pieces(text)) {
            boolean leftwards = (piece.level & 1) == 1;
            ShapedRun run = new ShapedRun(font, piece.script,
                    piece.upright ? ShapedRun.Way.DOWN : leftwards ? ShapedRun.Way.LEFT : ShapedRun.Way.RIGHT, languages, features);
            run.shape(text, piece.start, piece.end);
            if (piece.upright && leftwards) {
                Vertical.reverse(run.line);
            }
            order.add(new int[]{piece.level, lines.size()});
            lines.add(run);
        }
        double middle = (font.ascent() + font.descent()) / 2;
        List<PlacedGlyph> result = new ArrayList<>();
        for (int[] next : Bidi.ordered(order)) {
            boolean upright = lines.get(next[1]).down;
            for (Glyph g : lines.get(next[1]).line) {
                result.add(upright ? new PlacedGlyph(g.id, g.cluster, -g.advance, g.dx, g.dy, false)
                        : vertical ? new PlacedGlyph(g.id, g.cluster, g.advance, g.dy - middle, -g.dx, true)
                        : new PlacedGlyph(g.id, g.cluster, g.advance, g.dx, g.dy, false));
            }
        }
        return new GlyphRun(font, text, vertical, result);
    }

    /**
     * A part of a text in one script and one direction, up to before {@code end}; odd levels go from right to left.
     *
     * @param upright whether its glyphs stand in a vertical line; in one, others are turned
     */
    record Piece(int start, int end, int level, Script script, boolean upright) {
    }

    /** The parts in the order of the text. */
    List<Piece> pieces(String text) {
        int[] levels = Bidi.levels(text, direction == Direction.BY_TEXT ? -1 : direction == Direction.LEFT_TO_RIGHT ? 0 : 1);
        Script[] scripts = scripts(text);
        boolean[] upright = vertical ? Vertical.upright(font, text, scripts, Languages.tags(language)) : new boolean[text.length()];
        List<Piece> pieces = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= text.length(); i++) {
            boolean same = i < text.length() && levels[i] == levels[start] && upright[i] == upright[start]
                    && (scripts[i] == scripts[start]
                    || scripts[i] != null && scripts[start] != null && scripts[i].tag().equals(scripts[start].tag()));
            if (!same) {
                pieces.add(new Piece(start, i, levels[start], scripts[start], upright[start]));
                start = i;
            }
        }
        return pieces;
    }

    /**
     * For each {@code char}, its script. What goes with any, such as spaces, has the one before, or at the start the one
     * after; brackets have the same as the ones they belong to.
     */
    private static Script[] scripts(String text) {
        Script[] scripts = new Script[text.length()];
        List<int[]> open = new ArrayList<>();
        Script last = null;
        for (int i = 0; i < scripts.length; ) {
            int c = text.codePointAt(i);
            int end = i + Character.charCount(c);
            Script own = Unicode.script(c);
            int bracket = own == null ? Bidi.bracket(c) : 0;
            for (int k = open.size() - 1; k >= 0 && bracket < 0; k--) {
                if (open.get(k)[0] == -bracket) {
                    own = scripts[open.get(k)[1]];
                    while (open.size() > k) {
                        open.remove(open.size() - 1);
                    }
                    break;
                }
            }
            if (own != null) {
                for (int k = i - 1; last == null && k >= 0; k--) {
                    scripts[k] = own;
                }
                last = own;
            }
            for (; i < end; i++) {
                scripts[i] = last;
            }
            if (bracket > 0) {
                open.add(new int[]{bracket, end - 1});
            }
        }
        return scripts;
    }
}
