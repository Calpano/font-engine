package com.calpano.fontengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A piece of a table to be written, with offsets to other pieces, which count from its start. {@link #pack} puts them one
 * after the other, and those with the same content only once.
 */
final class Block {

    private byte[] data = new byte[32];
    private int size;
    private final List<Link> links = new ArrayList<>();

    private record Link(int at, int width, Block target) {
    }

    int size() {
        return size;
    }

    private void room(int n) {
        if (size + n > data.length) {
            byte[] more = new byte[Math.max(2 * data.length, size + n)];
            System.arraycopy(data, 0, more, 0, size);
            data = more;
        }
    }

    Block u8(int value) {
        room(1);
        data[size++] = (byte) value;
        return this;
    }

    Block u16(int value) {
        return u8(value >> 8).u8(value);
    }

    Block u24(int value) {
        return u8(value >> 16).u16(value);
    }

    Block i32(int value) {
        return u16(value >> 16).u16(value);
    }

    /** Of {@code width} bytes, 1 to 4. */
    Block unsigned(int value, int width) {
        for (int i = width - 1; i >= 0; i--) {
            u8(value >> 8 * i);
        }
        return this;
    }

    Block tag(String tag) {
        for (int i = 0; i < 4; i++) {
            u8(tag.charAt(i));
        }
        return this;
    }

    Block copy(Bytes from) {
        room(from.length());
        from.copyTo(data, size);
        size += from.length();
        return this;
    }

    /** Only the bytes of the other one, without what it links to. */
    Block copy(Block from) {
        return copy(new Bytes(from.toBytes()));
    }

    /** The bytes of the other one and its links, which count from the start of this one then. */
    Block append(Block from) {
        for (Link link : from.links) {
            links.add(new Link(size + link.at, link.width, link.target));
        }
        return copy(from);
    }

    /** Adds zeros up to a multiple of {@code n}. */
    Block align(int n) {
        while (size % n != 0) {
            u8(0);
        }
        return this;
    }

    /** Overwrites two bytes. */
    void set16(int at, int value) {
        data[at] = (byte) (value >> 8);
        data[at + 1] = (byte) value;
    }

    void set32(int at, int value) {
        set16(at, value >> 16);
        set16(at + 2, value);
    }

    /** An offset of 2, 3 or 4 bytes, or 0 for null. Only those of 4 bytes may point far away. */
    Block link(int width, Block target) {
        if (target != null) {
            links.add(new Link(size, width, target));
        }
        return unsigned(0, width);
    }

    /** The bytes of this one, without what it links to. */
    byte[] toBytes() {
        byte[] result = new byte[size];
        System.arraycopy(data, 0, result, 0, size);
        return result;
    }

    /** This and all it links to; or null if something is too far away for its offset. */
    byte[] pack() {
        Packer packer = new Packer();
        return packer.pack(this) ? packer.out.toBytes() : null;
    }

    private static final class Packer {
        private final Block out = new Block();
        /** Where the blocks are that offsets of 4 bytes point to, by their content. */
        private final Map<String, Integer> far = new HashMap<>();
        private final Map<Block, String> keys = new HashMap<>();

        private record Reference(int from, int at, Block target) {
        }

        /** Blocks that shorter offsets hold together are written together; the others follow, level by level. */
        boolean pack(Block root) {
            List<Reference> waiting = new ArrayList<>();
            if (!together(root, waiting)) {
                return false;
            }
            for (int i = 0; i < waiting.size(); i++) {
                Reference r = waiting.get(i);
                String key = key(r.target);
                Integer place = far.get(key);
                if (place == null || place <= r.from) {
                    place = out.size;
                    far.put(key, place);
                    if (!together(r.target, waiting)) {
                        return false;
                    }
                }
                out.set32(r.at, place - r.from);
            }
            return true;
        }

        private String key(Block block) {
            String known = keys.get(block);
            if (known != null) {
                return known;
            }
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < block.size; i++) {
                b.append((char) (block.data[i] & 0xFF));
            }
            for (Link link : block.links) {
                String key = key(link.target);
                b.append((char) 0x100).append(link.at).append(':').append(key.length()).append(':').append(key);
            }
            String key = b.toString();
            keys.put(block, key);
            return key;
        }

        private boolean together(Block root, List<Reference> waiting) {
            Map<String, Block> same = new HashMap<>();
            Map<Block, Integer> pointed = new HashMap<>();
            collect(root, same, pointed);
            List<Block> order = new ArrayList<>();
            order.add(root);
            Map<Block, Integer> places = new HashMap<>();
            for (int i = 0; i < order.size(); i++) {
                Block block = order.get(i);
                places.put(block, out.size);
                out.room(block.size);
                System.arraycopy(block.data, 0, out.data, out.size, block.size);
                out.size += block.size;
                for (Link link : block.links) {
                    if (link.width < 4) {
                        Block target = same.get(key(link.target));
                        int left = pointed.get(target) - 1;
                        pointed.put(target, left);
                        if (left == 0) {
                            order.add(target);
                        }
                    }
                }
            }
            for (Block block : order) {
                int from = places.get(block);
                for (Link link : block.links) {
                    if (link.width == 4) {
                        waiting.add(new Reference(from, from + link.at, link.target));
                        continue;
                    }
                    int offset = places.get(same.get(key(link.target))) - from;
                    if (offset >= 1 << 8 * link.width) {
                        return false;
                    }
                    for (int i = 0; i < link.width; i++) {
                        out.data[from + link.at + i] = (byte) (offset >> 8 * (link.width - 1 - i));
                    }
                }
            }
            return true;
        }

        /** Finds the blocks held together, and how many links go to each. */
        private void collect(Block block, Map<String, Block> same, Map<Block, Integer> pointed) {
            same.put(key(block), block);
            for (Link link : block.links) {
                if (link.width < 4) {
                    Block target = same.get(key(link.target));
                    if (target == null) {
                        target = link.target;
                        collect(target, same, pointed);
                    }
                    Integer n = pointed.get(target);
                    pointed.put(target, n == null ? 1 : n + 1);
                }
            }
        }
    }
}
