#!/usr/bin/env -S uv run --no-project --with fonttools --with uharfbuzz python
"""Writes three small fonts with the table avar of version 2, in which axes depend on each other, and what HarfBuzz makes
of them: gen-avar-fixtures.py. Two are made here from nothing:
avar2-parametric.ttf varies only on the hidden axes XOPQ and XTRA, which wght and wdth move, also both together;
avar2-plain.ttf has no index map, is not at 0 by default, and is moved beyond the ends of its axes.
avar2-postscript.otf is a part of postscript-variable.otf, with kerning, whose only axis moves itself."""
import os
import uharfbuzz as hb
from fontTools import subset
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont, newTable
from fontTools.ttLib.tables import otTables
from fontTools.ttLib.tables.TupleVariation import TupleVariation
from fontTools.varLib import builder
T = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/test/resources/fonts')
NONE = 0xFFFFFFFF; PLAIN = {-1.0: -1.0, 0.0: 0.0, 1.0: 1.0}


def avar(font, regions, rows, indexes=None, segments={}):
    """Regions are {axis: (start, peak, end)}; a row has a change for each region, 1 being the whole length of an axis."""
    tags = [a.axisTag for a in font['fvar'].axes]; t = newTable('avar'); t.majorVersion = 2; t.minorVersion = 0
    t.segments = {tag: segments.get(tag, PLAIN) for tag in tags}
    t.table = otTables.avar(); t.table.Reserved = 0
    t.table.VarIdxMap = builder.buildDeltaSetIndexMap(indexes) if indexes else None
    data = builder.buildVarData(list(range(len(regions))), [[round(v * 16384) for v in r] for r in rows], optimize=False)
    t.table.VarStore = builder.buildVarStore(builder.buildVarRegionList(regions, tags), [data])
    font['avar'] = t


def boxes(name, axes, moves):
    """A font with a stem as l, and two stems as n. Moves are, for each axis and side, how much wider stems and gaps get."""
    fb = FontBuilder(1000, isTTF=True); order = ['.notdef', 'space', 'l', 'n']; fb.setupGlyphOrder(order)
    fb.setupCharacterMap({32: 'space', ord('l'): 'l', ord('n'): 'n'}); glyphs = {}
    for g, stems in zip(order, (0, 0, 1, 2)):
        pen = TTGlyphPen(None)
        for i in range(stems):
            x = 100 + 300 * i; pen.moveTo((x, 0)); pen.lineTo((x, 700)); pen.lineTo((x + 100, 700)); pen.lineTo((x + 100, 0)); pen.closePath()
        glyphs[g] = pen.glyph()
    fb.setupGlyf(glyphs); fb.setupHorizontalMetrics({'.notdef': (500, 0), 'space': (250, 0), 'l': (300, 100), 'n': (600, 100)})
    fb.setupHorizontalHeader(ascent=800, descent=-200); fb.setupNameTable({'familyName': name, 'styleName': 'Regular'})
    fb.setupOS2(sTypoAscender=800, usWinAscent=800, usWinDescent=200); fb.setupPost(); fb.setupFvar(axes, [])
    def points(stems, stem, gap):
        xs = []
        for i in range(stems): a = i * (stem + gap); xs += [a, a, a + stem, a + stem]
        return [(x, 0) for x in xs] + [(0, 0), (stems * stem + (stems - 1) * gap, 0), (0, 0), (0, 0)]
    fb.setupGvar({g: [TupleVariation({tag: (min(side, 0), side, max(side, 0))}, points(n, stem, gap)) for tag, side, stem, gap in moves] for g, n in (('l', 1), ('n', 2))})
    fb.font['head'].created = fb.font['head'].modified = 0; fb.font.recalcTimestamp = False
    return fb.font


UP = (0, 1, 1); DOWN = (-1, -1, 0)
f = boxes('Test Parametric', [('wght', 100, 400, 900, 'Weight'), ('wdth', 50, 100, 200, 'Width'), ('XOPQ', 20, 100, 260, 'Stems'), ('XTRA', 50, 200, 500, 'Gaps')],
          [('XOPQ', -1, -80, 0), ('XOPQ', 1, 160, 0), ('XTRA', -1, 0, -150), ('XTRA', 1, 0, 300)])
