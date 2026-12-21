#!/usr/bin/env -S uv run --no-project --with uharfbuzz python
"""Compares font-engine with HarfBuzz for all scripts, one piece of text at a time:
scripts.py <work folder> <source folder of HarfBuzz> [<font folder>...]

The texts are those of HarfBuzz's own tests, and for the fonts in the folders, by chance: words of the characters that
the font has for its scripts; with VERTICAL=1, all these stand upright from top to bottom. Compile first, with run.sh or `mvn test-compile`.
"""
import collections, functools, glob, os, random, re, subprocess, sys, time
from concurrent.futures import ProcessPoolExecutor
import uharfbuzz as hb

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, '../..')
TAGS = {'Laoo': 'lao ', 'Yiii': 'yi  ', 'Nkoo': 'nko ', 'Vaii': 'vai ', 'Hira': 'kana', 'Zmth': 'math'}


def face(path):
    """A font; of a collection, the one with the number after a hash sign."""
    path, _, n = path.partition('#'); return hb.Face(hb.Blob.from_file_path(path), int(n or 0))


def fonts(folders):
    paths = sorted(p for d in folders for e in ('ttf', 'otf', 'ttc') for p in glob.glob(d + '/**/*.' + e, recursive=True))
    return [q for p in paths for q in ([f'{p}#{n}' for n in range(int.from_bytes(open(p, 'rb').read(12)[8:], 'big'))] if p.endswith('.ttc') else [p])]


def segment(text, options):
    b = hb.Buffer(); b.add_str(text); b.flags = hb.BufferFlags.BOT
    if options.get('direction'): b.direction = options['direction']
    if options.get('script'): b.script = options['script']
    b.guess_segment_properties(); b.language = options.get('language') or 'en'
    return b


def own_tests(folder):
    """For each font, the texts; those with options that font-engine does not have are left out."""
    jobs = collections.defaultdict(list); left = collections.Counter()
    for file in sorted(glob.glob(folder + '/test/shape/data/*/tests/*.tests')):
        for line in open(file, encoding='utf8'):
            line = line.strip()
            if not line or line[0] in '#@' or line.count(';') < 3: continue
            font, args, codes, _ = line.split(';', 3); options = {}; skip = None
            for name, _, value in [(m[1], 0, (m[2] or '').strip('"')) for m in re.finditer(r'--?([a-z][\w-]*)(?:[= ]("[^"]*"|[^-\s]\S*))?', args)]:
                if name in ('direction', 'script', 'language', 'variations', 'face-index'): options[name] = value
                elif name == 'features' and re.fullmatch(r'([+-]?\w{4}(=\d+)?,?)+', value): options['features'] = ','.join(f[1:5] + '=0' if f[0] == '-' else (f.lstrip('+') if '=' in f else f.lstrip('+') + '=1') for f in value.split(',') if f)
                elif name in ('no-glyph-names', 'ned', 'font-funcs', 'shaper', 'shapers', 'no-positions', 'no-clusters', 'bot', 'eot', 'show-extents', 'show-flags', 'remove-default-ignorables', 'single-par', 'unsafe-to-concat', 'font-size', 'font-ppem', 'font-ptem'): pass
                else: skip = name
                if name == 'font-ptem': skip = 'other sizes'
            if options.get('direction') in ('ttb', 't'): options['direction'] = 'ttb'
            if options.get('direction') in ('btt', 'b'): skip = 'from bottom to top'
            if options.get('direction') in ('l', 'r'): options['direction'] += 'tr' if options['direction'] == 'l' else 'tl'
            path = os.path.normpath(os.path.join(os.path.dirname(file), font.split('@')[0]))
            if path.endswith('.ttc'): path += '#' + options.pop('face-index', '0')
            if options.get('script') == 'Qaag': skip = 'Zawgyi'
            if not skip and not os.path.exists(path.partition('#')[0]): skip = 'no font'
            tables = set() if skip else set(face(path).table_tags)
            if not skip and not {'glyf', 'CFF ', 'CFF2', 'sbix'} & tables: skip = 'no outlines'
            if skip: left[skip] += 1; continue
            text = ''.join(chr(int(u, 16)) for u in re.findall(r'[Uu]?\+?([0-9A-Fa-f]+)', codes))
            if any(0xD800 <= ord(c) < 0xE000 for c in text) or not text or '\n' in text or '\t' in text or '\r' in text: left['text'] += 1; continue
            jobs[path, options.get('variations', '')].append((text, options, os.path.basename(file)))
    print('left out:', dict(left)); return jobs


@functools.cache
def script_of(c):
    b = hb.Buffer(); b.add_str(c); b.guess_segment_properties(); return b.script or 'Zyyy'


