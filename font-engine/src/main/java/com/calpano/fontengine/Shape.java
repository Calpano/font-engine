package com.calpano.fontengine;

import com.calpano.vectorshapes.api.Affine;
import com.calpano.vectorshapes.api.NumberFormat;
import com.calpano.vectorshapes.api.Path;
import com.calpano.vectorshapes.api.PathCommand;
import com.calpano.vectorshapes.api.PathCommand.Type;

import java.util.Arrays;
import java.util.List;

/**
 * The outline of a glyph as plain numbers: smaller than a {@link Path}, and quick to put into one at any size. Immutable, so
 * that threads can share it.
 */
final class Shape {

    static final Shape EMPTY = new Pen().shape();

    private static final byte MOVE = 0;
    private static final byte LINE = 1;
    private static final byte QUADRATIC = 2;
    private static final byte CUBIC = 3;
    private static final byte CLOSE = 4;

    private final byte[] commands;
    /** The x and y of all points of all commands. */
    private final double[] points;

    private Shape(byte[] commands, double[] points) {
        this.commands = commands;
        this.points = points;
    }

    /** How many numbers it has. */
    int size() {
        return points.length;
    }

    /** As a path of its own. */
    Path path() {
        Path path = new Path();
        write(points, path.commands());
        return path;
    }

    /** Adds it to a path, moved by a matrix: with the same numbers as {@link Path#transformed}. */
    void addTo(Path path, Affine at) {
        double[] moved = new double[points.length];
        for (int i = 0; i < moved.length; i += 2) {
            double x = points[i];
            double y = points[i + 1];
            moved[i] = at.a() * x + at.c() * y + at.e();
            moved[i + 1] = at.b() * x + at.d() * y + at.f();
        }
        write(moved, path.commands());
    }

    private void write(double[] p, List<PathCommand> to) {
        int i = 0;
        for (byte command : commands) {
            switch (command) {
                case MOVE:
                    to.add(new PathCommand(Type.MOVE, false, List.of(p[i], p[i + 1])));
                    i += 2;
                    break;
                case LINE:
                    to.add(new PathCommand(Type.LINE, false, List.of(p[i], p[i + 1])));
                    i += 2;
                    break;
                case QUADRATIC:
                    to.add(new PathCommand(Type.QUADRATIC, false, List.of(p[i], p[i + 1], p[i + 2], p[i + 3])));
                    i += 4;
                    break;
                case CUBIC:
                    to.add(new PathCommand(Type.CUBIC, false, List.of(p[i], p[i + 1], p[i + 2], p[i + 3], p[i + 4], p[i + 5])));
                    i += 6;
                    break;
                default:
                    to.add(new PathCommand(Type.CLOSE, false, List.of()));
            }
        }
    }

    /** Draws a shape. All throw an {@link IllegalArgumentException} for numbers that a {@link Path} does not take. */
    static final class Pen {

        private byte[] commands = new byte[32];
        private double[] points = new double[128];
        private int count;
        private int size;

        void moveTo(double x, double y) {
            command(MOVE);
            point(x, y);
        }

        void lineTo(double x, double y) {
            command(LINE);
            point(x, y);
        }

        void quadraticTo(double x1, double y1, double x, double y) {
            command(QUADRATIC);
            point(x1, y1);
            point(x, y);
        }

        void cubicTo(double x1, double y1, double x2, double y2, double x, double y) {
            command(CUBIC);
            point(x1, y1);
            point(x2, y2);
            point(x, y);
        }

        void close() {
            command(CLOSE);
        }

        Shape shape() {
            return new Shape(Arrays.copyOf(commands, count), Arrays.copyOf(points, size));
        }

        private void command(byte command) {
            if (count == commands.length) {
                commands = Arrays.copyOf(commands, 2 * count);
            }
            commands[count++] = command;
        }

        private void point(double x, double y) {
            if (size == points.length) {
                points = Arrays.copyOf(points, 2 * size);
            }
            points[size++] = NumberFormat.check(x);
            points[size++] = NumberFormat.check(y);
        }
    }
}
