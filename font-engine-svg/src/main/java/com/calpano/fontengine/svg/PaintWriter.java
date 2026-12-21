package com.calpano.fontengine.svg;

import com.calpano.fontengine.ColorGlyph;
import com.calpano.fontengine.Paint;
import com.calpano.fontengine.Paint.Color;
import com.calpano.fontengine.Paint.ColorLine;
import com.calpano.fontengine.Paint.Extend;
import com.calpano.fontengine.Paint.Mode;
import com.calpano.fontengine.Paint.Stop;
import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.Bounds;
import com.calpano.vectorshapes.api.Path;
import com.calpano.vectorshapes.element.SvgClipPath;
import com.calpano.vectorshapes.element.SvgG;
import com.calpano.vectorshapes.element.SvgLinearGradient;
import com.calpano.vectorshapes.element.SvgMask;
import com.calpano.vectorshapes.element.SvgPath;
import com.calpano.vectorshapes.element.SvgRadialGradient;
import com.calpano.vectorshapes.trait.IGradient;
import com.calpano.vectorshapes.value.IColor;
import com.calpano.vectorshapes.value.Keywords.GradientUnits;
import com.calpano.vectorshapes.value.Keywords.SpreadMethod;
import com.calpano.vectorshapes.value.Keywords.Units;
import com.calpano.vectorshapes.value.SvgColor;

import java.util.ArrayList;
import java.util.List;

/** Draws one color glyph. Outlines are written where they end up; only gradients keep a transformation. */
final class PaintWriter {

    /** Of a wedge of a sweep gradient, in degrees, at most and at least. */
    private static final double WEDGE = 1.5;
    private static final double THINNEST = 0.25;
    /** How much wedges reach under the next one, against gaps between them. */
    private static final double OVERLAP = 0.6;

    private final SvgGlyphs.Ids ids;
    private final IColor textColor;
    /** If not null, all is drawn in this color, and only what is opaque counts: for masks. */
    private final SvgColor only;

    PaintWriter(SvgGlyphs.Ids ids, IColor textColor) {
        this(ids, textColor, null);
    }

    private PaintWriter(SvgGlyphs.Ids ids, IColor textColor, SvgColor only) {
        this.ids = ids;
        this.textColor = textColor;
        this.only = only;
    }

    void write(ColorGlyph glyph, Affine at, int unitsPerEm, SvgG to) {
        if (glyph.paint() instanceof Paint.Picture || glyph.paint() instanceof Paint.Moved m && m.paint() instanceof Paint.Picture) {
            picture(glyph.paint(), at, to);
            return;
        }
        if (glyph.paint() instanceof Paint.Document document) {
            new DocumentWriter(ids, textColor).write(document, at, unitsPerEm, to);
            return;
        }
        Bounds ink = bounds(glyph.paint(), at);
        Bounds clip = glyph.clip() == null ? null : glyph.clip().transformed(at);
        if (ink == null && clip == null) {
            return;
        }
        boolean cut = clip != null && (ink == null || ink.left() < clip.left() - 0.01 || ink.top() < clip.top() - 0.01
                || ink.right() > clip.right() + 0.01 || ink.bottom() > clip.bottom() + 0.01);
        Bounds all = clip == null ? ink : clip;
        write(glyph.paint(), at, cut ? clipped(box(all), to) : to, all);
    }

    private static void picture(Paint paint, Affine at, SvgG to) {
        Affine a = paint instanceof Paint.Moved m ? at.times(m.affine()) : at;
        Paint.Picture p = (Paint.Picture) (paint instanceof Paint.Moved m ? m.paint() : paint);
        String file = "data:" + p.type() + ";base64," + Base64.of(p.data());
        double top = p.y() + p.height();
        if (a.b() == 0 && a.c() == 0 && a.a() > 0 && a.d() < 0) {
            to.addImage(a.x(p.x(), top), a.y(p.x(), top), p.width() * a.a(), p.height() * -a.d(), file);
        } else {
            to.addImage(p.x(), -top, p.width(), p.height(), file)
                    .transform(t -> t.matrix(a.a(), a.b(), -a.c(), -a.d(), a.e(), a.f()));
        }
    }

