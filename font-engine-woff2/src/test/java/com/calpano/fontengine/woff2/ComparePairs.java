package com.calpano.fontengine.woff2;

import com.calpano.fontengine.Font;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Compares WOFF2 or WOFF files with the originals they were made of, glyph by glyph, for {@code tools/conformance/pairs.py}.
 * Each line of the list has both files, separated by a tab.
 */
final class ComparePairs {

    private ComparePairs() {
    }

    public static void main(String[] args) throws IOException {
        AtomicInteger glyphs = new AtomicInteger();
        AtomicInteger bad = new AtomicInteger();
        var pairs = Files.readAllLines(Path.of(args[0]));
        pairs.parallelStream().forEach(line -> {
            String[] pair = line.split("\t");
            String problem;
            try {
                problem = difference(read(pair[0]), read(pair[1]), glyphs);
            } catch (IOException | RuntimeException e) {
                problem = e + " at " + e.getStackTrace()[0];
            }
            if (problem != null) {
                bad.incrementAndGet();
                System.out.println(pair[0] + ": " + problem);
            }
        });
        System.out.println(pairs.size() + " files, " + glyphs + " glyphs, " + bad + " files different");
        System.exit(bad.get() == 0 ? 0 : 1);
    }

    static Font read(String file) throws IOException {
        byte[] bytes = Files.readAllBytes(Path.of(file));
        return Woff2.isWoff2(bytes) ? Woff2.parse(bytes) : Font.parse(bytes);
    }

    /** Null if there is none. */
    static String difference(Font a, Font b, AtomicInteger glyphs) {
        if (a.glyphCount() != b.glyphCount() || a.unitsPerEm() != b.unitsPerEm() || !a.axes().equals(b.axes())) {
            return "not the same font";
        }
        if (!a.axes().isEmpty()) {
            Map<String, Double> end = Map.of(a.axes().get(0).tag(), a.axes().get(0).max());
            a = a.withAxes(end);
            b = b.withAxes(end);
        }
        for (int glyph = 0; glyph < a.glyphCount(); glyph++) {
            glyphs.incrementAndGet();
            if (a.advance(glyph) != b.advance(glyph)) {
                return "other width of glyph " + glyph;
            }
            if (!a.outline(glyph).commands().equals(b.outline(glyph).commands())) {
                return "other outline of glyph " + glyph;
            }
        }
        String text = "Příliš žluťoučký kůň office Ξεσκεπάζω Щастие";
        return a.shape(text).glyphs().equals(b.shape(text).glyphs()) ? null : "other shaping";
    }
}
