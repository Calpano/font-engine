package com.calpano.fontengine;

/**
 * Decompresses DEFLATE (RFC 1951) in its wrappings of zlib (RFC 1950) and gzip (RFC 1952), which J2CL has nothing for.
 * Prefix codes are stored and decoded as in Mark Adler's puff, altered; see {@code CREDITS.txt}.
 */
final class Inflate {

    /** The order in which the lengths of the codes for code lengths come. */
    private static final int[] ORDER = {16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15};
    private static final int LONGEST = 15;

    private final Bytes in;
    private final byte[] out;
    /** One byte can stand for no more than 1032. */
    private static final int MOST_PACKED = 1032;

    private int at = 2;
    private int held;
    private int heldBits;
    private int size;

    private Inflate(Bytes in, int expected) {
        this.in = in;
        this.out = new byte[expected];
    }

    /** @throws IllegalArgumentException if it is broken, or not {@code expected} bytes long */
    static byte[] zlib(Bytes in, int expected) {
        if ((in.u8(0) & 15) != 8 || (in.u8(1) & 0x20) != 0) {
            throw broken();
        }
        Inflate i = new Inflate(in, expected);
        i.run();
        return i.out;
    }

    /** @throws IllegalArgumentException if it is broken */
    static byte[] gzip(Bytes in) {
        int flags = in.u8(3);
        int at = 10;
        if ((flags & 4) != 0) {
            at += 2 + in.u8(at) + 256 * in.u8(at + 1);
        }
        for (int text = flags >> 3 & 3; text > 0; text >>= 1) {
            while ((text & 1) != 0 && in.u8(at++) != 0) {
                continue;
            }
        }
        at += (flags & 2) != 0 ? 2 : 0;
        int end = in.length() - 4;
        int size = in.u8(end) | in.u8(end + 1) << 8 | in.u8(end + 2) << 16 | in.u8(end + 3) << 24;
        if (in.u8(2) != 8 || size < 0 || size / MOST_PACKED > in.length()) {
            throw broken();
        }
        Inflate i = new Inflate(in, size);
        i.at = at;
        i.run();
        return i.out;
    }

    private static IllegalArgumentException broken() {
        return new IllegalArgumentException("compressed table is broken");
    }

    private void run() {
        boolean last;
        do {
            last = bits(1) == 1;
            switch (bits(2)) {
                case 0 -> stored();
                case 1 -> fixed();
                case 2 -> dynamic();
                default -> throw broken();
            }
        } while (!last);
        if (size != out.length) {
            throw broken();
        }
    }

    /** The next {@code n} bits, up to 16, the lowest first. */
    private int bits(int n) {
        while (heldBits < n) {
            held |= in.u8(at++) << heldBits;
            heldBits += 8;
        }
        int value = held & (1 << n) - 1;
        held >>>= n;
        heldBits -= n;
        return value;
    }

    private void put(int b) {
        if (size == out.length) {
            throw broken();
        }
        out[size++] = (byte) b;
    }

    private void stored() {
        held = 0;
        heldBits = 0;
        int n = bits(16);
        if ((bits(16) ^ 0xFFFF) != n) {
            throw broken();
        }
        for (int i = 0; i < n; i++) {
            put(bits(8));
        }
    }

    private void fixed() {
        int[] lengths = new int[288];
        for (int i = 0; i < lengths.length; i++) {
            lengths[i] = i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8;
        }
        int[] distances = new int[30];
        for (int i = 0; i < distances.length; i++) {
            distances[i] = 5;
        }
        codes(new Code(lengths, 0, lengths.length), new Code(distances, 0, distances.length));
    }

    private void dynamic() {
        int literals = bits(5) + 257;
        int distances = bits(5) + 1;
        int n = bits(4) + 4;
        int[] lengths = new int[ORDER.length];
        for (int i = 0; i < n; i++) {
            lengths[ORDER[i]] = bits(3);
        }
        Code code = new Code(lengths, 0, lengths.length);
        int[] all = new int[literals + distances];
        int i = 0;
        while (i < all.length) {
            int symbol = symbol(code);
            if (symbol < 16) {
                all[i++] = symbol;
                continue;
            }
            if (symbol == 16 && i == 0) {
                throw broken();
            }
            int value = symbol == 16 ? all[i - 1] : 0;
            int repeat = symbol == 16 ? 3 + bits(2) : symbol == 17 ? 3 + bits(3) : 11 + bits(7);
            if (i + repeat > all.length) {
                throw broken();
            }
            while (repeat-- > 0) {
                all[i++] = value;
            }
        }
        codes(new Code(all, 0, literals), new Code(all, literals, distances));
    }

    /** Bytes, and copies of those before, up to the end of the block. */
    private void codes(Code literals, Code distances) {
        while (true) {
            int symbol = symbol(literals);
            if (symbol == 256) {
                return;
            }
            if (symbol < 256) {
                put(symbol);
                continue;
            }
            if (symbol > 285) {
                throw broken();
            }
            int length = symbol == 285 ? 258 : 3 + extended(symbol - 257, 4);
            int d = symbol(distances);
            if (d > 29) {
                throw broken();
            }
            int distance = 1 + extended(d, 2);
            if (distance > size) {
                throw broken();
            }
            for (int i = 0; i < length; i++) {
                put(out[size - distance]);
            }
        }
    }

    /** The value of a code with more bits: {@code 2 * each} codes without any, then one bit more after every {@code each}. */
    private int extended(int code, int each) {
        if (code < 2 * each) {
            return code;
        }
        int more = code / each - 1;
        return (each + code % each << more) + bits(more);
    }

    private int symbol(Code c) {
        int code = 0;
        int first = 0;
        int index = 0;
        for (int length = 1; length <= LONGEST; length++) {
            code |= bits(1);
            int count = c.counts[length];
            if (code - first < count) {
                return c.symbols[index + code - first];
            }
            index += count;
            first = first + count << 1;
            code <<= 1;
        }
        throw broken();
    }

    /** A Huffman code: how many symbols there are of each length, and the symbols in the order of their codes. */
    private static final class Code {
        final int[] counts = new int[LONGEST + 1];
        final int[] symbols;

        Code(int[] lengths, int from, int n) {
            symbols = new int[n];
            int at = 0;
            for (int length = 1; length <= LONGEST; length++) {
                for (int i = 0; i < n; i++) {
                    if (lengths[from + i] == length) {
                        counts[length]++;
                        symbols[at++] = i;
                    }
                }
            }
        }
    }
}
