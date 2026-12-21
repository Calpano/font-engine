#!/usr/bin/env -S uv run --no-project --with uharfbuzz python
"""Compares font-engine with HarfBuzz: compare.py <fonts.json of cloudeurope.eu> <work folder> <font folder>...

Glyphs, clusters and positions have to be the same, outlines the same up to 0.02 units. Positions that are off by one
or two units of the font are counted as "rounding", and do not fail.
"""
import collections, glob, json, os, random, re, subprocess, sys, time, unicodedata
from concurrent.futures import ProcessPoolExecutor
import uharfbuzz as hb

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, '../..')
EXTRA = ['office affine fjord afflict fi fl ffi ffl fb fh fk tt ft', 'AVATAR To Ty We Yo LT P. "A" 11 1/2 2024',
         '-> => != === <= >= www :: /* */ 0xFF', 'íj́ ÍJ́ x̌̂ q̣̇ ạ̈ o̧̊', 'soft\u00adhyphen zero\u200dwidth f\u200ci a\u00a0b']


def texts(data):
    rnd = random.Random(1); rows = []
    for l in data['languages']:
        for t in [l['sample'], l['specimen'], *l['texts'][1:3]]:
            t = re.sub(r'\s+', ' ', t)
            rows.append((l['code'], t))
        rows.append((l['code'], unicodedata.normalize('NFD', t)))
    rows += [('en', t) for t in EXTRA]
    chars = data['chars']
    for name in ('LATIN', 'GREEK', 'CYRILLIC'):
        own = [c for c in chars if unicodedata.name(c).startswith(name) or not c.isalpha() and c != 'ª']
        rows += [(rnd.choice(['en', 'bg', 'ro', 'nl', 'el']), ''.join(rnd.choice(own) for _ in range(80))) for _ in range(6)]
    return rows


def segments(parts):
    """Independent of where a contour starts, and without those that have no length."""
    out = []; at = start = (0, 0)
    for op, *p in parts:
        if op == 'M': at = start = p[0]
        elif op == 'Z':
            if max(abs(at[0] - start[0]), abs(at[1] - start[1])) > .02: out.append((at, start))
            at = start
        else:
            if any(q != at for q in p): out.append((at, *p))
            at = p[-1]
    return out


def same(a, b):
    if len(a) != len(b): return False
    near = lambda s, t: len(s) == len(t) and all(abs(p[0] - q[0]) <= .02 and abs(p[1] - q[1]) <= .02 for p, q in zip(s, t))
    if all(near(s, t) for s, t in zip(a, b)): return True
    rest = list(b)
    for s in a:
        k = next((i for i, t in enumerate(rest) if near(s, t)), None)
        if k is None: return False
        rest.pop(k)
    return True


def parsed(line):
    out = []
    for m in re.finditer(r'([MLQCZ])([^MLQCZ]*)', line):
        n = [float(x) for x in m[2].split()]
        out.append((m[1], *zip(n[::2], n[1::2])))
    return out


class Pen:
    def __init__(self): self.p = []
    def moveTo(self, a): self.p.append(('M', a))
    def lineTo(self, a): self.p.append(('L', a))
    def qCurveTo(self, *a): self.p.append(('Q', *a))
    def curveTo(self, *a): self.p.append(('C', *a))
    def closePath(self): self.p.append(('Z',))
    def endPath(self): pass


