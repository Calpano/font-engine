package com.calpano.fontengine.svg;

import com.calpano.fontengine.Font;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.value.SvgColor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Draws color glyphs on a grid, for {@code tools/conformance/color.py}: font, axes like {@code wght=700}, palette, file with
 * a character on each line, columns, size of a cell, file to write a group to.
 */
final class ColorSheet {

    private ColorSheet() {
    }

    public static void main(String[] args) throws IOException {
        Map<String, Double> axes = new HashMap<>();
        for (String axis : args[1].split(",")) {
            if (!axis.isEmpty()) {
                axes.put(axis.substring(0, 4), Double.parseDouble(axis.substring(5)));
            }
        }
        Font font = Font.parse(Files.readAllBytes(Path.of(args[0])));
        font = axes.isEmpty() ? font : font.withAxes(axes);
        SvgGlyphs glyphs = SvgGlyphs.DEFAULT.withTextColor(SvgColor.BLACK).withPalette(Integer.parseInt(args[2]));
        int columns = Integer.parseInt(args[4]);
        int cell = Integer.parseInt(args[5]);
        SvgG all = new SvgG();
        int i = 0;
        for (String c : Files.readAllLines(Path.of(args[3]))) {
            glyphs.add(all, font.shape(c), cell * 0.6, i % columns * cell + cell * 0.15, (i / columns + 0.7) * cell);
            i++;
        }
        Files.writeString(Path.of(args[6]), all.toString());
    }
}
