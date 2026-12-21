#!/usr/bin/env -S uv run --no-project --with fonttools --with uharfbuzz python
"""Writes two small fonts with Apple's tables for shaping, made here from nothing, and what HarfBuzz makes of them:
gen-apple-fixtures.py. apple.ttf has the newer tables, morx, kerx, ankr, feat, trak and STAT, apple-old.ttf has mort and kern."""
import os
from struct import pack
import uharfbuzz as hb
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import newTable
T = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/test/resources/fonts')
CHARS = {'a': 'a', 'b': 'b', 'c': 'c', 'd': 'd', 'e': 'e', 'f': 'f', 'g': 'g', 'h': 'h', 'i': 'i', 'j': 'j', 'acute': '\u0301', 'space': ' ', 'alef': 'א', 'bet': 'ב', 'han': '東'}
ORDER = ['.notdef', *CHARS, 'c.small', 'd.before_e', 'a_b', 'a_b_c', 'added', 'unused']
N = len(ORDER); ID = {g: i for i, g in enumerate(ORDER)}
u16 = lambda *v: pack(f'>{len(v)}H', *(x & 0xFFFF for x in v)); u32 = lambda *v: pack(f'>{len(v)}I', *v)
pad = lambda b: b + bytes(-len(b) % 4)


def lookup(values, usual=0):
    """A lookup of format 6, single glyphs, or of format 8 if glyphs without a value need one."""
    if usual: return u16(8, 0, N, *(values.get(g, usual) for g in ORDER))
    items = sorted((ID[g], v) for g, v in values.items())
    return u16(6, 4, len(items), 0, 0, 0) + b''.join(u16(*i) for i in items) + u16(0xFFFF, 0xFFFF)


def machine(classes, states, entries, *extras):
    """A state machine with 32 bit offsets. Classes from 4 on; states are rows of entries; extras are blocks with an offset each."""
    rows = b''.join(u16(*s) for s in states); blocks = [pad(lookup(classes, 1)), pad(rows), pad(b''.join(u16(*e) for e in entries)), *map(pad, extras)]
    at = 4 + 4 * len(blocks); head = u32(len(states[0]))
    for b in blocks: head += u32(at); at += len(b)
    return head + b''.join(blocks)


def old_machine(classes, states, entries, *extras):
    """The same with 16 bit offsets, and states as offsets. An extra is a function of where it begins."""
    n = len(states[0]); size = 8 + 2 * len(extras); names = bytes(classes.get(g, 1) for g in ORDER); table = pad(u16(0, N) + names); at = size + len(table)
    rows = pad(b''.join(bytes(s) for s in states)); to = at + len(rows); end = to + len(pad(b'\0' * 2 * sum(map(len, entries)))); places = []; more = b''
    for e in extras: places.append(end + len(more)); more += pad(e(places[-1]))
    data = b''.join(u16(at + n * e[0], *(v(places) if callable(v) else v for v in e[1:])) for e in entries)
    return u16(n, size, at, to, *places) + table + rows + pad(data) + more


# of each: classes 0 end, 1 other, 2 deleted, 3 end of line, then own; states 0 and 1 are starts
swap = ({'f': 4, 'g': 5}, [[0, 0, 0, 0, 1, 0]] * 2 + [[0, 0, 0, 0, 1, 2]], [(0, 0), (2, 0x8000), (0, 0x2001)])
CONTEXT = ({'d': 4, 'e': 5}, [[0, 0, 0, 0, 1, 0]] * 2 + [[0, 0, 0, 0, 1, 2]])
LIGATURES = ({'a': 4, 'b': 5, 'c': 6}, [[0, 0, 0, 0, 1, 0, 0]] * 2 + [[0, 0, 0, 0, 1, 2, 0], [3, 3, 3, 3, 3, 3, 4]])
ALONE = {'acute': 0}


def component(glyph, to): return (to - ID[glyph]) & 0x3FFFFFFF


def actions(base):
    """For a b, and for a b c: the last glyph first. The components are 0 or 1 each, from the place base on."""
    LAST = 0x80000000
    return u32(component('b', base + 1), component('a', base) | LAST, component('c', base + 2), component('b', base + 1), component('a', base) | LAST)


def chain(parts, wide):
    settings = [(1, 2, 2, 0xFFFFFFFF), (1, 3, 0, 0xFFFFFFFD), (37, 1, 4, 0xFFFFFFFF), (0, 1, 0, 0xFFFFFFFF)]; body = b''.join(u16(t, s) + u32(on, off) for t, s, on, off in settings)
    for kind, coverage, flags, data in parts: data = pad(data); body += (u32(12 + len(data), coverage << 24 | kind, flags) if wide else u16(8 + len(data), coverage << 8 | kind) + u32(flags)) + data
    return (u16(2, 0) + u32(1, 3, 16 + len(body), len(settings), len(parts)) if wide else u32(0x10000, 1, 3, 12 + len(body)) + u16(len(settings), len(parts))) + body


