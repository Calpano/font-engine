package com.calpano.fontengine.svg;

import com.calpano.fontengine.Paint;
import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.element.SvgElement;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.element.SvgNode;
import com.calpano.vectorshapes.read.SvgParser;
import com.calpano.vectorshapes.element.SvgRoot;
import com.calpano.vectorshapes.trait.ICoreAttributes;
import com.calpano.vectorshapes.value.IColor;
import com.calpano.vectorshapes.value.SvgColor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws a color glyph that is an SVG file. Its elements are taken over, with new ids. If it has rules of CSS, it becomes an
 * {@code image}, as these would count for the whole drawing.
 */
final class DocumentWriter {

    private final SvgGlyphs.Ids ids;
    private final IColor textColor;

    DocumentWriter(SvgGlyphs.Ids ids, IColor textColor) {
        this.ids = ids;
        this.textColor = textColor;
    }

    void write(Paint.Document document, Affine at, int unitsPerEm, SvgG to) {
        if (document.hasStyle()) {
            image(document.svg(), at, unitsPerEm, to);
            return;
        }
        SvgRoot root = SvgParser.DEFAULT.withTypedValues(false).withWhiteSpace(false).parse(document.svg());
        String svg = document.svg();
        List<String> old = idsOf(root);
        for (String id : old) {
            String free = ids.next();
            while (old.contains(free)) {
                free = ids.next();
            }
            svg = renamed(svg, id, free);
        }
        root = SvgParser.DEFAULT.withWhiteSpace(false).parse(svg);
        SvgG group = to.addG().fill(SvgColor.BLACK).transform(t -> t.matrix(at.a(), at.b(), -at.c(), -at.d(), at.e(), at.f()));
        if (textColor instanceof SvgColor color) {
            group.color(color);
        }
        for (SvgNode child : List.copyOf(root.children())) {
            group.add(child);
        }
    }

    private static List<String> idsOf(SvgRoot root) {
        List<String> found = new ArrayList<>();
        for (SvgElement<?> e : root.find(e -> true)) {
            if (e instanceof ICoreAttributes<?> c && c.id() != null && !found.contains(c.id())) {
                found.add(c.id());
            }
        }
        return found;
    }

    private static String renamed(String svg, String from, String to) {
        String s = svg;
        for (String quote : new String[]{"\"", "'"}) {
            s = s.replace("id=" + quote + from + quote, "id=" + quote + to + quote)
                    .replace(quote + "#" + from + quote, quote + "#" + to + quote)
                    .replace("(" + quote + "#" + from + quote + ")", "(#" + to + ")");
        }
        return s.replace("(#" + from + ")", "(#" + to + ")");
    }

    /** With room for two em to each side, as the file does not say how large the glyph is. */
    private void image(String document, Affine at, int unitsPerEm, SvgG to) {
        int size = 4 * unitsPerEm;
        int root = document.indexOf("<svg");
        if (root < 0) {
            throw new IllegalArgumentException("a glyph of the font is a broken SVG file");
        }
        String color = textColor instanceof SvgColor c ? " color=\"" + c.hex() + "\"" : "";
        String svg = document.substring(0, root) + "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + size + "\" height=\"" + size
                + "\" viewBox=\"" + -size / 4 + " " + -size / 2 + " " + size + " " + size + "\"" + color + "><svg"
                + (document.contains("overflow=") ? "" : " overflow=\"visible\"") + document.substring(root + 4) + "</svg>";
        to.addImage(-size / 4, -size / 2, size, size, "data:image/svg+xml;base64," + Base64.of(svg.getBytes(StandardCharsets.UTF_8)))
                .transform(t -> t.matrix(at.a(), at.b(), -at.c(), -at.d(), at.e(), at.f()));
    }
}
