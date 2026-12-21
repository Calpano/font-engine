#!/usr/bin/env -S uv run --no-project --with uharfbuzz python
"""Compares whole lines with several scripts and directions: lines.py <work folder> <font folder>...

font-engine cuts a line into pieces of one script and one direction. HarfBuzz does not do that, so it gets the same pieces,
each with the text around it, and they are put into the order that is seen here. Every third line is vertical. The pieces are checked by unit tests.
"""
import collections, glob, itertools, os, random, subprocess, sys, time
import uharfbuzz as hb
from scripts import ROOT, TAGS, script_of

SCRIPTS = {v: k for k, v in TAGS.items() if k != 'Hira'}


def order(pieces):
    for level in range(max([p[2] for p in pieces], default=0), 0, -1):
        i = 0
        while i < len(pieces):
            end = i
            while end < len(pieces) and pieces[end][2] >= level: end += 1
            pieces[i:end] = pieces[i:end][::-1]; i = max(i, end) + 1
    return pieces


def shaped(font, text, language, pieces, middle):
    out = []; units = text.encode('utf-16-le'); at = lambda n: len(units[:2 * n].decode('utf-16-le'))
    for start, end, level, script, upright in order([(int(a), int(b), int(c), d, e == 'u') for a, b, c, d, e in (p.split(',') for p in pieces.split(';') if p)]):
        b = hb.Buffer(); a, z = at(start), at(end)
        b.add_codepoints([ord(c) for c in text], a, z - a); b.direction = 'ttb' if upright else 'rtl' if level & 1 else 'ltr'
        b.script = SCRIPTS.get(script, script.strip().title()); b.language = language
        if a == 0: b.flags = hb.BufferFlags.BOT
        hb.shape(font, b, shapers=['ot']); size = lambda n: len(text[:n].encode('utf-16-le')) // 2
        glyphs = [(i.codepoint, size(i.cluster), p.x_advance - p.y_advance, *((p.y_offset - middle, -p.x_offset) if middle is not None and not upright else (p.x_offset, p.y_offset))) for i, p in zip(b.glyph_infos, b.glyph_positions)]
        if upright and level & 1: glyphs = [g for _, group in reversed([(k, list(v)) for k, v in itertools.groupby(glyphs, lambda g: g[1])]) for g in group]
        out += [','.join(str(int(v)) for v in g) for g in glyphs]
    return ' '.join(out)


if __name__ == '__main__':
    start = time.time(); work = os.path.abspath(sys.argv[1]); os.makedirs(work, exist_ok=True); rnd = random.Random(5); jobs = []
    for path in sorted(p for d in sys.argv[2:] for e in ('ttf', 'otf') for p in glob.glob(d + '/**/*.' + e, recursive=True)):
        font = hb.Font(hb.Face(hb.Blob.from_file_path(path)))
        if {'morx', 'mort', 'kerx'} & set(font.face.table_tags) or 'head' not in font.face.table_tags: continue
        by = collections.defaultdict(list)
        for c in font.face.unicodes:
            if 0x20 <= c < 0xD800 and c not in (0x7F, 0x85, 0x2028, 0x2029) or c >= 0xE000: by[script_of(chr(c))].append(chr(c))
        pools = [v for v in by.values() if len(v) > 2] + [list('0123456789'), list(' .,()[]-/:%'), [chr(c) for c in (*range(0x202A, 0x202F), *range(0x2066, 0x206A), 0x200E, 0x200F)], list('abc אבג')]
        rows = []
        for _ in range(80): rows.append((rnd.choice(['en', 'ar', 'hi', 'ja', 'ur']), ''.join(''.join(rnd.choice(p) for _ in range(rnd.randint(1, 4))) for p in rnd.choices(pools, k=rnd.randint(1, 6)))[:14], rnd.choice(['BY_TEXT', 'LEFT_TO_RIGHT', 'RIGHT_TO_LEFT']) + (' VERTICAL' if len(rows) % 3 == 2 else '')))
        n = len(jobs); jobs.append((f'{work}/{n}.txt', path, rows))
        with open(f'{work}/{n}.tsv', 'w', encoding='utf8') as f: f.writelines('\t'.join(r) + '\n' for r in rows)
    open(work + '/jobs.tsv', 'w').writelines(f'{o}\t{p}\t\t{o[:-4]}.tsv\n' for o, p, _ in jobs)
    cp = ':'.join([ROOT + '/font-engine/target/classes', ROOT + '/font-engine/target/test-classes', *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/vector-shapes-api-*SNAPSHOT.jar'))])
    subprocess.run(['java', '-Xmx6g', '-cp', cp, 'com.calpano.fontengine.Dump', work + '/jobs.tsv'], check=True)
    bad = total = parts = 0
    for out, path, rows in jobs:
        font = hb.Font(hb.Face(hb.Blob.from_file_path(path)))
        for (language, text, way), line in zip(rows, open(out, encoding='utf8').read().split('\n')):
            total += 1; pieces, _, got = line.partition('\t'); parts += pieces.count(';')
            extents = font.get_font_extents('ltr')
            want = shaped(font, text, language, pieces, (extents.ascender + extents.descender) / 2 if way.endswith('VERTICAL') else None)
            if got != want:
                bad += 1
                if bad < 15: print(os.path.basename(path), ascii(text), pieces, got, want, sep=' | ')
    print(f'{len(jobs)} fonts, {total} lines in {parts} pieces, {bad} different, {time.time() - start:.0f} s')
    sys.exit(bad > 0)