def emoji(rnd):
    """A picture, or a sequence that makes one: a flag, a key, a family, or people with a color of skin, a gender or a job."""
    skin = lambda: rnd.choice(['', chr(rnd.randint(0x1F3FB, 0x1F3FF))]); person = lambda: rnd.choice('👨👩🧑') + skin()
    return rnd.choice([
        lambda: ''.join(chr(0x1F1E6 + ord(c) - 65) for c in rnd.choice(['DE', 'FR', 'EU', 'JP', 'US', 'UN', 'XX', 'D', 'BRD'])), lambda: rnd.choice('0123456789#*') + rnd.choice(['\ufe0f\u20e3', '\u20e3', '']),
        lambda: '\u200d'.join(rnd.choice('👨👩👧👦') for _ in range(rnd.randint(2, 4))), lambda: person() + '\u200d' + rnd.choice(['💻', '🚀', '⚕\ufe0f', '🌾', '🦰', '🍳', '✈\ufe0f']),
        lambda: rnd.choice('🏃🏊👮🤷🧜') + skin() + rnd.choice(['', '\u200d♀\ufe0f', '\u200d♂\ufe0f', '\u200d♀']), lambda: person() + rnd.choice(['\u200d❤\ufe0f\u200d', '\u200d🤝\u200d', '\u200d❤\ufe0f\u200d💋\u200d']) + person(),
        lambda: rnd.choice(['🏳\ufe0f\u200d🌈', '🏴\u200d☠\ufe0f', '🏴\U000e0067\U000e0062\U000e0073\U000e0063\U000e0074\U000e007f', '👁\ufe0f\u200d🗨\ufe0f', '🐕\u200d🦺', '❤\ufe0f\u200d🔥']), lambda: chr(rnd.randint(0x1F600, 0x1F64F)), lambda: rnd.choice(['❤', '❤\ufe0f', '❤\ufe0e', '👍' + skin(), 'a', ' '])])()


def random_texts(path, rnd, count):
    font = hb.Font(face(path))
    by = collections.defaultdict(list)
    for c in sorted(font.face.unicodes):
        if not 0xD800 <= c < 0xE000: by[script_of(chr(c))].append(chr(c))
    marks = [c for c in by.get('Zinh', [])]; common = [c for c in by.get('Zyyy', []) if c > ' ']
    rows = []
    if 0x1F600 in font.face.unicodes: rows = [(''.join(emoji(rnd) for _ in range(rnd.randint(1, 3))), {}, 'random emoji') for _ in range(5 * count)]
    for script, own in by.items():
        if script in ('Zyyy', 'Zinh', 'Zzzz') or len(own) < 3: continue
        for _ in range(count):
            words = []
            for _ in range(rnd.randint(1, 6)):
                pool = [rnd.choice(own) for _ in range(rnd.choice([2, 4, 8, 20]))]
                word = [rnd.choice(pool if rnd.random() < .7 else own) for _ in range(rnd.randint(1, 9))]
                for extra, p in ((['\u200c', '\u200d'], .15), (marks, .1), (common, .1), (['\u25cc'], .03)):
                    if extra and rnd.random() < p: word.insert(rnd.randint(0, len(word)), rnd.choice(extra))
                words.append(''.join(word))
            text = ' '.join(words)
            text = text[:14]  # HarfBuzz numbers syllables from 1 to 15, and then forgets some dotted circles
            if not re.search('[\n\r\t\u2028\u2029\x85\x0b\x0c\x1c-\x1e]', text): rows.append((text, {'script': script}, 'random ' + script))
    return rows


def ties(font, axes, text, options, got, want):
    """Whether all differences are of one unit, where the exact position is halfway: HarfBuzz has only 24 bits to see that."""
    fine = hb.Font(font.face); fine.scale = (font.face.upem * 1024,) * 2
    if axes: fine.set_variations({a[:4]: float(a[5:]) for a in axes.split(',')})
    b = segment(text, options); hb.shape(fine, b, {f[:4]: int(f[5:]) for f in options.get('features', '').split(',') if f}, shapers=['ot'])
    for g, w, p in zip(got, want, b.glyph_positions):
        for x, y, exact in zip(g.split(',')[2:], w.split(',')[2:], (p.x_advance or p.y_advance, p.x_offset, p.y_offset)):
            if x != y and (abs(int(x) - int(y)) > 1 or abs(exact / 1024 % 1 - .5) > .002): return False
    return True