    /** How far a paint reaches; null if there is no limit. */
    private static Bounds bounds(Paint paint, Affine at) {
        if (paint instanceof Paint.Layers p) {
            Bounds all = Bounds.EMPTY;
            for (Paint layer : p.paints()) {
                Bounds one = bounds(layer, at);
                if (one == null) {
                    return null;
                }
                all = all.union(one);
            }
            return all;
        }
        if (paint instanceof Paint.Clip p) {
            return p.outline().bounds(at, Path.Curves.EXACT, Path.Arcs.EXACT);
        }
        if (paint instanceof Paint.Moved p) {
            return bounds(p.paint(), at.times(p.affine()));
        }
        if (paint instanceof Paint.Mix p) {
            Bounds source = bounds(p.source(), at);
            Bounds backdrop = bounds(p.backdrop(), at);
            return switch (p.mode()) {
                case CLEAR -> Bounds.EMPTY;
                case SOURCE, SOURCE_OUT, BACKDROP_ATOP -> source;
                case BACKDROP, BACKDROP_OUT, SOURCE_ATOP -> backdrop;
                case SOURCE_IN, BACKDROP_IN -> source == null ? backdrop : source;
                default -> source == null || backdrop == null ? null : source.union(backdrop);
            };
        }
        return null;
    }

    private static Path box(Bounds b) {
        return new Path().moveTo(b.left(), b.top()).lineTo(b.right(), b.top()).lineTo(b.right(), b.bottom())
                .lineTo(b.left(), b.bottom()).close();
    }

    /** A new group that shows only what is inside of the outline. */
    private SvgG clipped(Path outline, SvgG to) {
        SvgClipPath clip = to.addClipPath();
        clip.id(ids.next()).clipPathUnits(Units.USER_SPACE_ON_USE);
        clip.addPath(outline);
        return to.addG().clipPath(clip);
    }

    /** @param limit nothing has to be painted outside of this */
    private void write(Paint paint, Affine at, SvgG to, Bounds limit) {
        if (paint instanceof Paint.Layers p) {
            for (Paint layer : p.paints()) {
                write(layer, at, to, limit);
            }
        } else if (paint instanceof Paint.Moved p) {
            write(p.paint(), at.times(p.affine()), to, limit);
        } else if (paint instanceof Paint.Mix p) {
            mix(p, at, to, limit);
        } else if (paint instanceof Paint.Clip p) {
            if (p.outline().commands().isEmpty()) {
                return;
            }
            Path outline = p.outline().transformed(at);
            Affine inner = at;
            Paint inside = p.paint();
            while (inside instanceof Paint.Moved m) {
                inner = inner.times(m.affine());
                inside = m.paint();
            }
            if (isFill(inside)) {
                fill(inside, inner, outline, to);
            } else {
                write(inside, inner, clipped(outline, to), limit);
            }
        } else {
            fill(paint, at, box(limit), to);
        }
    }

    private static boolean isFill(Paint paint) {
        return paint instanceof Paint.Solid || paint instanceof Paint.Linear || paint instanceof Paint.Radial
                || paint instanceof Paint.Sweep;
    }

    private void fill(Paint paint, Affine at, Path outline, SvgG to) {
        if (paint instanceof Paint.Solid p) {
            solid(to.addPath(outline), p.color());
        } else if (paint instanceof Paint.Linear p && paints(p.colors())) {
            linear(p, at, outline, to);
        } else if (paint instanceof Paint.Radial p && paints(p.colors())) {
            radial(p, at, outline, to);
        } else if (paint instanceof Paint.Sweep p && paints(p.colors())
                && (p.colors().extend() == Extend.PAD || p.start() != p.end())) {
            sweep(p, at, outline, to);
        }
    }

    /** Colors that repeat over no length at all paint nothing, as the specification says. */
    private static boolean paints(ColorLine colors) {
        List<Stop> stops = colors.stops();
        return !stops.isEmpty()
                && (colors.extend() == Extend.PAD || stops.get(0).offset() < stops.get(stops.size() - 1).offset());
    }

    private void solid(SvgPath path, Color color) {
        if (only != null) {
            path.fill(only);
        } else if (!color.ofText()) {
            path.fill(new SvgColor(color.red(), color.green(), color.blue()));
        } else {
            path.fill(textColor);
        }
        if (color.alpha() != 1) {
            path.fillOpacity(color.alpha());
        }
    }

