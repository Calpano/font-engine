#!/usr/bin/env python3
"""Writes UnicodeData.java: marks, compositions and scripts for Latin, Greek and Cyrillic."""
import os, unicodedata as u
if u.unidata_version < '17': raise SystemExit('needs Python 3.15 or later, for Unicode 17; this has ' + u.unidata_version)
BLOCKS = [(0, 0x58F), (0x1AB0, 0x1AFF), (0x1C80, 0x1C8F), (0x1D00, 0x1FFF), (0x2000, 0x218F), (0x2C60, 0x2C7F),
          (0x2DE0, 0x2DFF), (0xA640, 0xA69F), (0xA720, 0xA7FF), (0xAB30, 0xAB6F), (0xFB00, 0xFB06), (0xFE00, 0xFE2F),
          (0xFF21, 0xFF5A)]
CS = [c for a, b in BLOCKS for c in range(a, b + 1)]

def script(c):
    ch = chr(c); n = u.name(ch, '')
    if not u.category(ch).startswith('L'): return 0
    if c in (0xAA, 0xBA, 0x212A, 0x212B) or 0x2B0 <= c <= 0x2B8 or 0x2E0 <= c <= 0x2E4: return 1
    if c == 0x2126: return 2
    for i, s in enumerate(('LATIN', 'GREEK', 'CYRILLIC'), 1):
        if n.startswith(s) or n.startswith('FULLWIDTH ' + s) or n.startswith('MODIFIER LETTER ' + s): return i
    return 0

def runs(f):
    out = []
    for c in CS:
        v = f(c)
        if v is None: continue
        if out and out[-1][1] == c - 1 and out[-1][2] == v: out[-1][1] = c
        else: out.append([c, c, v])
    return out

def text(rows): return ' '.join('.'.join(format(x, 'x') for x in r) for r in rows)

def lines(s, w=100):
    words, out, cur = s.split(' '), [], ''
    for x in words:
        if len(cur) + len(x) + 1 > w: out.append(cur); cur = ''
        cur += x + ' '
    out.append(cur.rstrip())
    return '\n            + '.join('"' + l + '"' for l in out)

marks = runs(lambda c: u.combining(chr(c)) if u.category(chr(c)) in ('Mn', 'Me', 'Mc') else None)
spacing = runs(lambda c: 1 if u.category(chr(c)) in ('Me', 'Mc') else None)
scripts = [r for r in runs(lambda c: script(c) or None)]
pairs = []
for c in CS:
    d = u.decomposition(chr(c))
    if d and not d.startswith('<'):
        p = [int(x, 16) for x in d.split()]
        composes = len(p) == 2 and u.normalize('NFC', chr(p[0]) + chr(p[1])) == chr(c)
        pairs.append([c, p[0], p[1] if len(p) == 2 else 0, int(composes)])
java = f'''package com.calpano.fontengine;

/**
 * Written by {{@code tools/gen-unicode.py}} from Unicode {u.unidata_version}. Numbers are hexadecimal.
 * Copyright (c) 1991-2026 Unicode, Inc., Unicode License v3, see {{@code licenses/unicode.txt}}.
 */
final class UnicodeData {{

    private UnicodeData() {{
    }}

    /** First and last character, and combining class, of marks. */
    static final String MARKS = {lines(text(marks))};

    /** First and last character, and 1, of the marks that take up space or enclose. */
    static final String SPACING = {lines(text(spacing))};

    /** First and last character, and script: 1 Latin, 2 Greek, 3 Cyrillic. */
    static final String SCRIPTS = {lines(text(scripts))};

    /** A character, the one or two it consists of, and whether these two are composed to it again. */
    static final String PAIRS = {lines(text(pairs))};
}}
'''
open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/main/java/com/calpano/fontengine/UnicodeData.java'), 'w').write(java)
print(len(marks), len(scripts), len(pairs))