def check(job):
    out, path, axes, rows = job; name = os.path.basename(path) + (' ' + axes if axes else ''); bad = []
    lines = open(out, encoding='utf8').read().split('\n')
    if any(l.startswith('ERROR') for l in lines): return [(name, 'error', rows[0][2], [l for l in lines if l.startswith('ERROR')][0], '', '')], len(rows)
    font = hb.Font(face(path))
    if axes: font.set_variations({a[:4]: float(a[5:]) for a in axes.split(',')})
    for (text, options, test), line in zip(rows, lines):
        b = segment(text, options)
        try: hb.shape(font, b, {f[:4]: int(f[5:]) for f in options.get('features', '').split(',') if f}, shapers=['ot'])
        except MemoryError: bad.append((name, 'given up by HarfBuzz', test, repr(text[:20]), '', '', b.script)); continue
        at = [0]
        for c in text: at.append(at[-1] + (2 if ord(c) > 0xFFFF else 1))
        want = ' '.join(f'{i.codepoint},{at[i.cluster]},{p.x_advance or p.y_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions))
        if want == line: continue
        g, w = line.split(), want.split()
        k = next((i for i, (x, y) in enumerate(zip(g, w)) if x != y), min(len(g), len(w)))
        col = lambda l, n: [x.split(',')[n] for x in l]
        kind = 'glyphs' if col(g, 0) != col(w, 0) else 'clusters' if col(g, 1) != col(w, 1) else 'positions'
        if kind == 'positions' and ties(font, axes, text, options, g, w): kind = 'tie'
        bad.append((name, kind, test, ' '.join('%04X' % ord(c) for c in text) if len(text) < 14 else repr(text), ' '.join(g[max(0, k - 1):k + 4]), ' '.join(w[max(0, k - 1):k + 4]), b.script))
    return bad, len(rows)


if __name__ == '__main__':
    start = time.time(); work = os.path.abspath(sys.argv[1]); os.makedirs(work, exist_ok=True)
    jobs = [(p, v, r) for (p, v), r in own_tests(sys.argv[2]).items()]
    rnd = random.Random(int(os.environ.get('SEED', 3))); count = int(os.environ.get('COUNT', 60))
    for path in fonts(sys.argv[3:]):
        if os.environ.get('APPLE') and not {'morx', 'mort', 'kerx', 'trak', 'kern'} & set(face(path).table_tags): continue
        rows = random_texts(path, rnd, count)
        if os.environ.get('VERTICAL'): rows = [(t, {**o, 'direction': 'ttb'}, n) for t, o, n in rows]
        if rows: jobs.append((path, os.environ.get('VERTICAL') and face(path).axis_infos and ','.join(f'{a.tag}={round(rnd.uniform(a.min_value, a.max_value), 1)}' for a in face(path).axis_infos) or '', rows))
    todo = []; lines = []
    for n, (path, axes, rows) in enumerate(jobs):
        out = f'{work}/{n}.txt'; clean = ','.join(a.strip() for a in axes.split(','))
        with open(f'{work}/{n}.tsv', 'w', encoding='utf8') as f:
            for text, o, _ in rows:
                b = segment(text, o); s = b.script or 'Zyyy'
                f.write('\t'.join([o.get('language') or 'en', text, b.direction, TAGS.get(s, s.lower()), o.get('features', '')]) + '\n')
        todo.append((out, path, clean, rows)); lines.append(f'{out}\t{path}\t{clean}\t{work}/{n}.tsv\n')
    open(work + '/jobs.tsv', 'w').writelines(lines)
    cp = ':'.join([ROOT + '/font-engine/target/classes', ROOT + '/font-engine/target/test-classes', *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/vector-shapes-api-*SNAPSHOT.jar'))])
    subprocess.run(['java', '-Xmx6g', '-cp', cp, 'com.calpano.fontengine.Dump', work + '/jobs.tsv'], check=True)
    kinds = collections.Counter(); by = collections.Counter(); shown = collections.Counter(); total = 0; most = int(os.environ.get('SHOW', 40))
    with ProcessPoolExecutor() as pool, open(work + '/different.txt', 'w', encoding='utf8') as report:
        for bad, n in pool.map(check, todo, chunksize=2):
            total += n
            for b in bad:
                kinds[b[1]] += 1; by[b[6] if len(b) > 6 else '?', b[1]] += 1; report.write(' | '.join(map(str, b)) + '\n')
                if b[1] not in ('tie', 'given up by HarfBuzz') and shown[b[0], b[1]] < 1 and sum(shown.values()) < most: shown[b[0], b[1]] += 1; print(*b, sep=' | ')
    print(f'{len(todo)} fonts, {total} texts, {sum(kinds.values())} different', dict(kinds), dict(by.most_common(40)), f'{time.time() - start:.0f} s')
    sys.exit(any(k not in ('tie', 'given up by HarfBuzz') for k in kinds))