    /** From the offsets of the font to those of SVG, which are all from 0 to 1. */
    private void stops(List<Stop> stops, double start, double length, IGradient<?> gradient) {
        for (Stop stop : stops) {
            Color c = stop.color();
            IColor color = only != null ? only : c.ofText() ? textColor : new SvgColor(c.red(), c.green(), c.blue());
            var added = gradient.addStop(Math.max(0, Math.min(1, (stop.offset() - start) / length)), color);
            if (c.alpha() != 1) {
                added.stopOpacity(c.alpha());
            }
        }
    }

    private void place(IGradient<?> gradient, Affine at, Extend extend) {
        gradient.gradientUnits(GradientUnits.USER_SPACE_ON_USE);
        gradient.gradientTransform(t -> t.matrix(at.a(), at.b(), at.c(), at.d(), at.e(), at.f()));
        if (extend != Extend.PAD) {
            gradient.spreadMethod(extend == Extend.REPEAT ? SpreadMethod.REPEAT : SpreadMethod.REFLECT);
        }
    }

    private static double first(ColorLine colors) {
        return colors.stops().get(0).offset();
    }

    /** From the first to the last stop; 1 if they are at the same place. */
    private static double length(ColorLine colors) {
        double length = colors.stops().get(colors.stops().size() - 1).offset() - first(colors);
        return length <= 0 ? 1 : length;
    }

    private void linear(Paint.Linear p, Affine at, Path outline, SvgG to) {
        double start = first(p.colors());
        double length = length(p.colors());
        double dx = p.x1() - p.x0();
        double dy = p.y1() - p.y0();
        SvgLinearGradient gradient = to.addLinearGradient();
        gradient.id(ids.next()).x1(p.x0() + start * dx).y1(p.y0() + start * dy)
                .x2(p.x0() + (start + length) * dx).y2(p.y0() + (start + length) * dy);
        place(gradient, at, p.colors().extend());
        stops(p.colors().stops(), start, length, gradient);
        to.addPath(outline).fill(gradient);
    }

    private void radial(Paint.Radial p, Affine at, Path outline, SvgG to) {
        List<Stop> stops = p.colors().stops();
        double growth = p.r1() - p.r0();
        if (growth != 0 && p.colors().extend() == Extend.PAD) {
            stops = withoutNegative(stops, -p.r0() / growth, growth > 0);
        }
        ColorLine colors = new ColorLine(p.colors().extend(), stops);
        double start = first(colors);
        double length = length(colors);
        double end = start + length;
        double r0 = Math.max(0, p.r0() + start * growth);
        double r1 = Math.max(0, p.r0() + end * growth);
        double x0 = p.x0() + start * (p.x1() - p.x0());
        double y0 = p.y0() + start * (p.y1() - p.y0());
        double x1 = p.x0() + end * (p.x1() - p.x0());
        double y1 = p.y0() + end * (p.y1() - p.y0());
        SvgRadialGradient gradient = to.addRadialGradient();
        gradient.id(ids.next());
        if (r0 > r1) {
            gradient.cx(x0).cy(y0).r(r0).fx(x1).fy(y1).fr(r1);
            List<Stop> turned = new ArrayList<>();
            for (int i = stops.size() - 1; i >= 0; i--) {
                turned.add(new Stop(-stops.get(i).offset(), stops.get(i).color()));
            }
            stops(turned, -end, length, gradient);
        } else {
            gradient.cx(x1).cy(y1).r(r1).fx(x0).fy(y0).fr(r0);
            stops(stops, start, length, gradient);
        }
        place(gradient, at, p.colors().extend());
        to.addPath(outline).fill(gradient);
    }

    /** Cuts the colors where the radius is 0, as there are no circles beyond. */
    private static List<Stop> withoutNegative(List<Stop> stops, double zero, boolean growing) {
        boolean needed = false;
        List<Stop> kept = new ArrayList<>();
        for (Stop stop : stops) {
            if (growing ? stop.offset() < zero : stop.offset() > zero) {
                needed = true;
            } else {
                kept.add(stop);
            }
        }
        if (needed) {
            kept.add(growing ? 0 : kept.size(), new Stop(zero, colorAt(new ColorLine(Extend.PAD, stops), zero)));
        }
        return kept;
    }

