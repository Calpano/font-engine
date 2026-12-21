#!/usr/bin/env python3
"""Writes BrotliData.java from the sources of Google's Brotli: gen-brotli.py <folder with dictionary.bin, transform.c, context.c>"""
import os, re, sys, zlib
D = sys.argv[1]
words = open(D + '/dictionary.bin', 'rb').read()
assert zlib.crc32(words) == 0x5136cb04, 'not the dictionary of RFC 7932'
t = open(D + '/transform.c').read()
src = re.sub(r'/\*.*?\*/', '', t[t.index('kPrefixSuffix[217]'):t.index('kPrefixSuffixMap')], flags=re.S)
raw = ''.join(re.findall(r'"((?:[^"\\]|\\.)*)"', src))
data = re.sub(r"\\(x[0-9a-f]{2}|[0-7]{1,3}|.)", lambda m: chr(int(m[1][1:], 16)) if m[1][0] == 'x' and len(m[1]) == 3 else chr(int(m[1], 8)) if m[1][0] in '01234567' else {'n': '\n', 't': '\t'}.get(m[1], m[1]), raw) + '\0'
heads = [int(x, 16) for x in re.findall(r'0x([0-9A-F]+)', t[t.index('kPrefixSuffixMap[50]'):t.index('kTransformsData')])]
affix = [data[h + 1:h + 1 + ord(data[h])] for h in heads]
NAMES = {'IDENTITY': 0, 'UPPERCASE_FIRST': 10, 'UPPERCASE_ALL': 11}
rows = re.findall(r'(\d+), BROTLI_TRANSFORM_(\w+), +(\d+)', t); assert len(rows) == 121
def op(n): return NAMES[n] if n in NAMES else int(n[-1]) + (11 if 'FIRST' in n else 0)
transforms = ''.join(chr(int(a)) + chr(op(o)) + chr(int(b)) for a, o, b in rows)
c = re.sub(r'/\*.*?\*/', '', open(D + '/context.c').read(), flags=re.S)
table = [int(x) for x in re.findall(r'\d+', c[c.index('{') + 1:c.index('};')])]; assert len(table) == 2048
context = ''.join(map(chr, table[1024:1536]))

def java(s):
    out = ''
    for ch in s:
        o = ord(ch)
        out += {'"': '\\"', '\\': '\\\\', '\n': '\\n', '\t': '\\t', '\r': '\\r'}.get(ch) or (ch if 32 <= o < 127 else '\\u%04x' % o)
    return out
def literal(s, n=90): return '\n            + '.join('"' + java(s[i:i + n]) + '"' for i in range(0, len(s), n))
text = words.decode('latin1'); size = 24000
parts = [text[i:i + size] for i in range(0, len(text), size)]
fields = '\n\n'.join(f'    private static final String WORDS_{i} = {literal(p)};' for i, p in enumerate(parts))
affixes = ',\n            '.join('"' + java(a) + '"' for a in affix)
open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine-woff2/src/main/java/com/calpano/fontengine/woff2/BrotliData.java'), 'w').write(f'''package com.calpano.fontengine.woff2;

/**
 * The tables of RFC 7932, written by {{@code tools/gen-brotli.py}} from Google's Brotli, version 1.1.0:
 * copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors, MIT license, see {{@code META-INF/LICENSE-brotli}}.
 * A {{@code char}} is a byte.
 */
final class BrotliData {{

    private BrotliData() {{
    }}

    /** Of the 121 transforms: the number of a prefix, what is done to the word, and the number of a suffix. */
    static final String TRANSFORMS = {literal(transforms, 30)};

    /** The context in text for the byte before, and from 256 on, for the one before that. */
    static final String TEXT_CONTEXT = {literal(context, 30)};

    static final String[] AFFIXES = {{
            {affixes}
    }};

    /** The words of 4 letters, then those of 5, up to 24. */
    static final String[] WORDS = words();

    /** How many {{@code char}}s each part of {{@link #WORDS}} has, but the last. */
    static final int PART = {size};

{fields}

    private static String[] words() {{
        return new String[]{{{', '.join(f'WORDS_{i}' for i in range(len(parts)))}}};
    }}
}}
''')
