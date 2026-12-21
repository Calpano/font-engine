#!/usr/bin/env python3
"""Writes UnicodeData.java, ShapingData.java and Script.java: gen-unicode.py <folder with files of the UCD> <src of HarfBuzz>

Of the Unicode Character Database it needs UnicodeData.txt, Scripts.txt, BidiMirroring.txt, BidiBrackets.txt,
DerivedBidiClass.txt, CompositionExclusions.txt, PropertyValueAliases.txt, VerticalOrientation.txt and emoji-data.txt. What HarfBuzz knows of scripts
beyond that is asked from its own source, with a C++ compiler; its syllable grammars are made into tables here.
"""
import os, re, subprocess, sys, tempfile
UCD, HB = sys.argv[1:3]
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/main/java/com/calpano/fontengine/')
END = 0x110000
DIGITS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
CATEGORIES = 'Cn Cc Cf Co Cs Ll Lm Lo Lt Lu Mc Me Mn Nd Nl No Pc Pd Pe Pf Pi Po Ps Sc Sk Sm So Zl Zp Zs'.split()
BIDI = 'L R AL EN ES ET AN CS NSM BN B S WS ON LRE LRO RLE RLO PDF LRI RLI FSI PDI'.split()
read = lambda folder, name: open(os.path.join(folder, name), encoding='utf8').read()


def rows(name):
    for line in read(UCD, name).split('\n'):
        fields = [f.strip() for f in line.split('#')[0].split(';')]
        if fields[0]: yield fields


def span(text):
    a = text.split('..'); return range(int(a[0], 16), int(a[-1], 16) + 1)


def number(n):
    """Base 64, 5 bits each, the lowest first, and a bit for whether there is more."""
    assert n >= 0; out = ''
    while True:
        out += DIGITS[n & 31 | (32 if n > 31 else 0)]; n >>= 5
        if not n: return out


signed = lambda n: number(n * 2 if n >= 0 else -n * 2 - 1)


def runs(values):
    out = ''; start = 0
    for c in range(1, len(values) + 1):
        if c == len(values) or values[c] != values[start]: out += number(c - start) + number(values[start]); start = c
    return out


def literal(s, w=110): return '\n            + '.join('"' + s[i:i + w] + '"' for i in range(0, len(s), w))


# --- characters
category = [0] * END; combining = [0] * END; decomposed = {}; first = None
for f in rows('UnicodeData.txt'):
    c = int(f[0], 16)
    for k in range(first if f[1].endswith('Last>') else c, c + 1): category[k] = CATEGORIES.index(f[2]); combining[k] = int(f[3])
    if f[1].endswith('First>'): first = c
    if f[5] and f[5][0] != '<': decomposed[c] = [int(x, 16) for x in f[5].split()]
excluded = {c for f in rows('CompositionExclusions.txt') for c in span(f[0])}
pairs = ''; last = [0, 0]; n = 0
for c, p in sorted(decomposed.items()):
    if 0xAC00 <= c <= 0xD7A3: continue
    back = len(p) == 2 and c not in excluded and not combining[c] and not combining[p[0]]
    pairs += number((c - last[0]) * 2 + back) + signed(p[0] - last[1]) + number(p[1] if len(p) == 2 else 0); last = [c, p[0]]; n += 1

names = {f[1]: f[2] for f in rows('PropertyValueAliases.txt') if f[0] == 'sc'}
codes = {v: k for k, v in names.items()}
scripts = sorted((s for s in names if s not in ('Zyyy', 'Zinh', 'Zzzz', 'Hrkt')), key=lambda s: names[s].upper())
script = [0] * END
for f in rows('Scripts.txt'):
    code = codes[f[1]]
    for c in span(f[0]): script[c] = scripts.index(code) + 1 if code in scripts else 0
bidi = [0] * END
for line in read(UCD, 'DerivedBidiClass.txt').split('\n'):
    m = re.match(r'# @missing: ([0-9A-F.]+); (\w+)', line)
    if m:
        kind = {'Left_To_Right': 'L', 'Right_To_Left': 'R', 'Arabic_Letter': 'AL', 'European_Terminator': 'ET', 'Boundary_Neutral': 'BN'}[m[2]]
        for c in span(m[1]): bidi[c] = BIDI.index(kind)
for f in rows('DerivedBidiClass.txt'):
    for c in span(f[0]): bidi[c] = BIDI.index(f[1])
mirrored = ''; before = 0
for f in sorted(rows('BidiMirroring.txt'), key=lambda f: int(f[0], 16)):
    a, b = int(f[0], 16), int(f[1], 16); mirrored += number(a - before) + signed(b - a); before = a
