package com.calpano.fontengine.woff2;

/**
 * Decompresses Brotli (RFC 7932).
 * Prefix codes are stored and decoded as in Mark Adler's puff, altered; see {@code CREDITS.txt}.
 */
final class Brotli {

    private static final int[] LENGTH_ORDER = {1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15};
    private static final int[] LENGTH_BITS = {2, 2, 2, 3, 2, 2, 2, 4, 2, 2, 2, 3, 2, 2, 2, 4};
    private static final int[] LENGTH_VALUES = {0, 4, 3, 2, 0, 4, 3, 1, 0, 4, 3, 2, 0, 4, 3, 5};
    private static final int[] INSERT_CELLS = {0, 0, 0, 0, 8, 8, 0, 16, 8, 16, 16};
    private static final int[] COPY_CELLS = {0, 8, 0, 8, 0, 8, 16, 0, 16, 8, 16};
    private static final int[] INSERT_BITS = {0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 12, 14, 24};
    private static final int[] COPY_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 24};
    private static final int[] COUNT_BITS = {2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 7, 8, 9, 10, 11, 12, 13, 24};
    private static final int[] INSERT_BASE = bases(0, INSERT_BITS);
    private static final int[] COPY_BASE = bases(2, COPY_BITS);
    private static final int[] COUNT_BASE = bases(1, COUNT_BITS);
    /** For the last distances: which one, and what is added to it. */
    private static final int[] RECENT = {0, 1, 2, 3, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1};
    private static final int[] RECENT_PLUS = {0, 0, 0, 0, -1, 1, -2, 2, -3, 3, -1, 1, -2, 2, -3, 3};
    /** By the length of a word, how many bits the number of such words has. */
    private static final int[] WORD_BITS = {0, 0, 0, 0, 10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6, 6, 5, 5};
    private static final int LITERALS = 0;
    private static final int COMMANDS = 1;
    private static final int DISTANCES = 2;

    private final byte[] in;
    private final int end;
    private int at;
    private int held;
    private int heldBits;
    private final byte[] words;
    private final byte[] out;
    private int size;
    private int window;
    private final int[] recent = {16, 15, 11, 4};
    private int newest = 3;

    private Brotli(byte[] in, int from, int length, int expected, byte[] words) {
        this.in = in;
        this.at = from;
        this.end = from + length;
        this.words = words;
        this.out = new byte[expected];
    }

    /**
     * @param words the dictionary, see {@link BrotliDictionary}
     * @throws IllegalArgumentException if it is broken, or not {@code expected} bytes long
     */
    static byte[] decompress(byte[] in, int from, int length, int expected, byte[] words) {
        Brotli b = new Brotli(in, from, length, expected, words);
        b.run();
        return b.out;
    }

    private static int[] bases(int first, int[] bits) {
        int[] bases = new int[bits.length];
        for (int i = 0, base = first; i < bases.length; i++) {
            bases[i] = base;
            base += 1 << bits[i];
        }
        return bases;
    }

    private static IllegalArgumentException broken() {
        return new IllegalArgumentException("Brotli data is broken");
    }

    /** Makes {@code n} bits available, up to 16; after the end there are some zeros, which may be seen but not used. */
    private void fill(int n) {
        while (heldBits < n) {
            if (at > end + 4) {
                throw broken();
            }
            held |= (at < end ? in[at] & 0xFF : 0) << heldBits;
            at++;
            heldBits += 8;
        }
    }

    private void drop(int n) {
        held >>>= n;
        heldBits -= n;
    }

    /** The next {@code n} bits, up to 24, the lowest first. */
    private int bits(int n) {
        if (n > 16) {
            int low = bits(16);
            return low | bits(n - 16) << 16;
        }
        fill(n);
        int value = held & (1 << n) - 1;
        drop(n);
        return value;
    }

    private void align() {
        if (bits(heldBits & 7) != 0) {
            throw broken();
        }
    }

    private void put(int b) {
        if (size == out.length) {
            throw broken();
        }
        out[size++] = (byte) b;
    }

    /** A prefix code: a table for short codes, and for longer ones the symbols in the order of their codes. */
    private static final class Code {
        private static final int QUICK = 8;
        final int[] counts = new int[16];
        final int[] symbols;
        /** Symbol and length for the next bits, or 0 if the code is longer. */
        final int[] quick = new int[1 << QUICK];
        final int only;

        Code(int[] lengths) {
            int used = 0;
            int last = 0;
            for (int i = 0; i < lengths.length; i++) {
                if (lengths[i] != 0) {
                    counts[lengths[i]]++;
                    used++;
                    last = i;
                }
            }
            only = used == 1 ? last : -1;
            symbols = new int[used];
            int[] next = new int[17];
            for (int i = 1; i < 16; i++) {
                next[i + 1] = next[i] + counts[i];
            }
            for (int i = 0; i < lengths.length; i++) {
                if (lengths[i] != 0) {
                    symbols[next[lengths[i]]++] = i;
                }
            }
            int code = 0;
            int index = 0;
            for (int length = 1; length <= QUICK; length++) {
                for (int i = 0; i < counts[length]; i++, code++, index++) {
                    int reversed = 0;
                    for (int bit = 0; bit < length; bit++) {
                        reversed |= (code >> bit & 1) << length - 1 - bit;
                    }
                    for (int k = reversed; k < quick.length; k += 1 << length) {
                        quick[k] = symbols[index] << 4 | length;
                    }
                }
                code <<= 1;
            }
        }
    }

    private int symbol(Code c) {
        if (c.only >= 0) {
            return c.only;
        }
        fill(15);
        int found = c.quick[held & (1 << Code.QUICK) - 1];
        if (found != 0) {
            drop(found & 15);
            return found >> 4;
        }
        int code = 0;
        int first = 0;
        int index = 0;
        for (int length = 1; length <= 15; length++) {
            code |= held >> length - 1 & 1;
            int count = c.counts[length];
            if (code - first < count) {
                drop(length);
                return c.symbols[index + code - first];
            }
            index += count;
            first = first + count << 1;
            code <<= 1;
        }
        throw broken();
    }

    private Code code(int alphabet) {
        int skip = bits(2);
        return skip == 1 ? simpleCode(alphabet) : new Code(lengths(alphabet, skip));
    }

    private Code simpleCode(int alphabet) {
        int n = bits(2) + 1;
        int width = 0;
        while (alphabet - 1 >> width != 0) {
            width++;
        }
        int[] symbols = new int[n];
        for (int i = 0; i < n; i++) {
            symbols[i] = bits(width);
            if (symbols[i] >= alphabet) {
                throw broken();
            }
        }
        boolean steep = n == 4 && bits(1) == 1;
        int[] lengths = new int[alphabet];
        for (int i = 0; i < n; i++) {
            if (lengths[symbols[i]] != 0) {
                throw broken();
            }
            lengths[symbols[i]] = n < 3 ? 1 : n == 3 ? i == 0 ? 1 : 2 : steep ? Math.min(i + 1, 3) : 2;
        }
        return new Code(lengths);
    }

    private int[] lengths(int alphabet, int skip) {
        int[] own = new int[18];
        int space = 32;
        int used = 0;
        for (int i = skip; i < 18 && space > 0; i++) {
            fill(4);
            int length = LENGTH_VALUES[held & 15];
            drop(LENGTH_BITS[held & 15]);
            own[LENGTH_ORDER[i]] = length;
            if (length != 0) {
                space -= 32 >> length;
                used++;
            }
        }
        if (used != 1 && space != 0) {
            throw broken();
        }
        Code code = new Code(own);
        int[] lengths = new int[alphabet];
        space = 32768;
        int before = 8;
        int repeat = 0;
        int repeated = 0;
        for (int i = 0; i < alphabet && space > 0; ) {
            int symbol = symbol(code);
            if (symbol < 16) {
                repeat = 0;
                lengths[i++] = symbol;
                if (symbol != 0) {
                    before = symbol;
                    space -= 32768 >> symbol;
                }
                continue;
            }
            int length = symbol == 16 ? before : 0;
            if (repeated != length) {
                repeat = 0;
                repeated = length;
            }
            int old = repeat;
            if (repeat > 0) {
                repeat = repeat - 2 << symbol - 14;
            }
            repeat += bits(symbol - 14) + 3;
            int more = repeat - old;
            if (i + more > alphabet) {
                throw broken();
            }
            for (int k = 0; k < more; k++) {
                lengths[i++] = length;
            }
            if (length != 0) {
                space -= more << 15 - length;
            }
        }
        if (space != 0) {
            throw broken();
        }
        return lengths;
    }

    /** From 1 to 256. */
    private int count() {
        if (bits(1) == 0) {
            return 1;
        }
        int n = bits(3);
        return 1 + (1 << n) + bits(n);
    }

    /** Literals, commands or distances come in blocks of several types, each with codes of its own. */
    private final class Blocks {
        final int types = count();
        private final Code typeCode;
        private final Code countCode;
        int type;
        private int previous = 1;
        private int left = 1 << 28;

        Blocks() {
            typeCode = types < 2 ? null : code(types + 2);
            countCode = types < 2 ? null : code(26);
            if (types >= 2) {
                left = length();
            }
        }

        private int length() {
            int symbol = symbol(countCode);
            return COUNT_BASE[symbol] + bits(COUNT_BITS[symbol]);
        }

        void next() {
            if (left == 0) {
                if (typeCode == null) {
                    throw broken();
                }
                int symbol = symbol(typeCode);
                int type = symbol == 0 ? previous : symbol == 1 ? (this.type + 1) % types : symbol - 2;
                previous = this.type;
                this.type = type;
                left = length();
            }
            left--;
        }
    }

    /** Which code to use, by the type of block and the context. */
    private int[] contexts(int length, int trees) {
        int[] map = new int[length];
        if (trees < 2) {
            return map;
        }
        int longest = bits(1) == 0 ? 0 : bits(4) + 1;
        Code code = code(trees + longest);
        for (int i = 0; i < length; ) {
            int symbol = symbol(code);
            if (symbol > longest) {
                map[i++] = symbol - longest;
            } else {
                int zeros = symbol == 0 ? 1 : (1 << symbol) + bits(symbol);
                if (i + zeros > length) {
                    throw broken();
                }
                i += zeros;
            }
        }
        if (bits(1) == 1) {
            int[] order = new int[256];
            for (int i = 0; i < 256; i++) {
                order[i] = i;
            }
            for (int i = 0; i < length; i++) {
                int place = map[i];
                int value = order[place];
                map[i] = value;
                for (; place > 0; place--) {
                    order[place] = order[place - 1];
                }
                order[0] = value;
            }
        }
        return map;
    }

    private Code[] codes(int n, int alphabet) {
        Code[] codes = new Code[n];
        for (int i = 0; i < n; i++) {
            codes[i] = code(alphabet);
        }
        return codes;
    }

    private void run() {
        int bits = 16;
        if (bits(1) == 1) {
            int n = bits(3);
            bits = 17 + n;
            if (n == 0) {
                n = bits(3);
                if (n == 1) {
                    throw broken();
                }
                bits = n == 0 ? 17 : 8 + n;
            }
        }
        window = (1 << bits) - 16;
        boolean last;
        do {
            last = bits(1) == 1;
            if (last && bits(1) == 1) {
                break;
            }
            int nibbles = bits(2) + 4;
            if (nibbles == 7) {
                if (bits(1) != 0) {
                    throw broken();
                }
                int bytes = bits(2);
                int skipped = bytes == 0 ? 0 : bits(8 * bytes) + 1;
                align();
                for (int i = 0; i < skipped; i++) {
                    bits(8);
                }
                continue;
            }
            int length = bits(4 * nibbles) + 1;
            if (length > out.length - size) {
                throw broken();
            }
            if (!last && bits(1) == 1) {
                align();
                for (int i = 0; i < length; i++) {
                    put(bits(8));
                }
            } else {
                compressed(size + length);
            }
        } while (!last);
        if (size != out.length || at - heldBits / 8 > end) {
            throw broken();
        }
    }

    private void compressed(int until) {
        Blocks[] blocks = {new Blocks(), new Blocks(), new Blocks()};
        int postfix = bits(2);
        int direct = bits(4) << postfix;
        int[] modes = new int[blocks[LITERALS].types];
        for (int i = 0; i < modes.length; i++) {
            modes[i] = bits(2);
        }
        int literalTrees = count();
        int[] literalMap = contexts(64 * modes.length, literalTrees);
        int distanceTrees = count();
        int[] distanceMap = contexts(4 * blocks[DISTANCES].types, distanceTrees);
        Code[] literals = codes(literalTrees, 256);
        Code[] commands = codes(blocks[COMMANDS].types, 704);
        Code[] distances = codes(distanceTrees, 16 + direct + (48 << postfix));
        while (size < until) {
            blocks[COMMANDS].next();
            int command = symbol(commands[blocks[COMMANDS].type]);
            int insert = INSERT_CELLS[command >> 6] + (command >> 3 & 7);
            int copy = COPY_CELLS[command >> 6] + (command & 7);
            int inserted = INSERT_BASE[insert] + bits(INSERT_BITS[insert]);
            int copied = COPY_BASE[copy] + bits(COPY_BITS[copy]);
            if (inserted > until - size) {
                throw broken();
            }
            for (int i = 0; i < inserted; i++) {
                blocks[LITERALS].next();
                int type = blocks[LITERALS].type;
                put(symbol(literals[literalMap[64 * type + context(modes[type])]]));
            }
            if (size == until) {
                return;
            }
            int code = 0;
            if (command >= 128) {
                blocks[DISTANCES].next();
                code = symbol(distances[distanceMap[4 * blocks[DISTANCES].type + Math.min(copied, 5) - 2]]);
            }
            int distance = distance(code, postfix, direct);
            int farthest = Math.min(window, size);
            if (distance > farthest) {
                word(copied, distance - farthest - 1);
            } else {
                if (code != 0) {
                    newest = newest + 1 & 3;
                    recent[newest] = distance;
                }
                for (int i = 0; i < copied; i++) {
                    put(out[size - distance]);
                }
            }
            if (size > until) {
                throw broken();
            }
        }
    }

    private int context(int mode) {
        int p1 = size > 0 ? out[size - 1] & 0xFF : 0;
        int p2 = size > 1 ? out[size - 2] & 0xFF : 0;
        return switch (mode) {
            case 0 -> p1 & 0x3F;
            case 1 -> p1 >> 2;
            case 2 -> BrotliData.TEXT_CONTEXT.charAt(p1) | BrotliData.TEXT_CONTEXT.charAt(256 + p2);
            default -> signed(p1) << 3 | signed(p2);
        };
    }

    private static int signed(int b) {
        return b == 0 ? 0 : b < 16 ? 1 : b < 64 ? 2 : b < 128 ? 3 : b < 192 ? 4 : b < 240 ? 5 : b < 255 ? 6 : 7;
    }

    private int distance(int code, int postfix, int direct) {
        if (code < 16) {
            int distance = recent[newest - RECENT[code] & 3] + RECENT_PLUS[code];
            if (distance <= 0) {
                throw broken();
            }
            return distance;
        }
        if (code < 16 + direct) {
            return code - 15;
        }
        int rest = code - 16 - direct;
        int high = rest >> postfix;
        int extra = 1 + (high >> 1);
        int offset = (2 + (high & 1) << extra) - 4;
        return (offset + bits(extra) << postfix) + (rest & (1 << postfix) - 1) + direct + 1;
    }

    /** A word of the dictionary, changed in one of 121 ways. */
    private void word(int length, int number) {
        if (length < 4 || length > 24) {
            throw broken();
        }
        int bits = WORD_BITS[length];
        int transform = number >> bits;
        if (transform * 3 >= BrotliData.TRANSFORMS.length()) {
            throw broken();
        }
        int from = (number & (1 << bits) - 1) * length;
        for (int i = 4; i < length; i++) {
            from += i << WORD_BITS[i];
        }
        int what = BrotliData.TRANSFORMS.charAt(3 * transform + 1);
        affix(BrotliData.TRANSFORMS.charAt(3 * transform));
        int start = size;
        int first = what > 11 ? what - 11 : 0;
        int beyond = what < 10 ? length - what : length;
        for (int i = first; i < beyond; i++) {
            put(words[from + i] & 0xFF);
        }
        if (what == 10 || what == 11) {
            int i = start;
            do {
                i += upper(i);
            } while (what == 11 && i < size);
        }
        affix(BrotliData.TRANSFORMS.charAt(3 * transform + 2));
    }

    private void affix(int number) {
        String affix = BrotliData.AFFIXES[number];
        for (int i = 0; i < affix.length(); i++) {
            put(affix.charAt(i));
        }
    }

    /** Makes a character upper case, roughly, and says how many bytes it has. */
    private int upper(int i) {
        int b = out[i] & 0xFF;
        if (b < 0xC0) {
            if (b >= 'a' && b <= 'z') {
                out[i] ^= 32;
            }
            return 1;
        }
        int bytes = b < 0xE0 ? 2 : 3;
        if (i + bytes <= size) {
            out[i + bytes - 1] ^= (byte) (bytes == 2 ? 32 : 5);
        }
        return bytes;
    }
}
