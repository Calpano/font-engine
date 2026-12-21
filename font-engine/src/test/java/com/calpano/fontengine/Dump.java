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

    /** Reads a font; of a collection, the one with the number after a hash sign. */
    static Font font(String path) throws IOException {
        int hash = path.lastIndexOf('#');
        return Font.parse(Files.readAllBytes(Path.of(hash < 0 ? path : path.substring(0, hash))), hash < 0 ? 0 : Integer.parseInt(path.substring(hash + 1)));
    }

    private static void dump(String[] fields, StringBuilder b) throws IOException {
        Map<String, Double> axes = new HashMap<>();
        for (String axis : fields[2].split(",")) {
            if (!axis.isEmpty()) {
                axes.put(axis.substring(0, 4), Double.parseDouble(axis.substring(5)));
            }
        }
        Font font = font(fields[1]);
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
            if (text.length == 3) {
                Shaper shaper = font.shaper().withLanguage(text[0]).withDirection(Shaper.Direction.valueOf(text[2].replace(" VERTICAL", "")))
                        .withVertical(text[2].endsWith(" VERTICAL"));
                for (Shaper.Piece p : shaper.pieces(text[1])) {
                    b.append(p.start()).append(',').append(p.end()).append(',').append(p.level()).append(',')
                            .append(p.script() == null ? "zyyy" : p.script().tag()).append(p.upright() ? ",u;" : ",t;");
                }
                b.append('\t');
                for (PlacedGlyph g : shaper.shape(text[1]).glyphs()) {
                    glyphs.add(g.glyph() + "," + g.cluster() + "," + (int) g.advance() + "," + (int) g.dx() + "," + (int) g.dy());
                }
                b.append(String.join(" ", glyphs)).append('\n');
                continue;
            }
            if (text.length > 3) {
                for (Glyph g : run(font, text)) {
                    glyphs.add(g.id + "," + g.cluster + "," + (int) g.advance + "," + (int) g.dx + "," + (int) g.dy);
                }
                b.append(String.join(" ", glyphs)).append('\n');
                continue;
            }
            for (PlacedGlyph g : font.shaper().withLanguage(text[0]).shape(text[1]).glyphs()) {
                glyphs.add(g.glyph() + "," + g.cluster() + "," + (int) g.advance() + "," + (int) g.dx() + "," + (int) g.dy());
            }
            b.append(String.join(" ", glyphs)).append('\n');
        }
    }

    /** A text as one piece, with language, text, direction, script, and features like {@code liga=0,smcp=1}. */
    private static List<Glyph> run(Font font, String[] fields) {
        Script script = null;
        for (Script s : Script.values()) {
            script = s.tag().equals(fields[3]) ? s : script;
        }
        Map<String, Integer> features = new HashMap<>();
        for (String feature : fields[4].split(",")) {
            if (!feature.isEmpty()) {
                features.put(feature.substring(0, 4), Integer.parseInt(feature.substring(5)));
            }
        }
        ShapedRun run = new ShapedRun(font, script, fields[2].equals("ttb") ? ShapedRun.Way.DOWN
                : fields[2].equals("rtl") ? ShapedRun.Way.LEFT : ShapedRun.Way.RIGHT, fields[0], features);
        run.shape(fields[1], 0, fields[1].length());
        return run.line;
    }
}
