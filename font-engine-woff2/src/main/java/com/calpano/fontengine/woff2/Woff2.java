package com.calpano.fontengine.woff2;

import com.calpano.fontengine.Font;

/**
 * Reads fonts in the format WOFF2. That needs the dictionary of Brotli, which is half of the code of this module once
 * compiled to JavaScript. To load it only when a font needs it, use {@link #parse(byte[], byte[])} alone: Closure then leaves
 * the built-in one out.
 */
public final class Woff2 {

    private static final int SIGNATURE = 0x774F4632;
    private static final int COLLECTION = 0x74746366;
    private static final String TAGS = "cmapheadhheahmtxmaxpnameOS/2postcvt fpgmglyflocaprepCFF VORGEBDTEBLCgasphdmxkernLTSHPCLT"
            + "VDMXvheavmtxBASEGDEFGPOSGSUBEBSCJSTFMATHCBDTCBLCCOLRCPALSVG sbixacntavarbdatblocbslncvarfdscfeatfmtxfvargvar"
            + "hstyjustlcarmortmorxopbdproptrakZapfSilfGlatGlocFeatSill";

    private Woff2() {
    }

    /** Whether a file starts as WOFF2 does; all others are for {@link Font#parse(byte[])}. */
    public static boolean isWoff2(byte[] file) {
        return file.length > 4 && new Stream(file).i32() == SIGNATURE;
    }

    /** @throws IllegalArgumentException if it is not WOFF2, or broken, or a collection of fonts */
    public static Font parse(byte[] file) throws IllegalArgumentException {
        return Font.parse(unpacked(file, BrotliDictionary.builtIn()));
    }

    /**
     * Reads a font with a dictionary that is not part of the code.
     *
     * @param dictionary the file {@code brotli-dictionary.bin}, which is in the jar beside this class
     * @throws IllegalArgumentException if that is another file, or the font is not WOFF2, or broken, or a collection of fonts
     */
    public static Font parse(byte[] file, byte[] dictionary) throws IllegalArgumentException {
        if (!BrotliDictionary.isRight(dictionary)) {
            throw new IllegalArgumentException("this is not the dictionary of Brotli");
        }
        return Font.parse(unpacked(file, dictionary));
    }

    /** The font as TTF or OTF, without checksums. */
    private static byte[] unpacked(byte[] file, byte[] dictionary) {
        Stream in = new Stream(file);
        if (in.i32() != SIGNATURE) {
            throw new IllegalArgumentException("this is no WOFF2 font");
        }
        int flavor = in.i32();
        if (flavor == COLLECTION) {
            throw new IllegalArgumentException("this is a collection of fonts in WOFF2, which is not supported");
        }
        in.skip(4);
        int n = in.u16();
        in.skip(6);
        int packed = in.size();
        in.skip(24);
        String[] tags = new String[n];
        int[] sizes = new int[n];
        boolean[] transformed = new boolean[n];
        int total = 0;
        for (int i = 0; i < n; i++) {
            int flags = in.u8();
            int known = flags & 0x3F;
            tags[i] = known == 0x3F ? in.tag() : TAGS.substring(4 * known, 4 * known + 4);
            sizes[i] = in.base128();
            boolean outline = tags[i].equals("glyf") || tags[i].equals("loca");
            transformed[i] = outline ? flags >> 6 != 3 : flags >> 6 != 0;
            if (transformed[i]) {
                sizes[i] = in.base128();
            }
            total += sizes[i];
            if (total < 0) {
                throw new IllegalArgumentException("WOFF2 font is too large");
            }
        }
        byte[] data = Brotli.decompress(file, in.at(packed), packed, total, dictionary);
        byte[][] tables = new byte[n][];
        int glyf = -1;
        int loca = -1;
        int hmtx = -1;
        int hhea = -1;
        for (int i = 0, at = 0; i < n; at += sizes[i++]) {
            tables[i] = new byte[sizes[i]];
            System.arraycopy(data, at, tables[i], 0, sizes[i]);
            switch (tags[i]) {
                case "glyf" -> glyf = i;
                case "loca" -> loca = i;
                case "hmtx" -> hmtx = i;
                case "hhea" -> hhea = i;
                default -> {
                    if (transformed[i]) {
                        throw new IllegalArgumentException("WOFF2 font has table '" + tags[i] + "' in an unknown form");
                    }
                }
            }
        }
        GlyphTables glyphs = null;
        if (glyf >= 0 && transformed[glyf]) {
            if (loca < 0) {
                throw new IllegalArgumentException("WOFF2 font has no table 'loca'");
            }
            glyphs = new GlyphTables(tables[glyf]);
            tables[glyf] = glyphs.glyf();
            tables[loca] = glyphs.loca();
        }
        if (hmtx >= 0 && transformed[hmtx]) {
            if (glyphs == null || hhea < 0) {
                throw new IllegalArgumentException("WOFF2 font lacks what its table 'hmtx' needs");
            }
            tables[hmtx] = glyphs.hmtx(tables[hmtx], new Stream(tables[hhea]).skip(34).u16());
        }
        return file(flavor, tags, tables, glyphs != null);
    }

    /** @param longOffsets whether the table {@code loca} was written anew, with offsets of 32 bits */
    private static byte[] file(int flavor, String[] tags, byte[][] tables, boolean longOffsets) {
        Output out = new Output();
        out.i32(flavor);
        out.u16(tags.length);
        out.u16(0);
        out.u16(0);
        out.u16(0);
        int at = 12 + 16 * tags.length;
        for (int i = 0; i < tags.length; i++) {
            if (longOffsets && tags[i].equals("head")) {
                new Stream(tables[i]).skip(52);
                tables[i][50] = 0;
                tables[i][51] = 1;
            }
            for (int k = 0; k < 4; k++) {
                out.u8(tags[i].charAt(k));
            }
            out.i32(0);
            out.i32(at);
            out.i32(tables[i].length);
            at += tables[i].length + 3 & ~3;
        }
        for (byte[] table : tables) {
            out.bytes(table);
            out.align();
        }
        return out.toBytes();
    }
}