FACES = {}
def check(job):
    out, path, axes, rows, chars = job
    bad = []; lines = open(out, encoding='utf8').read().split('\n')
    name = os.path.basename(path) + (' ' + axes if axes else '')
    if any(l.startswith('ERROR') for l in lines): return [(name, 'error', '', [l for l in lines if l.startswith('ERROR')][0], '')], 0
    font = hb.Font(hb.Face(hb.Blob.from_file_path(path)))
    if axes: font.set_variations({a[:4]: float(a[5:]) for a in axes.split(',')})
    for (lang, text), line in zip(rows, lines):
        b = hb.Buffer(); b.add_str(text); b.direction = 'ltr'; b.guess_segment_properties(); b.language = lang
        hb.shape(font, b)
        want = ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions))
        if want != line:
            g, w = line.split(), want.split()
            k = next((i for i, (x, y) in enumerate(zip(g, w)) if x != y), min(len(g), len(w)))
            kind = 'glyphs' if [x.split(',')[0] for x in g] != [x.split(',')[0] for x in w] else 'clusters' if [x.split(',')[1] for x in g] != [x.split(',')[1] for x in w] else 'positions'
            if kind == 'positions':
                off = max(abs(int(p) - int(q)) for x, y in zip(g, w) for p, q in zip(x.split(',')[2:], y.split(',')[2:]))
                kind = 'rounding' if off <= 2 else f'positions off by {off}'
            c = int((w[k:] or w[-1:])[0].split(',')[1])
            bad.append((name, kind, lang + ' ' + repr(text[max(0, c - 3):c + 5]), ' '.join(g[max(0, k - 1):k + 2]), ' '.join(w[max(0, k - 1):k + 2])))
    for c, line in zip(chars, lines[len(rows):]):
        pen = Pen(); font.draw_glyph_with_pen(font.get_nominal_glyph(ord(c)) or 0, pen)
        if not same(segments(parsed(line)), segments(pen.p)): bad.append((name, 'outline', c, line[:80], str(pen.p[:3])))
    return bad, len(rows) + len(chars)


if __name__ == '__main__':
    start = time.time(); data = json.load(open(sys.argv[1])); work = os.path.abspath(sys.argv[2]); os.makedirs(work, exist_ok=True)
    rows = texts(data)
    with open(work + '/texts.tsv', 'w', encoding='utf8') as f:
        for r in rows: f.write('\t'.join(r) + '\n')
        f.write('OUTLINES\t' + data['chars'] + '\n')
    rnd = random.Random(2); jobs = []
    for path in sorted(p for d in sys.argv[3:] for e in ('ttf', 'otf') for p in glob.glob(d + '/**/*.' + e, recursive=True)):
        axes = hb.Face(hb.Blob.from_file_path(path)).axis_infos
        places = ['']
        if axes: places += [','.join(f'{a.tag}={round(rnd.uniform(a.min_value, a.max_value), 1)}' for a in axes) for _ in range(2)] + [','.join(f'{a.tag}={a.max_value}' for a in axes)]
        for p in places: jobs.append((f'{work}/{len(jobs)}.txt', path, p, rows, data['chars']))
    open(work + '/jobs.tsv', 'w').writelines('\t'.join(j[:3]) + f'\t{work}/texts.tsv\n' for j in jobs)
    t = time.time(); cp = ':'.join([ROOT + '/font-engine/target/classes', ROOT + '/font-engine/target/test-classes', *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/vector-shapes-api-*SNAPSHOT.jar'))])
    subprocess.run(['java', '-Xmx6g', '-cp', cp, 'com.calpano.fontengine.Dump', work + '/jobs.tsv'], check=True)
    java = time.time() - t; kinds = collections.Counter(); fonts = collections.defaultdict(set); shown = collections.Counter(); total = 0
    with ProcessPoolExecutor() as pool:
        for bad, n in pool.map(check, jobs, chunksize=2):
            total += n
            for b in bad:
                kinds[b[1]] += 1; fonts[b[1]].add(b[0])
                if shown[b[0], b[1]] < 1 and len([1 for k in shown if k[1] == b[1]]) < 12: shown[b[0], b[1]] += 1; print(*b, sep=' | ')
    print(f'{len(jobs)} fonts and places, {total} comparisons, {sum(kinds.values())} different', dict(kinds), {k: len(v) for k, v in fonts.items()}, f'java {java:.0f} s, all {time.time() - start:.0f} s, HarfBuzz {hb.version_string()}')
    sys.exit(any(k != 'rounding' for k in kinds))
