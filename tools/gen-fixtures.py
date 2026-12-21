#!/usr/bin/env -S uv run --no-project --with fonttools --with brotli --with uharfbuzz python
"""Writes the small fonts for the tests, and what HarfBuzz makes of them: gen-fixtures.py <cloudeurope.eu>"""
import glob, os, sys
import uharfbuzz as hb
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.ttLib.woff2 import WOFF2FlavorData
C = sys.argv[1]; T = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/test/resources/fonts'); os.makedirs(T, exist_ok=True)
CHARS = 'AVTWoefilfjıțșȚȘáéíÁÉêñößçkmnrstuvx .,-1234567890ΆάέωςΣ и́йЩщбвгдж' + '\u0301\u0302\u0323\u200c\u200d\u00ad'
def find(name): return glob.glob(C + '/.cache/**/' + name, recursive=True)[0]
def cut(src, out, features='*', chars=CHARS):
    o = subset.Options(); o.layout_features = [features]; o.name_IDs = ['*']; o.notdef_outline = True; o.hinting = False
    f = TTFont(find(src), recalcTimestamp=False); s = subset.Subsetter(o); s.populate(text=chars); s.subset(f); f.save(f'{T}/{out}')
    print(out, os.path.getsize(f'{T}/{out}'), '|', f['name'].getDebugName(0), '|', f['name'].getDebugName(13))
cut('Brygada1918-Italic[[]wght[]].ttf', 'variable.ttf'); cut('OpenRunde-Regular.otf', 'postscript.otf')
cut('Brygada1918[[]wght[]].ttf', 'other.ttf', chars='A QXZqyz€№')  # upright, with characters the others lack
f = TTFont(T + '/variable.ttf', recalcTimestamp=False); f.flavor = 'woff'; f.save(T + '/variable.woff')
f = TTFont(T + '/variable.ttf', recalcTimestamp=False); f.flavor = 'woff2'; f.flavorData = WOFF2FlavorData(transformedTables={'glyf', 'loca', 'hmtx'}); f.save(T + '/variable.woff2')
TEXTS = [('en', 'AVATAR fi ffi To, Te.'), ('ro', 'Țiști șase'), ('en', 'x\u0323\u0301 m\u0301\u0302 e\u0301 ñ'), ('el', 'Άάέως'), ('bg', 'Щи\u0301 бвгдж'), ('en', 'f\u200ci s\u00ads f\u200di'), ('en', '1234 ☃')]
with open(T + '/expected.tsv', 'w', encoding='utf8') as out:
    out.write(f'# What HarfBuzz {hb.version_string()} says: font, weight, language, text, then glyph,cluster,advance,dx,dy\n')
    for name in ('variable.ttf', 'postscript.otf'):
        for w in ((400, 550, 700) if name[0] == 'v' else (0,)):
            font = hb.Font(hb.Face(hb.Blob.from_file_path(f'{T}/{name}')))
            if w: font.set_variations({'wght': w})
            for lang, text in TEXTS:
                b = hb.Buffer(); b.add_str(text); b.direction = 'ltr'; b.guess_segment_properties(); b.language = lang; hb.shape(font, b)
                out.write('\t'.join([name, str(w), lang, text, ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions))]) + '\n')
