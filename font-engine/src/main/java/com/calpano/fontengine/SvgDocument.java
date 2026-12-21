package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An SVG file of a font, which may have many glyphs, and the part of it that one of them needs. It is not read as XML in all
 * its details, but only for where elements start and end, and for their ids.
 */
final class SvgDocument {

    private final String text;
    private final List<Node> nodes = new ArrayList<>();
    private final Map<String, Node> byId = new HashMap<>();
    private Node root;

    /** An element: where its start tag starts and ends, and where its end tag does. */
    private static final class Node {
        final Node parent;
        final String name;
        final int start;
        int tagEnd;
        int end;

        Node(Node parent, String name, int start) {
            this.parent = parent;
            this.name = name;
            this.start = start;
        }

        boolean contains(Node other) {
            return start <= other.start && other.end <= end;
        }
    }

    SvgDocument(String text) {
        this.text = text;
        Node open = null;
        for (int at = text.indexOf('<'); at >= 0; at = text.indexOf('<', at)) {
            if (text.startsWith("<!--", at)) {
                at = after("-->", at);
            } else if (text.startsWith("<![CDATA[", at)) {
                at = after("]]>", at);
            } else if (text.startsWith("<?", at)) {
                at = after("?>", at);
            } else if (text.startsWith("<!", at)) {
                int inner = text.indexOf('[', at);
                int end = after(">", at);
                at = inner >= 0 && inner < end ? after(">", after("]", inner)) : end;
            } else if (text.startsWith("</", at)) {
                at = after(">", at);
                if (open == null) {
                    throw broken();
                }
                open.end = at;
                open = open.parent;
            } else {
                Node node = new Node(open, name(at + 1), at);
                nodes.add(node);
                root = root == null ? node : root;
                at = attributes(node);
                node.tagEnd = at;
                node.end = at;
                open = text.charAt(at - 2) == '/' ? open : node;
            }
        }
        if (root == null || open != null) {
            throw broken();
        }
    }

    private static IllegalArgumentException broken() {
        return new IllegalArgumentException("a glyph of the font is a broken SVG file");
    }

    private int after(String what, int from) {
        int at = text.indexOf(what, from);
        if (at < 0) {
            throw broken();
        }
        return at + what.length();
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n' || c == '\t' || c == '\r';
    }

    private String name(int from) {
        int at = from;
        while (at < text.length() && !isSpace(text.charAt(at)) && text.charAt(at) != '>' && text.charAt(at) != '/') {
            at++;
        }
        return text.substring(from, at);
    }

    /** Finds the id, and returns where the tag ends. */
    private int attributes(Node node) {
        int at = node.start + 1 + node.name.length();
        while (at < text.length() && text.charAt(at) != '>') {
            char c = text.charAt(at);
            if (c != '"' && c != '\'') {
                at++;
                continue;
            }
            int end = after("" + c, at + 1);
            int equals = at - 1;
            while (isSpace(text.charAt(equals))) {
                equals--;
            }
            int last = equals;
            while (last > node.start && isSpace(text.charAt(last - 1))) {
                last--;
            }
            if (text.charAt(equals) == '=' && text.startsWith("id", last - 2) && isSpace(text.charAt(last - 3))) {
                String id = text.substring(at + 1, end - 1);
                if (!byId.containsKey(id)) {
                    byId.put(id, node);
                }
            }
            at = end;
        }
        if (at >= text.length()) {
            throw broken();
        }
        return at + 1;
    }

    /** A document with only this element, those around it, and what it refers to; or null if there is no such element. */
    String only(String id) {
        Node node = byId.get(id);
        if (node == null) {
            return null;
        }
        if (node == root) {
            return text;
        }
        List<Node> needed = new ArrayList<>();
        boolean styled = false;
        for (Node n : nodes) {
            if ((n.name.equals("style") || n.name.endsWith(":style")) && !node.contains(n)) {
                needed.add(n);
                styled = true;
            }
        }
        refer(node, node, needed);
        for (int i = 0; i < needed.size(); i++) {
            refer(needed.get(i), node, needed);
        }
        StringBuilder b = new StringBuilder();
        if (text.lastIndexOf("<!ENTITY", root.start) >= 0) {
            b.append(text, 0, root.start);
        }
        b.append(text, root.start, root.tagEnd);
        String prefix = root.name.indexOf(':') < 0 ? "" : root.name.substring(0, root.name.indexOf(':') + 1);
        if (!needed.isEmpty()) {
            b.append('<').append(prefix).append("defs>");
            for (Node n : needed) {
                boolean inside = false;
                for (Node other : needed) {
                    inside |= other != n && other.contains(n);
                }
                if (!inside) {
                    b.append(text, n.start, n.end);
                }
            }
            b.append("</").append(prefix).append("defs>");
        }
        String ends = "";
        String starts = "";
        for (Node n = node.parent; n != root; n = n.parent) {
            starts = text.substring(n.start, n.tagEnd) + starts;
            ends = ends + "</" + n.name + ">";
        }
        return b.append(starts).append(text, node.start, node.end).append(ends).append("</").append(root.name).append('>').toString();
    }

    /** Adds the elements that one refers to, as {@code url(#id)} or {@code "#id"}. */
    private void refer(Node from, Node glyph, List<Node> needed) {
        for (int at = text.indexOf('#', from.start); at >= 0 && at < from.end; at = text.indexOf('#', at + 1)) {
            char before = text.charAt(at - 1);
            if (before != '(' && before != '"' && before != '\'') {
                continue;
            }
            int end = at + 1;
            while (end < from.end && ")\"'".indexOf(text.charAt(end)) < 0) {
                end++;
            }
            Node target = byId.get(text.substring(at + 1, end));
            if (target != null && !needed.contains(target) && !glyph.contains(target) && !target.contains(glyph)) {
                needed.add(target);
            }
        }
    }

    /** Whether a document has rules of CSS, which would count for all of the page it is put into. */
    static boolean hasStyle(String document) {
        return document.contains("<style") || document.contains(":style");
    }
}
