#!/usr/bin/env -S uv run --no-project --with fonttools --with pillow python
"""Compares color glyphs with how Chrome draws the same font: color.py <work folder> <font> [axes] [palette]

Needs mvn test-compile before. The environment variable CHROME says where Chrome is, if not at its place on a Mac.
Chrome does not know glyphs that are SVG: REFERENCE can name another font that looks the same, for Chrome only.

Prints how many cells differ, and writes ours.png, chrome.png and the cells that differ most to the work folder.
"""
import base64, glob, os, subprocess, sys
from fontTools.ttLib import TTFont
from PIL import Image, ImageChops

work, path = sys.argv[1:3]
axes = sys.argv[3] if len(sys.argv) > 3 else ''
palette = sys.argv[4] if len(sys.argv) > 4 else '0'
chrome = os.environ.get('CHROME', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..')
classpath = ':'.join([ROOT + '/font-engine/target/classes', ROOT + '/font-engine-svg/target/classes', ROOT + '/font-engine-svg/target/test-classes',
                      *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-*/*/vector-shapes-*SNAPSHOT.jar')),
                      *glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/portabletext/portable-text-*/*/portable-text-*SNAPSHOT.jar'))])
CELL, COLUMNS, MOST = 80, 20, 400
name = os.path.basename(path).rsplit('.', 1)[0] + (axes and '-' + axes.replace('=', '').replace(',', '-')) + ('' if palette == '0' else '-p' + palette)
work = os.path.join(work, name)
os.makedirs(work, exist_ok=True)
font = TTFont(path, lazy=True, fontNumber=0)
if 'COLR' in font:
    colr = font['COLR']
    colored = set(colr.ColorLayers) if colr.version == 0 else {r.BaseGlyph for r in colr.table.BaseGlyphList.BaseGlyphPaintRecord}
elif 'SVG ' in font: colored = {font.getGlyphName(g) for d in font['SVG '].docList for g in range(d.startGlyphID, d.endGlyphID + 1)}
elif 'sbix' in font: colored = {n for s in font['sbix'].strikes.values() for n, g in s.glyphs.items() if g.graphicType}
else: colored = {n for s in font['CBLC'].strikes for t in s.indexSubTables for n in t.names}
chars = [c for c, g in sorted(font.getBestCmap().items()) if g in colored]
chars = chars[::max(1, -(-len(chars) // MOST))]
with open(work + '/chars.txt', 'w') as f:
    f.write('\n'.join(map(chr, chars)))
subprocess.run(['java', '-cp', classpath, 'com.calpano.fontengine.svg.ColorSheet', path, axes, palette, work + '/chars.txt',
                str(COLUMNS), str(CELL), work + '/ours.svg'], check=True)
w, h = COLUMNS * CELL, -(-len(chars) // COLUMNS) * CELL
data = base64.b64encode(open(os.environ.get('REFERENCE', path), 'rb').read()).decode()
settings = ','.join('"%s" %s' % tuple(a.split('=')) for a in axes.split(',')) if axes else 'normal'
texts = ''.join('<text x="%s" y="%s">&#%d;</text>' % (i % COLUMNS * CELL + CELL * .15, (i // COLUMNS + .7) * CELL, c) for i, c in enumerate(chars))
style = '<style>@font-face{font-family:T;src:url(data:font/ttf;base64,%s)}@font-palette-values --p{font-family:T;base-palette:%s}' \
        'body{margin:0;background:#fff}text{font:%spx T;font-palette:--p;font-variation-settings:%s}</style>' % (data, palette, CELL * .6, settings)
pages = {'ours': open(work + '/ours.svg').read(), 'chrome': texts}
images = {}
for kind, content in pages.items():
    page = os.path.join(work, kind + '.html')
    with open(page, 'w') as f:
        f.write('<!DOCTYPE html><meta charset=utf-8>%s<svg style="display:block" xmlns="http://www.w3.org/2000/svg" width="%d" height="%d">%s</svg>'
                % (style, w, h, content))
    subprocess.run([chrome, '--headless=new', '--user-data-dir=' + work + '/profile', '--hide-scrollbars', '--no-first-run', '--virtual-time-budget=5000',
                    '--window-size=%d,%d' % (w, h), '--screenshot=' + os.path.join(work, kind + '.png'), 'file://' + page],
                   check=True, stderr=subprocess.DEVNULL, stdout=subprocess.DEVNULL, timeout=100)
    images[kind] = Image.open(os.path.join(work, kind + '.png')).convert('RGB')
difference = ImageChops.difference(images['ours'], images['chrome']).convert('L').point(lambda v: 255 if v > 48 else 0)
cells = []
for i, c in enumerate(chars):
    x, y = i % COLUMNS * CELL, i // COLUMNS * CELL
    box = (x, y, x + CELL, y + CELL)
    cells.append((difference.crop(box).histogram()[255] / CELL / CELL, c, box))
cells.sort(reverse=True)
bad = [c for c in cells if c[0] > .01]
print('%s: %d color glyphs, %d differ in more than 1%% of the cell' % (name, len(chars), len(bad)), flush=True)
sheet = Image.new('RGB', (12 * (CELL + 4), 4 * (2 * CELL + 8)), 'gray')
for i, (share, c, box) in enumerate(cells[:48]):
    x, y = i % 12 * (CELL + 4), i // 12 * (2 * CELL + 8)
    sheet.paste(images['ours'].crop(box), (x, y))
    sheet.paste(images['chrome'].crop(box), (x, y + CELL))
    if share > .01:
        print('  U+%04X %s %.1f%%' % (c, font.getBestCmap()[c], 100 * share))
sheet.save(work + '/worst.png')
