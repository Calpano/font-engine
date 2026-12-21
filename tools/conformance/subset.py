#!/usr/bin/env -S uv run --no-project --with uharfbuzz --with opentype-sanitizer python
"""Checks smaller fonts made by font-engine: subset.py <fonts.json of cloudeurope.eu> <work folder> <font folder>...
With `scripts` instead of the first file, the texts are by chance, in all scripts that a font has, and those of East Asia also vertical.

HarfBuzz shapes the same texts with the whole font and the smaller one, at three places on the axes: clusters, positions and
outlines have to be the same. OTS, which browsers check fonts with, has to accept each file.
"""
import collections, glob, json, os, random, subprocess, sys, time, unicodedata
from concurrent.futures import ProcessPoolExecutor
import ots, uharfbuzz as hb
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, '../..'); sys.path.insert(0, HERE)
from compare import Pen, segments, same, texts
from scripts import face, fonts as fonts_in, random_texts

KINDS = [('', {}), ('smcp,onum,ss01', {'smcp': True, 'onum': True, 'ss01': True}), ('*', {'smcp': True, 'salt': True, 'frac': True, 'zero': True})]


def check(job):
    out, path, features, rows = job; name = os.path.basename(path) + ' [' + features + ']'; bad = []; n = 0
    if not os.path.exists(out): return [(name, 'not written')], 0, 0, 0
    r = ots.sanitize(out, os.devnull, capture_output=True)
    if r.returncode and not ots.sanitize(path.partition('#')[0], os.devnull, capture_output=True).returncode: bad.append((name, 'OTS', (r.stderr or r.stdout or b'').decode()[:300].replace('\n', ' ')))
    faces = [face(path), face(out)]
    axes = faces[0].axis_infos; rnd = random.Random(path)
    if [(a.tag, a.min_value, a.max_value) for a in axes] != [(a.tag, a.min_value, a.max_value) for a in faces[1].axis_infos]: return bad + [(name, 'axes')], 0, 0, 0
    for place in [{}] + ([{a.tag: rnd.uniform(a.min_value, a.max_value) for a in axes}, {a.tag: a.max_value for a in axes}] if axes else []):
        fonts = [hb.Font(f) for f in faces]; drawn = {}
        for f in fonts: f.set_variations(place)
        for lang, text in rows:
            got = []
            for f in fonts:
                b = hb.Buffer(); b.add_str(text)
                if lang == 'ttb': b.direction = 'ttb'
                elif lang: b.direction = 'ltr'
                else: b.flags = hb.BufferFlags.BOT
                b.guess_segment_properties(); b.language = 'ja' if lang == 'ttb' else lang or 'en'
                hb.shape(f, b, dict(KINDS)[features]); got.append(list(zip(b.glyph_infos, b.glyph_positions)))
            n += 1
            sides = [[(i.cluster, p.x_advance, p.y_advance, p.x_offset, p.y_offset) for i, p in g] for g in got]
            if sides[0] != sides[1]:
                k = next((k for k, (x, y) in enumerate(zip(*sides)) if x != y), min(map(len, sides)))
                bad.append((name, 'positions' if len(sides[0]) == len(sides[1]) else 'glyphs', place, lang, repr(text[max(0, k - 4):k + 6]), sides[0][k:k + 2], sides[1][k:k + 2])); continue
            for (i, _), (j, _) in zip(*got):
                pair = i.codepoint, j.codepoint
                if pair not in drawn:
                    pens = [Pen(), Pen()]
                    for f, g, pen in zip(fonts, pair, pens): f.draw_glyph_with_pen(g, pen)
                    drawn[pair] = same(segments(pens[0].p), segments(pens[1].p))
                    if not drawn[pair]: bad.append((name, 'outline', place, pair))
    return bad, n, os.path.getsize(path.partition('#')[0]), os.path.getsize(out)


if __name__ == '__main__':
    start = time.time(); all_scripts = sys.argv[1] == 'scripts'; data = {'languages': [], 'chars': ''} if all_scripts else json.load(open(sys.argv[1])); work = os.path.abspath(sys.argv[2]); os.makedirs(work, exist_ok=True)
    every = [] if all_scripts else texts(data); chance = random.Random(4); langs = [l['code'] for l in data['languages']]; jobs = []
    paths = fonts_in(sys.argv[3:])
    if os.environ.get('APPLE'): paths = [p for p in paths if {'morx', 'mort', 'kerx', 'kern'} & set(face(p).table_tags)]
    for f in glob.glob(work + '/*.font'): os.remove(f)
    with open(work + '/jobs.tsv', 'w') as f:
        for i, path in enumerate(paths):
            some = {} if all_scripts else {langs[(i + k) % len(langs)] for k in (0, 7, 13)}
            rows = [(l, t) for l, t in every[:len(langs) * 5] if l in some] + [r for r in every if r[1].startswith(('office', 'AVATAR', '->', 'íj'))]
            if all_scripts:
                rows = [r for t, o, _ in random_texts(path, chance, 12) for r in ([('', t), ('ttb', t)] if o.get('script') in ('Hani', 'Hira', 'Kana', 'Hang', 'Bopo', 'Yiii') else [('', t)])] if 'head' in face(path).table_tags else []
                if not rows: continue
            with open(f'{work}/{i}.txt', 'w', encoding='utf8') as t: t.write(' '.join(t for _, t in rows))
            out = f'{work}/{i}.font'; features = KINDS[i % 3][0]
            jobs.append((out, path, features, rows)); f.write('\t'.join((out, path, f'{work}/{i}.txt', features)) + '\n')
    t = time.time(); cp = ':'.join([ROOT + '/font-engine/target/classes', ROOT + '/font-engine/target/test-classes', *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/vector-shapes-api-*SNAPSHOT.jar'))])
    print(subprocess.run(['java', '-Xmx6g', '-cp', cp, 'com.calpano.fontengine.SubsetFiles', work + '/jobs.tsv'], check=True, capture_output=True, text=True).stdout[:3000])
    java = time.time() - t; kinds = collections.defaultdict(set); total = before = after = 0
    with ProcessPoolExecutor() as pool:
        for bad, n, a, b in pool.map(check, jobs, chunksize=2):
            total += n; before += a; after += b
            for x in bad:
                if len(kinds[x[1]]) < 6 and x[0] not in kinds[x[1]]: print(*x, sep=' | ')
                kinds[x[1]].add(x[0])
    print(f'{len(jobs)} fonts, {total} texts, {before // 1000} kB to {after // 1000} kB; fonts with differences:', {k: len(v) for k, v in kinds.items()} or 'none', f'java {java:.0f} s, all {time.time() - start:.0f} s')
    sys.exit(bool(kinds))