brackets = ''; before = 0
for f in sorted(rows('BidiBrackets.txt'), key=lambda f: int(f[0], 16)):
    a, b = int(f[0], 16), int(f[1], 16); brackets += number((a - before) * 2 + (f[2] == 'o')) + signed(b - a); before = a
picture = [0] * END
for f in rows('emoji-data.txt'):
    if f[1] == 'Extended_Pictographic':
        for c in span(f[0]): picture[c] = 1
upright = [0] * END
for f in rows('VerticalOrientation.txt'):
    for c in span(f[0]): upright[c] = ['R', 'U', 'Tu', 'Tr'].index(f[1])

# --- what HarfBuzz knows
with tempfile.TemporaryDirectory() as tmp:
    open(tmp + '/dump.cc', 'w').write('''#include "hb-ot-shaper-indic-table.cc"
#include "hb-ot-shaper-use-table.hh"
#define JOINING_TYPE_U 0
#define JOINING_TYPE_L 1
#define JOINING_TYPE_R 2
#define JOINING_TYPE_D 3
#define JOINING_GROUP_ALAPH 4
#define JOINING_GROUP_DALATH_RISH 5
#define JOINING_TYPE_T 6
#define JOINING_TYPE_X 7
#include "hb-ot-shaper-arabic-table.hh"
#include <cstdio>
int main () { for (unsigned u = 0; u < 0x110000; u++) printf ("%u %u %u\\n", hb_indic_get_categories (u), hb_use_get_category (u), joining_type (u)); }
''')
    subprocess.run(['c++', '-std=c++17', '-O1', '-DHB_NO_MT', '-w', '-I', HB, tmp + '/dump.cc', '-o', tmp + '/dump'], check=True)
    known = [[int(x) for x in line.split()] for line in subprocess.run([tmp + '/dump'], check=True, capture_output=True, text=True).stdout.split('\n')[:-1]]
indic = [k[0] for k in known]; use = [k[1] for k in known]; joining = [k[2] for k in known]
source = read(HB, 'hb-ot-shaper-arabic-table.hh')
forms = re.search(r'shaping_table\[\]\[4\] =\n\{(.*?)\n\};', source, re.S)[1]
forms = [[int(x, 16) for x in re.findall(r'0x([0-9A-F]+)u', line.split('/*')[0])] for line in forms.strip().split('\n')]
assert len(forms) == 0x6D3 - 0x621 + 1 and all(len(f) == 4 for f in forms)
def ligatures(name):
    out = []
    for m in re.finditer(r'\{ 0x([0-9A-F]+)u, \{(.*?)\n  \}\},', re.search(name + r'\[\] =\n\{(.*?)\n\};', source, re.S)[1], re.S):
        for l in re.finditer(r'\{ *\{([^}]*)\}, 0x([0-9A-F]+)u *\}', m[2]):
            parts = [int(m[1], 16)] + [int(x, 16) for x in re.findall(r'0x([0-9A-F]+)u', l[1])]
            out.append(number(len(parts)) + ''.join(number(p) for p in parts) + number(int(l[2], 16)))
    return ''.join(out)
forbidden = []
for line in read(HB, 'ms-use/IndicShapingInvalidCluster.txt').split('\n'):
    s = line.split('#')[0].split(';')[0].split()
    if s: forbidden.append([int(x, 16) for x in s])
forbidden = sorted(f for f in forbidden if not any(g != f and f[:len(g)] == g for g in forbidden))