    /** The color at a place on the line, also before its start and after its end. */
    static Color colorAt(ColorLine line, double t) {
        List<Stop> stops = line.stops();
        double start = first(line);
        double length = stops.get(stops.size() - 1).offset() - start;
        double at = t;
        if (line.extend() != Extend.PAD && length > 0) {
            double turns = Math.floor((t - start) / length);
            at = t - turns * length;
            if (line.extend() == Extend.REFLECT && Math.abs(turns % 2) == 1) {
                at = 2 * start + length - at;
            }
        }
        if (at < start) {
            return stops.get(0).color();
        }
        for (int i = 1; i < stops.size(); i++) {
            Stop a = stops.get(i - 1);
            Stop b = stops.get(i);
            if (at < b.offset()) {
                double share = (at - a.offset()) / (b.offset() - a.offset());
                return between(a.color(), b.color(), share);
            }
        }
        return stops.get(stops.size() - 1).color();
    }

    private static Color between(Color a, Color b, double share) {
        if (a.ofText() || b.ofText()) {
            Color nearest = share < 0.5 ? a : b;
            return new Color(nearest.ofText(), nearest.red(), nearest.green(), nearest.blue(),
                    a.alpha() + (b.alpha() - a.alpha()) * share);
        }
        return new Color(false, part(a.red(), b.red(), share), part(a.green(), b.green(), share),
                part(a.blue(), b.blue(), share), a.alpha() + (b.alpha() - a.alpha()) * share);
    }

    private static int part(int a, int b, double share) {
        return (int) Math.floor(a + (b - a) * share + 0.5);
    }

    /** The same with the color of the text put in, if that is known, as wedges need colors between it and others. */
    private Paint.Sweep resolved(Paint.Sweep p) {
        if (!(textColor instanceof SvgColor text)) {
            return p;
        }
        List<Stop> stops = new ArrayList<>();
        for (Stop stop : p.colors().stops()) {
            Color c = stop.color();
            stops.add(!c.ofText() ? stop : new Stop(stop.offset(),
                    new Color(false, text.red(), text.green(), text.blue(), text.alpha() * c.alpha())));
        }
        return new Paint.Sweep(p.x(), p.y(), p.start(), p.end(), new ColorLine(p.colors().extend(), stops));
    }

    private void sweep(Paint.Sweep unresolved, Affine at, Path outline, SvgG to) {
        Paint.Sweep p = resolved(unresolved);
        double determinant = at.a() * at.d() - at.b() * at.c();
        if (determinant == 0) {
            return;
        }
        Affine back = new Affine(at.d() / determinant, -at.b() / determinant, -at.c() / determinant, at.a() / determinant,
                (at.c() * at.f() - at.d() * at.e()) / determinant, (at.b() * at.e() - at.a() * at.f()) / determinant);
        Bounds area = outline.bounds().transformed(back);
        double farX = Math.max(Math.abs(area.left() - p.x()), Math.abs(area.right() - p.x()));
        double farY = Math.max(Math.abs(area.top() - p.y()), Math.abs(area.bottom() - p.y()));
        double radius = 1.1 * Math.sqrt(farX * farX + farY * farY);
        SvgG group = clipped(outline, to);
        List<Double> edges = edges(p);
        double from = 0;
        Color color = null;
        for (int i = 0; i + 1 < edges.size(); i++) {
            double middle = (edges.get(i) + edges.get(i + 1)) / 2;
            Color next = colorAt(p.colors(), place(p, middle));
            if (color != null && !next.equals(color)) {
                wedge(p, from, edges.get(i), radius, at, color, group);
                from = edges.get(i);
            }
            color = next;
        }
        wedge(p, from, 360, radius, at, color, group);
    }

    /** Where on the line of colors an angle is. */
    private static double place(Paint.Sweep p, double angle) {
        double range = p.end() - p.start();
        return range == 0 ? angle < p.start() ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY : (angle - p.start()) / range;
    }

    /** The angles between the wedges: in even steps, and where a stop is, as the color may jump there. */
    private static List<Double> edges(Paint.Sweep p) {
        List<Double> edges = new ArrayList<>();
        double range = p.end() - p.start();
        ColorLine line = p.colors();
        double turn = Math.abs(length(line) * range);
        double wedge = line.extend() == Extend.PAD ? WEDGE : Math.max(THINNEST, Math.min(WEDGE, turn / 24));
        for (int i = 0; i * wedge <= 360; i++) {
            edges.add(i * wedge);
        }
        for (Stop stop : line.stops()) {
            double angle = p.start() + stop.offset() * range;
            edges.add(angle);
            if (line.extend() != Extend.PAD && turn > THINNEST) {
                double other = line.extend() == Extend.REFLECT ? 2 * (p.start() + first(line) * range) - angle : angle;
                double step = line.extend() == Extend.REFLECT ? 2 * turn : turn;
                for (int k = -(int) (720 / step) - 1; k * step < 720; k++) {
                    edges.add(angle + k * step);
                    edges.add(other + k * step);
                }
            }
        }
        edges.removeIf(e -> !(e >= 0 && e <= 360));
        edges.sort((a, b) -> Double.compare(a, b));
        return edges;
    }