def new_morx():
    contextual = machine(*CONTEXT, [(0, 0, 0xFFFF, 0xFFFF), (2, 0x8000, 0xFFFF, 0xFFFF), (0, 0, 0, 0xFFFF)], u32(4) + lookup({'d': ID['d.before_e']}))
    ligatures = machine(*LIGATURES, [(0, 0, 0), (2, 0x8000, 0), (3, 0x8000, 0), (0, 0x6000, 0), (0, 0xA000, 2)], actions(0), u16(0, 0, 1), u16(ID['a_b'], ID['a_b_c']))
    insertion = machine({'h': 4}, [[0, 0, 0, 0, 1]] * 2, [(0, 0, 0xFFFF, 0xFFFF), (0, 0x0020, 0, 0xFFFF)], u16(ID['added']))
    return chain([(0, 0x20, 1, machine(*swap)), (1, 0x20, 1, contextual), (2, 0x20, 2, ligatures), (4, 0x20, 4, lookup({'c': ID['c.small']})), (5, 0x20, 1, insertion)], True)


def old_mort():
    contextual = old_machine(*CONTEXT, [(0, 0, 0, 0), (2, 0x8000, 0, 0), (0, 0, lambda p: p[0] // 2 - ID['d'], 0)], lambda at: u16(ID['d.before_e']))
    def with_places(components):
        LAST = 0x80000000; words = [('b', 1), ('a', 0, LAST), ('c', 2), ('b', 1), ('a', 0, LAST)]
        return u32(*(((components // 2 + i - ID[g]) & 0x3FFFFFFF) | (last[0] if last else 0) for g, i, *last in words))
    ligatures = old_machine(*LIGATURES, [(0, 0), (2, 0x8000), (3, 0x8000), (0, lambda p: 0x4000 | p[0]), (0, lambda p: 0x8000 | p[0] + 8)],
                            lambda at: with_places(at + 20), lambda at: u16(at + 8, 0, 2, 0), lambda at: u16(ID['a_b'], ID['a_b_c']))
    return chain([(0, 0x20, 1, old_machine(*swap)), (1, 0x20, 1, contextual), (2, 0x20, 2, ligatures), (4, 0x20, 4, lookup({'c': ID['c.small']}))], False)


KERN = ({'e': 4, 'i': 5}, [[0, 0, 0, 0, 1, 0]] * 2 + [[0, 0, 0, 0, 1, 2]])
pairs = lambda *p: b''.join(u16(ID[a], ID[b], v) for a, b, v in sorted(p, key=lambda p: (ID[p[0]], ID[p[1]])))


def new_kerx():
    first = u32(3, 12, 1, 6) + pairs(('b', 'b', -40), ('i', 'a', 30), ('alef', 'bet', -70)) + u16(0xFFFF, 0xFFFF, 0)
    walk = machine(*KERN, [(0, 0, 0xFFFF), (2, 0x8000, 0xFFFF), (0, 0x8000, 0)], u16(-60, 21))
    raised = machine({'g': 4, 'j': 5}, KERN[1], [(0, 0, 0xFFFF), (2, 0x8000, 0xFFFF), (0, 0x8000, 0)], u16(80, 1))
    left = pad(lookup({'j': 2})); right = pad(lookup({'b': 1})); classes = u32(4, 28, 28 + len(left), 28 + len(left) + len(right)) + left + right + u16(0, 0, 0, -90)
    marks = machine({'a': 4, 'a_b': 4, 'acute': 5}, KERN[1][:2] + [[0, 0, 2, 0, 1, 2]], [(0, 0, 0xFFFF), (2, 0x8000, 0xFFFF), (2, 0, 0)])
    at = len(marks); n = int.from_bytes(marks[:4], 'big'); head = [int.from_bytes(marks[i:i + 4], 'big') + 4 for i in (4, 8, 12)]
    attach = u32(n, *head, 1 << 30 | at + 4) + marks[16:] + u16(0, 0)
    rows = pad(lookup({'c': 2})); columns = pad(lookup({'c': 1, 'i': 1})); table = u32(0) + u16(2, 2) + u32(36, 36 + len(rows), 36 + len(rows) + len(columns), 0) + rows + columns + u16(0, 0, 0, -110)
    body = b''
    parts = [(0, 0, first), (1, 0, walk), (1, 0x40, raised), (2, 0, classes), (4, 0, attach), (6, 0, table), (0, 0x80, u32(1, 6, 0, 0) + pairs(('han', 'han', -120)) + u16(0xFFFF, 0xFFFF, 0))]
    for kind, coverage, data in parts: data = pad(data); body += u32(12 + len(data), coverage << 24 | kind, 0) + data
    return u16(2, 0) + u32(len(parts)) + body


def old_kern():
    first = u16(2, 12, 1, 0) + pairs(('b', 'b', -40), ('alef', 'bet', -70))
    walk = lambda classes, *v: old_machine(classes, KERN[1], [(0, 0), (2, 0x8000), (0, lambda p: 0x8000 | p[0])], lambda at: u16(*v))
    left = pad(u16(ID['j'], 1, 0)); right = pad(u16(ID['b'], 1, 2)); at = 16 + len(left) + len(right)
    left = pad(u16(ID['j'], 1, at + 4)); classes = u16(4, 16, 16 + len(left), at) + left + right + u16(0, 0, 0, -90)
    small = u16(N) + bytes([2, 2, 2, 0]) + u16(0, -110) + bytes(g == 'c' for g in ORDER) + bytes(g in 'ci' for g in ORDER) + bytes([0, 0, 0, 1])
    body = b''; parts = [(0, 0, first), (1, 0, walk(KERN[0], -60, 21)), (1, 0x40, walk({'g': 4, 'j': 5}, 80, 1)), (2, 0, classes), (3, 0, small)]
    for kind, coverage, data in parts: data = pad(data); body += u32(8 + len(data)) + u16(coverage << 8 | kind, 0) + data
    return u32(0x10000, len(parts)) + body


def ankr():
    points = {'a': (250, 500), 'a_b': (150, 700), 'acute': (100, 600)}; names = list(points); table = pad(lookup({g: 8 * i for i, g in enumerate(names)}, 0))
    return u16(0, 0) + u32(12, 12 + len(table)) + table + b''.join(u32(1) + u16(*points[g]) for g in names)


def trak():
    line = lambda at: u16(1, 2) + u32(at + 16) + u32(0) + u16(256, at + 24) + u32(9 << 16, 24 << 16) + u16(30, -30)
    return u32(0x10000) + u16(0, 12, 40, 0) + line(12) + line(40)


def build(name, tables):
    glyphs = {}
    for i, g in enumerate(ORDER):
        pen = TTGlyphPen(None); low, high, wide = (550, 650, 200) if g == 'acute' else (0, 300 + 20 * i, 400)
        if g != 'space': pen.moveTo((50, low)); [pen.lineTo(p) for p in ((50, high), (wide - 50, high), (wide - 50, low))]; pen.closePath()
        glyphs[g] = pen.glyph()
    b = FontBuilder(1000); b.setupGlyphOrder(ORDER); b.setupCharacterMap({ord(c): g for g, c in CHARS.items()}); b.setupGlyf(glyphs); b.font.recalcTimestamp = False
    b.setupHorizontalMetrics({g: (0 if g == 'acute' else 500 + 10 * i, 0 if g == 'space' else 50) for i, g in enumerate(ORDER)}); b.setupHorizontalHeader(ascent=800, descent=-200)
    b.setupNameTable({'familyName': 'Test ' + name}); b.setupOS2(); b.setupPost(); b.font['head'].created = b.font['head'].modified = 0
    if 'trak' in tables: b.setupFvar([('wght', 400, 400, 700, 'Weight')], []); b.setupGvar({}); b.setupStat([{'tag': 'wght', 'name': 'Weight', 'values': [{'value': 400, 'name': 'Regular'}]}])
    for tag, data in tables.items(): b.font[tag] = t = newTable('zzzz'); t.data = data; t.tableTag = tag
    b.save(f'{T}/{name}.ttf')


feat = u32(0x10000) + u16(2, 0) + u32(0) + u16(1, 2) + u32(36) + u16(0, 256, 37, 1) + u32(44) + u16(0x8000, 256) + u16(2, 256, 3, 256, 1, 256)
build('apple', {'morx': new_morx(), 'kerx': new_kerx(), 'ankr': ankr(), 'feat': feat, 'trak': trak()})
build('apple-old', {'mort': old_mort(), 'kern': old_kern(), 'feat': feat})
TEXTS = [('en', t, *w) for t, *w in (['fg fga'], ['de dd ed'], ['ab abc abd ca'], ['cab', '+smcp'], ['abc ab', '-liga'], ['h ha'], ['bb ia ei'], ['gj gja'], ['jb'], ['a\u0301 ab\u0301 abc\u0301'], ['cc ci'], ['東東', 'ttb'])] + [('he', 'אב בא')]
with open(T + '/expected-apple.tsv', 'w', encoding='utf8') as out:
    out.write(f'# What HarfBuzz {hb.version_string()} says: font, language, text, then glyph,cluster,advance,dx,dy; and ttb if vertical, or a feature with + or -\n')
    for name in ('apple', 'apple-old'):
        font = hb.Font(hb.Face(hb.Blob.from_file_path(f'{T}/{name}.ttf')))
        for lang, text, *way in TEXTS:
            b = hb.Buffer(); b.add_str(text); b.flags = hb.BufferFlags.BOT
            if way == ['ttb']: b.direction = 'ttb'
            b.guess_segment_properties(); b.language = lang; hb.shape(font, b, {way[0][1:]: way[0][0] == '+'} if way and way != ['ttb'] else {}, shapers=['ot'])
            got = ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance - p.y_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions)); out.write('\t'.join([name + '.ttf', lang, text, got, *way]) + '\n')
            print(name, ascii(text), *way, ' '.join(f'{ORDER[i.codepoint]}:{p.x_advance - p.y_advance - (500 + 10 * i.codepoint) * (i.codepoint != ID["acute"])}' + (f'({p.x_offset},{p.y_offset})' if p.x_offset or p.y_offset else '') for i, p in zip(b.glyph_infos, b.glyph_positions)))
