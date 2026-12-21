package com.calpano.fontengine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes what the engine makes of fonts, for {@code tools/conformance/compare.py}. Each line of the job file is an output
 * file, a font, axes like {@code wght=700,wdth=80}, and the file with the texts, separated by tabs.
 */
final class Dump {

    private Dump() {
    }

    public static void main(String[] args) throws IOException {
        Files.readAllLines(Path.of(args[0])).parallelStream().forEach(job -> {
            String[] fields = job.split("\t", -1);
            StringBuilder b = new StringBuilder();
            try {
                dump(fields, b);
            } catch (IOException | RuntimeException e) {
                b.append("ERROR ").append(e).append(" at ").append(e.getStackTrace()[0]).append('\n');
            }
            try {
                Files.writeString(Path.of(fields[0]), b);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void dump(String[] fields, StringBuilder b) throws IOException {
        Map<String, Double> axes = new HashMap<>();
        for (String axis : fields[2].split(",")) {
            if (!axis.isEmpty()) {
                axes.put(axis.substring(0, 4), Double.parseDouble(axis.substring(5)));
            }
        }
        Font font = Font.parse(Files.readAllBytes(Path.of(fields[1])));
        font = axes.isEmpty() ? font : font.withAxes(axes);
        for (String line : Files.readAllLines(Path.of(fields[3]))) {
            String[] text = line.split("\t", -1);
            if (text[0].equals("OUTLINES")) {
                for (int c : text[1].codePoints().toArray()) {
                    b.append(font.outline(font.glyph(c))).append('\n');
                }
                continue;
            }
            List<String> glyphs = new ArrayList<>();
            for (PlacedGlyph g : font.shaper().withLanguage(text[0]).shape(text[1]).glyphs()) {
                glyphs.add(g.glyph() + "," + g.cluster() + "," + (int) g.advance() + "," + (int) g.dx() + "," + (int) g.dy());
            }
            b.append(String.join(" ", glyphs)).append('\n');
        }
    }
}