    private void wedge(Paint.Sweep p, double from, double to, double radius, Affine at, Color color, SvgG group) {
        if (to <= from || color.alpha() == 0) {
            return;
        }
        double end = color.alpha() == 1 && to < 360 ? Math.min(360, to + Math.min(OVERLAP, (to - from) / 2)) : to;
        Path wedge = new Path().moveTo(p.x(), p.y());
        int steps = (int) Math.ceil((end - from) / 30);
        double reach = radius / Math.cos(Math.toRadians(15));
        for (int i = 0; i <= steps; i++) {
            double angle = Math.toRadians(from + (end - from) * i / steps);
            wedge.lineTo(p.x() + reach * Math.cos(angle), p.y() + reach * Math.sin(angle));
        }
        solid(group.addPath(wedge.close().transformed(at)), color);
    }

    private void mix(Paint.Mix p, Affine at, SvgG to, Bounds limit) {
        Paint source = p.source();
        Paint backdrop = p.backdrop();
        switch (p.mode()) {
            case CLEAR -> {
            }
            case SOURCE -> write(source, at, to, limit);
            case BACKDROP -> write(backdrop, at, to, limit);
            case SOURCE_OVER -> {
                write(backdrop, at, to, limit);
                write(source, at, to, limit);
            }
            case BACKDROP_OVER -> {
                write(source, at, to, limit);
                write(backdrop, at, to, limit);
            }
            case SOURCE_IN -> masked(source, backdrop, true, at, to, limit);
            case BACKDROP_IN -> masked(backdrop, source, true, at, to, limit);
            case SOURCE_OUT -> masked(source, backdrop, false, at, to, limit);
            case BACKDROP_OUT -> masked(backdrop, source, false, at, to, limit);
            case SOURCE_ATOP -> {
                write(backdrop, at, to, limit);
                masked(source, backdrop, true, at, to, limit);
            }
            case BACKDROP_ATOP -> {
                write(source, at, to, limit);
                masked(backdrop, source, true, at, to, limit);
            }
            case XOR -> {
                masked(source, backdrop, false, at, to, limit);
                masked(backdrop, source, false, at, to, limit);
            }
            default -> {
                SvgG both = to.addG().style("isolation:isolate");
                write(backdrop, at, both, limit);
                write(source, at, both.addG().style("mix-blend-mode:" + css(p.mode())), limit);
            }
        }
    }

    private static String css(Mode mode) {
        return switch (mode) {
            case PLUS -> "plus-lighter";
            case SCREEN -> "screen";
            case OVERLAY -> "overlay";
            case DARKEN -> "darken";
            case LIGHTEN -> "lighten";
            case COLOR_DODGE -> "color-dodge";
            case COLOR_BURN -> "color-burn";
            case HARD_LIGHT -> "hard-light";
            case SOFT_LIGHT -> "soft-light";
            case DIFFERENCE -> "difference";
            case EXCLUSION -> "exclusion";
            case MULTIPLY -> "multiply";
            case HUE -> "hue";
            case SATURATION -> "saturation";
            case COLOR -> "color";
            case LUMINOSITY -> "luminosity";
            default -> "normal";
        };
    }

    /** A paint where the other one is, or is not. White shows in a mask, and black hides. */
    private void masked(Paint paint, Paint by, boolean inside, Affine at, SvgG to, Bounds limit) {
        SvgMask mask = to.addMask();
        mask.id(ids.next()).maskUnits(Units.USER_SPACE_ON_USE).maskContentUnits(Units.USER_SPACE_ON_USE);
        mask.x(limit.left()).y(limit.top()).width(limit.width()).height(limit.height());
        SvgG content = mask.addG();
        if (!inside) {
            content.addPath(box(limit)).fill(SvgColor.WHITE);
        }
        new PaintWriter(ids, textColor, inside ? SvgColor.WHITE : SvgColor.BLACK).write(by, at, content, limit);
        write(paint, at, to.addG().mask(mask), limit);
    }
}
