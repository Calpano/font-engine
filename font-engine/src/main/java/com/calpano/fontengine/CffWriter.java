package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the table {@code CFF} or {@code CFF2} for a part of the glyphs. Subroutines keep their numbers, as glyphs call them
 * by these; those not used any more are left empty.
 */
final class CffWriter {

    private static final int STRINGS = 391;
    private static final int CHARSET = 15;
    private static final int ENCODING = 16;
    private static final int CHAR_STRINGS = 17;
    private static final int PRIVATE = 18;
    private static final int LOCAL_SUBRS = 19;
    private static final int VARIATION_STORE = 24;
    private static final int CID = 1230;
    private static final int FD_ARRAY = 1236;
    private static final int FD_SELECT = 1237;
    private static final int FONT_NAME = 1238;

    private final Bytes in;
    private final boolean two;
    /** As {@link GlyphSet#slots}. */
    private final int[] all;
    private final Cff cff;
    private final Cff.Uses uses;
    private final List<Item> top;
    private final Bytes start;
    private final Cff.Index oldStrings;
    private final Cff.Index global;
    private final List<Integer> strings = new ArrayList<>();
    /** Where the parts are that dictionaries point to, by name; known only in the second round. */
    private final Map<String, Integer> places = new HashMap<>();

    /** An operator of a dictionary, and its operands as they are written. */
    private record Item(int operator, Bytes operands) {
    }

    CffWriter(Bytes in, Cff cff, GlyphSet glyphs) {
        this.in = in;
        this.cff = cff;
        all = glyphs.slots();
        two = in.u8(0) == 2;
        uses = cff.uses(glyphs.all());
        if (two) {
            int end = in.u8(2) + in.u16(3);
            start = null;
            oldStrings = null;
            top = items(in.part(in.u8(2), in.u16(3)));
            global = new Cff.Index(in, end, true);
        } else {
            Cff.Index names = new Cff.Index(in, in.u8(2), false);
            Cff.Index tops = new Cff.Index(in, names.end, false);
            start = in.part(in.u8(2), names.end - in.u8(2));
            top = items(tops.get(0));
            oldStrings = new Cff.Index(in, tops.end, false);
            global = new Cff.Index(in, oldStrings.end, false);
        }
    }

    private static List<Item> items(Bytes dict) {
        List<Item> items = new ArrayList<>();
        int from = 0;
        int at = 0;
        while (at < dict.length()) {
            int b = dict.u8(at++);
            if (b <= 24) {
                Bytes operands = dict.part(from, at - 1 - from);
                items.add(new Item(b == 12 ? 1200 + dict.u8(at++) : b, operands));
                from = at;
            } else if (b == 28) {
                at += 2;
            } else if (b == 29) {
                at += 4;
            } else if (b == 30) {
                int two = 0;
                while ((two & 15) != 15) {
                    two = dict.u8(at++);
                }
            } else if (b >= 247) {
                at++;
            }
        }
        return items;
    }

    /** The whole numbers among the operands. */
    private static List<Integer> numbers(Bytes in) {
        List<Integer> numbers = new ArrayList<>();
        for (int at = 0; at < in.length(); ) {
            int b = in.u8(at++);
            if (b == 28) {
                numbers.add(in.i16(at));
                at += 2;
            } else if (b == 29) {
                numbers.add(in.i32(at));
                at += 4;
            } else if (b >= 32 && b <= 246) {
                numbers.add(b - 139);
            } else if (b >= 247 && b <= 250) {
                numbers.add((b - 247) * 256 + in.u8(at++) + 108);
            } else if (b >= 251 && b <= 254) {
                numbers.add(-(b - 251) * 256 - in.u8(at++) - 108);
            } else {
                throw new IllegalArgumentException("table 'CFF ' has a broken dictionary");
            }
        }
        return numbers;
    }