avar(f, [{'wght': UP}, {'wght': DOWN}, {'wdth': UP}, {'wdth': DOWN}, {'wght': UP, 'wdth': DOWN}],
     [[.9, -.85, .1, -.3, -.35], [-.2, .15, .95, -.7, -.1]], [NONE, NONE, 0, 1], {'wght': {-1.0: -1.0, 0.0: 0.0, 0.5: 0.375, 1.0: 1.0}})
f.save(T + '/avar2-parametric.ttf')

f = boxes('Test Plain', [('wght', 100, 400, 900, 'Weight'), ('opsz', 8, 14, 144, 'Optical Size'), ('GRAD', -1, 0, 1, 'Grade')],
          [('wght', -1, -60, 20), ('wght', 1, 150, -40), ('opsz', -1, 10, 60), ('opsz', 1, -30, -80), ('GRAD', -1, -10, 0), ('GRAD', 1, 25, 0)])
# the first region is everywhere; GRAD has no row, and stays as it is
avar(f, [{}, {'opsz': UP}, {'wght': (0, .5, 1)}, {'GRAD': DOWN}], [[.25, 1.5, 0, -1.9], [-.125, 0, -.6, 0]])
f.save(T + '/avar2-plain.ttf')

f = TTFont(T + '/postscript-variable.otf', recalcTimestamp=False); o = subset.Options(); o.name_IDs = ['*']; o.notdef_outline = True
s = subset.Subsetter(o); s.populate(text='AVTo, fi'); s.subset(f)
avar(f, [{'wght': (0, .4, 1)}, {'wght': (.4, 1, 1)}], [[.2, -.3]], segments=f['avar'].segments)
f.save(T + '/avar2-postscript.otf')

PLACES = {
    'avar2-parametric.ttf': ['', 'wght=900', 'wght=100', 'wght=650', 'wdth=200', 'wdth=50', 'wght=900,wdth=50', 'wght=733.3,wdth=61.7', 'wght=250,wdth=141', 'XOPQ=180', 'wght=900,XOPQ=260', 'wght=300,wdth=80,XOPQ=60,XTRA=333'],
    'avar2-plain.ttf': ['', 'wght=900', 'wght=650', 'wght=511.1', 'opsz=144', 'opsz=8', 'opsz=60.5', 'GRAD=-1', 'GRAD=1', 'wght=700,GRAD=-0.7', 'wght=333,opsz=99,GRAD=0.3', 'wght=100,opsz=8,GRAD=-1'],
    'avar2-postscript.otf': ['', 'wght=200', 'wght=300', 'wght=400', 'wght=481', 'wght=555.5', 'wght=700', 'wght=900']}
with open(T + '/expected-avar.tsv', 'w', encoding='utf8') as out:
    out.write(f'# What HarfBuzz {hb.version_string()} says: font, axes, text, place on the axes in steps of 1/16384, glyphs with glyph,cluster,advance,dx,dy, and left,right of their outlines\n')
    for name, places in PLACES.items():
        text = 'AVATo, fi' if name.endswith('otf') else 'ln nl'
        print(name, os.path.getsize(f'{T}/{name}'))
        for place in places:
            font = hb.Font(hb.Face(hb.Blob.from_file_path(f'{T}/{name}')))
            font.set_variations({a[:4]: float(a[5:]) for a in place.split(',') if a})
            at = [round(v * 16384) for v in font.get_var_coords_normalized()] or [0] * len(font.face.axis_infos)
            b = hb.Buffer(); b.add_str(text); b.direction = 'ltr'; b.guess_segment_properties(); b.language = 'en'; hb.shape(font, b)
            sizes = [font.get_glyph_extents(i.codepoint) for i in b.glyph_infos]
            out.write('\t'.join([name, place, text, ','.join(map(str, at)),
                ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions)),
                ' '.join(f'{e.x_bearing},{e.x_bearing + e.width}' for e in sizes)]) + '\n')