# --- grammars of syllables: regular expressions, of which the longest that fits counts, and of these the first
def machine(name):
    text = read(HB, f'hb-ot-shaper-{name}-machine.rl')
    text = re.sub(r'#.*', '', '\n'.join(re.findall(r'%%\{(.*?)\}%%', text, re.S)))
    letters = {m[1]: int(m[2]) for m in re.finditer(r'export (\w+)\s*= (\d+);', text)}
    rules = {m[1]: m[2] for m in re.finditer(r'^(\w+)\s*=\s*([^;]*);', re.sub(r'export .*?;', '', text), re.M)}
    main = [(m[1].strip(), m[2]) for m in re.finditer(r'(\S[^;{}]*?)\s*=>\s*\{ found_syllable \((\w+)\);[^}]*\};', text[text.index('|*') + 2:])]
    alphabet = sorted(set(letters.values()))
    step = [[]]; empty = [[]]
    def node(): step.append([]); empty.append([]); return len(step) - 1
    def parse(tokens):
        def either():
            a, b = then()
            while tokens and tokens[0] == '|':
                tokens.pop(0); c, d = then(); s, e = node(), node()
                empty[s] += [a, c]; empty[b].append(e); empty[d].append(e); a, b = s, e
            return a, b
        def then():
            a, b = many()
            while tokens and tokens[0] not in '|)':
                if tokens[0] == '.': tokens.pop(0)
                c, d = many(); empty[b].append(c); b = d
            return a, b
        def many():
            a, b = one()
            while tokens and tokens[0] in ('*', '+', '?'):
                op = tokens.pop(0); s, e = node(), node(); empty[s].append(a); empty[b].append(e)
                if op != '+': empty[s].append(e)
                if op != '?': empty[b].append(a)
                a, b = s, e
            return a, b
        def one():
            t = tokens.pop(0)
            if t == '(': r = either(); assert tokens.pop(0) == ')'; return r
            if t in rules: return parse(re.findall(r'\w+|[|.()*+?]', rules[t]))
            s, e = node(), node(); step[s].append((None if t == 'any' else letters[t], e)); return s, e
        r = either()
        return r
    ends = {}
    for i, (rule, kind) in enumerate(main):
        a, b = parse(re.findall(r'\w+|[|.()*+?]', rule)); empty[0].append(a); ends[b] = i
    def closed(states):
        seen = set(states); todo = list(states)
        while todo:
            for t in empty[todo.pop()]:
                if t not in seen: seen.add(t); todo.append(t)
        return frozenset(seen)
    start = closed([0]); index = {start: 0}; order = [start]; table = []; accept = []
    for s in order:
        accept.append(min((ends[x] for x in s if x in ends), default=-1)); row = []
        for letter in [-1] + alphabet:
            to = closed({e for x in s for v, e in step[x] if v is None or v == letter})
            if to and to not in index: index[to] = len(order); order.append(to)
            row.append(index[to] if to else -1)
        table.append(row)
    kinds = list(dict.fromkeys(k for r, k in main))
    accept = [-1 if a < 0 else kinds.index(main[a][1]) for a in accept]
    group = accept
    while True:
        keys = [(group[i], tuple(-1 if t < 0 else group[t] for t in table[i])) for i in range(len(table))]
        ids = {}; fresh = [ids.setdefault(k, len(ids)) for k in keys]
        if len(ids) == len(set(group)) and group != accept: break
        done = len(ids) == len(set(group)); group = fresh
        if done: break
    size = max(group) + 1; small = [None] * size
    for i, g in enumerate(group):
        if small[g] is None: small[g] = (accept[i], [0 if t < 0 else group[t] + 1 for t in table[i]])
    assert group[0] == 0
    columns = [alphabet.index(v) + 1 if v in alphabet else 0 for v in range(max(alphabet) + 1)]
    out = number(len(alphabet) + 1) + number(len(columns)) + ''.join(number(c) for c in columns) + number(size)
    for a, row in small: out += number(a + 1) + ''.join(number(t) for t in row)
    print(name, size, 'states', len(out), 'characters', kinds)
    return out

version = re.search(r'Scripts-([\d.]+)\.txt', read(UCD, 'Scripts.txt'))[1]
harfbuzz = re.search(r'HB_VERSION_STRING "([^"]+)"', read(HB, 'hb-version.h'))[1]
unicode = f'''Written by {{@code tools/gen-unicode.py}} from Unicode {version}.
 * Copyright (c) 1991-2026 Unicode, Inc., Unicode License v3, see {{@code licenses/unicode.txt}}.'''
def write(name, comment, constants):
    b = f'package com.calpano.fontengine;\n\n/**\n * {comment}\n */\nfinal class {name} {{\n\n    private {name}() {{\n    }}\n'
    for doc, key, value in constants:
        b += f'\n    /** {doc} */\n    static final String {key} = {literal(value)};\n'
    open(OUT + name + '.java', 'w').write(b + '}\n')
    print(name, {k: len(v) for _, k, v in constants})

write('UnicodeData', unicode + '\n * Numbers are in base 64, as {@link Digits} reads them.', [
    ('Runs of characters: how many, and the general category, as in {@link Unicode}.', 'CATEGORIES', runs(category)),
    ('Runs of characters: how many, and the combining class.', 'CLASSES', runs(combining)),
    ('Runs of characters: how many, and the script, from 1; 0 for those of several scripts.', 'SCRIPTS', runs(script)),
    ('Runs of characters: how many, and the direction, as in {@link Bidi}.', 'DIRECTIONS', runs(bidi)),
    ('Runs of characters: how many, and 1 for pictures that can be joined.', 'PICTURES', runs(picture)),
    ('Runs of characters: how many, and how they stand in vertical text, as in {@link Vertical}.', 'ORIENTATIONS', runs(upright)),
    ('How far the next character is, twice, and 1 more if its parts are composed to it again; how far its first part is '
     'from the last one;\n     * and its second part, or 0.', 'PAIRS', pairs),
    ('How far the next character is, and its mirror image from there.', 'MIRRORED', mirrored),
    ('How far the next bracket is, twice, and 1 more if it opens; and the other one of the pair from there.', 'BRACKETS', brackets)])