    private static List<Integer> find(List<Item> items, int operator) {
        for (Item item : items) {
            if (item.operator == operator) {
                return numbers(item.operands);
            }
        }
        return List.of();
    }

    private static void operator(Block to, int operator) {
        if (operator >= 1200) {
            to.u8(12).u8(operator - 1200);
        } else {
            to.u8(operator);
        }
    }

    private void place(Block to, String name) {
        Integer place = places.get(name);
        to.u8(29).i32(place == null ? 0 : place);
    }

    private static Block index(List<Bytes> entries, boolean wide) {
        Block b = new Block().unsigned(entries.size(), wide ? 4 : 2);
        if (entries.isEmpty()) {
            return b;
        }
        int size = 1;
        for (Bytes entry : entries) {
            size += entry.length();
        }
        int width = size < 0x100 ? 1 : size < 0x10000 ? 2 : size < 0x1000000 ? 3 : 4;
        b.u8(width);
        int at = 1;
        b.unsigned(at, width);
        for (Bytes entry : entries) {
            at += entry.length();
            b.unsigned(at, width);
        }
        for (Bytes entry : entries) {
            b.copy(entry);
        }
        return b;
    }

    private Block subrs(Cff.Index index, boolean[] used) {
        List<Bytes> entries = new ArrayList<>();
        for (int i = 0; i < used.length; i++) {
            entries.add(used[i] ? index.get(i) : new Bytes(new byte[0]));
        }
        return index(entries, two);
    }

    /** The new number of a string of the font. */
    private int string(int old) {
        if (old < STRINGS) {
            return old;
        }
        int known = strings.indexOf(old);
        if (known < 0) {
            known = strings.size();
            strings.add(old);
        }
        return STRINGS + known;
    }

    private static boolean isString(int operator) {
        return operator <= 4 || operator == 1200 || operator == 1221 || operator == 1222 || operator == FONT_NAME;
    }

    private Block dict(List<Item> items, int font) {
        Block b = new Block();
        for (Item item : items) {
            switch (item.operator) {
                case 13, 14, ENCODING -> {
                    continue;
                }
                case CHARSET, CHAR_STRINGS, VARIATION_STORE, FD_ARRAY, FD_SELECT -> place(b, "" + item.operator);
                case PRIVATE -> {
                    place(b, "size" + font);
                    place(b, "private" + font);
                }
                default -> {
                    if (two || !isString(item.operator) && item.operator != CID) {
                        b.copy(item.operands);
                    } else {
                        List<Integer> numbers = numbers(item.operands);
                        for (int i = 0; i < numbers.size(); i++) {
                            b.u8(29).i32(i < 2 ? string(numbers.get(i)) : numbers.get(i));
                        }
                    }
                }
            }
            operator(b, item.operator);
        }
        return b;
    }

    byte[] write() {
        round();
        return round().toBytes();
    }

    private Block round() {
        boolean fonts = two || !find(top, FD_ARRAY).isEmpty();
        Block charset = two ? null : charset(!find(top, CID).isEmpty());
        Block out = new Block();
        Block dict = dict(top, 0);
        List<List<Item>> dicts = new ArrayList<>();
        List<Bytes> written = new ArrayList<>();
        if (fonts) {
            Cff.Index array = new Cff.Index(in, find(top, FD_ARRAY).get(0), two);
            for (int i = 0; i < array.count; i++) {
                dicts.add(items(array.get(i)));
                written.add(new Bytes(dict(dicts.get(i), i).toBytes()));
            }
        } else {
            dicts.add(top);
        }
        if (two) {
            out.u8(2).u8(0).u8(5).u16(dict.size()).copy(dict);
        } else {
            List<Bytes> names = new ArrayList<>();
            for (int string : strings) {
                names.add(oldStrings.get(string - STRINGS));
            }
            out.u8(1).u8(0).u8(4).u8(4).copy(start).copy(index(List.of(new Bytes(dict.toBytes())), false)).copy(index(names, false));
        }
        out.copy(subrs(global, uses.global));
        if (charset != null) {
            start(out, "" + CHARSET);
            out.copy(charset);
        }
        if (!find(top, VARIATION_STORE).isEmpty()) {
            StoreWriter store = new StoreWriter(in.from(find(top, VARIATION_STORE).get(0) + 2));
            store.useAll();
            byte[] bytes = store.block().pack();
            start(out, "" + VARIATION_STORE);
            out.u16(Math.min(0xFFFF, bytes.length)).copy(new Bytes(bytes));
        }
        if (fonts) {
            start(out, "" + FD_SELECT);
            select(out);
        }
        start(out, "" + CHAR_STRINGS);
        List<Bytes> programs = new ArrayList<>();
        Cff.Index old = new Cff.Index(in, find(top, CHAR_STRINGS).get(0), two);
        for (int glyph : all) {
            programs.add(glyph < 0 ? new Bytes(two ? new byte[0] : new byte[]{14}) : old.get(glyph));
        }
        out.copy(index(programs, two));
        if (fonts) {
            start(out, "" + FD_ARRAY);
            out.copy(index(written, two));
        }
        for (int i = 0; i < dicts.size(); i++) {
            writePrivate(find(dicts.get(i), PRIVATE), i, out);
        }
        return out;
    }

    private void start(Block out, String name) {
        places.put(name, out.size());
    }

    private void writePrivate(List<Integer> range, int font, Block out) {
        if (range.size() < 2) {
            return;
        }
        Block b = new Block();
        boolean subrs = false;
        for (Item item : items(in.part(range.get(1), range.get(0)))) {
            if (item.operator != LOCAL_SUBRS) {
                operator(b.copy(item.operands), item.operator);
            } else {
                subrs = true;
            }
        }
        if (subrs) {
            b.u8(29).i32(b.size() + 5).u8(LOCAL_SUBRS);
        }
        start(out, "private" + font);
        places.put("size" + font, b.size());
        out.copy(b);
        if (subrs) {
            int offset = range.get(1) + find(items(in.part(range.get(1), range.get(0))), LOCAL_SUBRS).get(0);
            out.copy(subrs(new Cff.Index(in, offset, two), uses.local[font]));
        }
    }

    /** Which font dictionary each glyph uses, as ranges. */
    private void select(Block out) {
        List<int[]> ranges = new ArrayList<>();
        for (int i = 0; i < all.length; i++) {
            int font = cff.fontOf(Math.max(0, all[i]));
            if (ranges.isEmpty() || ranges.get(ranges.size() - 1)[1] != font) {
                ranges.add(new int[]{i, font});
            }
        }
        out.u8(3).u16(ranges.size());
        for (int[] range : ranges) {
            out.u16(range[0]).u8(range[1]);
        }
        out.u16(all.length);
    }

    /** The names of the glyphs, or their numbers in a collection of characters. */
    private Block charset(boolean numbered) {
        List<Integer> place = find(top, CHARSET);
        int at = place.isEmpty() ? 0 : place.get(0);
        Block b = new Block().u8(0);
        for (int i = 0; i < all.length; i++) {
            int glyph = all[i] < 0 ? i : all[i];
            if (glyph != 0) {
                int name = at <= 2 ? glyph : name(in.from(at), glyph);
                b.u16(numbered ? name : string(name));
            }
        }
        return b;
    }

    private static int name(Bytes charset, int glyph) {
        int format = charset.u8(0);
        if (format == 0) {
            return charset.u16(2 * glyph - 1);
        }
        int first = 1;
        int at = 1;
        while (true) {
            int left = format == 1 ? charset.u8(at + 2) : charset.u16(at + 2);
            if (glyph <= first + left) {
                return charset.u16(at) + glyph - first;
            }
            first += left + 1;
            at += format == 1 ? 3 : 4;
        }
    }
}