write('ShapingData', f'''Written by {{@code tools/gen-unicode.py}} from Unicode {version} and HarfBuzz {harfbuzz}.
 * Copyright (c) 1991-2026 Unicode, Inc., Unicode License v3, see {{@code licenses/unicode.txt}}; HarfBuzz has its license in
 * {{@code licenses/harfbuzz.txt}}, see {{@code CREDITS.txt}}. Numbers are in base 64, as {{@link Digits}} reads them.''', [
    ('Runs of characters: how many, and how they join, as in {@link ArabicShaper}.', 'JOINING', runs(joining)),
    ('For each character from U+0621 on: its initial, medial, final and isolated form, or 0.', 'FORMS', ''.join(number(x) for f in forms for x in f)),
    ('Ligatures of three letters: how many parts, these, and the ligature.', 'TRIPLES', ligatures('ligature_3_table')),
    ('Ligatures of two letters, likewise.', 'DOUBLES', ligatures('ligature_table')),
    ('Ligatures of two marks, likewise.', 'MARKS', ligatures('ligature_mark_table')),
    ('Runs of characters: how many, and the category, and 256 times the position, as in {@link IndicShaper}.', 'INDIC', runs(indic)),
    ('Runs of characters: how many, and the category, as in {@link UniversalShaper}.', 'UNIVERSAL', runs(use)),
    ('Vowels that look like others, and are kept apart: how many characters, and these.', 'FORBIDDEN', ''.join(number(len(f)) + ''.join(number(x) for x in f) for f in forbidden)),
    *(('The syllables that {@link %s} knows, for {@link Syllables}.' % c, c[:-6].upper() + '_SYLLABLES', machine(m)) for m, c in
      (('indic', 'IndicShaper'), ('khmer', 'KhmerShaper'), ('myanmar', 'MyanmarShaper'), ('use', 'UniversalShaper')))])

# --- scripts
hb = {m[1]: re.sub(r"[', ]", '', m[2]) for m in re.finditer(r"(HB_SCRIPT_\w+)\s*= HB_TAG \(([^)]*)\)", read(HB, 'hb-script-list.h'))}
directions = read(HB, 'hb-common.cc'); directions = directions[directions.index('\nhb_script_get_horizontal_direction ('):]
left, both = directions.split('return HB_DIRECTION_RTL;')[:2]; both = both.split('return HB_DIRECTION_INVALID;')[0]
left, both = ({hb[x] for x in re.findall(r'case (HB_SCRIPT_\w+):', part)} for part in (left, both))
special = {'Hira': 'kana', 'Laoo': 'lao ', 'Yiii': 'yi  ', 'Nkoo': 'nko ', 'Vaii': 'vai '}
newer = {hb[m[1]]: re.sub(r"[', ]", '', m[2]) for m in re.finditer(r"case (HB_SCRIPT_\w+):\s*return HB_TAG\(([^)]*2')\)", read(HB, 'hb-ot-tag.cc'))}
lines = []
for s in scripts:
    args = [f'"{special.get(s, s[0].lower() + s[1:])}"', f'"{newer[s]}"' if s in newer else 'null', 'Way.' + ('LEFTWARDS' if s in left else 'ANY' if s in both else 'RIGHTWARDS')]
    if args[1:] == ['null', 'Way.RIGHTWARDS']: args = args[:1]
    lines.append(f'    {names[s].upper()}({", ".join(args)})')
open(OUT + 'Script.java', 'w').write(f'''package com.calpano.fontengine;

/**
 * All scripts of Unicode.
 * {unicode}
 */
public enum Script {{
''' + ',\n'.join(lines) + ''';

    /** In which direction a script is written. */
    enum Way {
        RIGHTWARDS, LEFTWARDS, ANY
    }

    private final String tag;
    private final String newer;
    private final Way way;

    Script(String tag) {
        this(tag, null, Way.RIGHTWARDS);
    }

    Script(String tag, String newer, Way way) {
        this.tag = tag;
        this.newer = newer;
        this.way = way;
    }

    /** As OpenType calls it. */
    public String tag() {
        return tag;
    }

    /** Whether it is written from right to left. */
    public boolean isRightToLeft() {
        return way == Way.LEFTWARDS;
    }

    Way way() {
        return way;
    }

    /** What rules for this script can be listed under in a font, the best first: some scripts got new rules later. */
    String[] tags() {
        return newer == null ? new String[]{tag}
                : this == MYANMAR ? new String[]{newer, tag} : new String[]{newer.substring(0, 3) + "3", newer, tag};
    }
}
''')
print(len(scripts), 'scripts', n, 'pairs')
