#!/usr/bin/env -S uv run --no-project --with fonttools --with brotli --with uharfbuzz python
"""Writes the small fonts for the tests, and what HarfBuzz makes of them: gen-fixtures.py <cloudeurope.eu> <other fonts>

The second folder has SourceSans3VF-Upright.otf of adobe-fonts/source-sans, Noto-COLRv1.ttf of googlefonts/noto-emoji,
NotoColorEmoji.ttf of the same, and test_glyphs-glyf_colr_1_variable.ttf, noto-sbix.ttf and
samples-untouchedsvg.ttf of googlefonts/color-fonts."""
import glob, os, shutil, sys
import uharfbuzz as hb
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.ttLib.woff2 import WOFF2FlavorData
C = sys.argv[1]; T = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/test/resources/fonts'); os.makedirs(T, exist_ok=True)
CHARS = 'AVTWoefilfjıțșȚȘáéíÁÉêñößçkmnrstuvx .,-1234567890ΆάέωςΣ и́йЩщбвгдж' + '\u0301\u0302\u0323\u200c\u200d\u00ad'
def find(name): return (glob.glob(C + '/.cache/**/' + name, recursive=True) or glob.glob(sys.argv[2] + '/' + name))[0]
def cut(src, out, features='*', chars=CHARS, rename=None):
    o = subset.Options(); o.layout_features = [features]; o.name_IDs = ['*']; o.notdef_outline = True; o.hinting = False
    f = TTFont(find(src), recalcTimestamp=False); s = subset.Subsetter(o); s.populate(text=chars); s.subset(f)
    for n in f['name'].names if rename else []:  # a reserved name may not stay in a changed font
        if n.nameID not in (0, 7, 13, 14): n.string = n.toUnicode().replace(*rename).replace(rename[0].replace(' ', ''), rename[1].replace(' ', ''))
    f.save(f'{T}/{out}')
    print(out, os.path.getsize(f'{T}/{out}'), '|', f['name'].getDebugName(0), '|', f['name'].getDebugName(13))
cut('Brygada1918-Italic[[]wght[]].ttf', 'variable.ttf'); cut('OpenRunde-Regular.otf', 'postscript.otf')
cut('SourceSans3VF-Upright.otf', 'postscript-variable.otf', rename=('Source Sans', 'Test Sans'))
cut('Brygada1918[[]wght[]].ttf', 'other.ttf', chars='A QXZqyz€№')  # upright, with characters the others lack
cut('Noto-COLRv1.ttf', 'emoji.ttf', chars='\U0001F600\U0001F9EC\U0001F308')
for source, name in (('noto-sbix.ttf', 'emoji-sbix.ttf'), ('NotoColorEmoji.ttf', 'emoji-cbdt.ttf')): cut(source, name, chars='\U0001F600\U0001F9EC')
shutil.copy(find('samples-untouchedsvg.ttf'), T + '/emoji-svg.ttf')
PAINTS = ('sweep_45_90_repeat_wide', 'foreground_color_sweep_alpha_0.3', 'composite_SRC_IN', 'composite_XOR', 'composite_MULTIPLY',
          'radial_contained_gradient_extend_mode_reflect', 'linear_gradient_extend_mode_repeat', 'rotate_25_center_500.0_500.0', 'skew_25_0_center_500.0_500.0',
          'transform_matrix_1_0_0_1_125_125', 'clip_box_center', 'paint_glyph_nested_rotate_center_identity')
source = TTFont(find('test_glyphs-glyf_colr_1_variable.ttf')); names = {g: c for c, g in source.getBestCmap().items()}
def named(want): return next((c for g, c in names.items() if g.lower() == want.lower()), None)
for p in PAINTS:
    if named(p) is None: raise SystemExit('no glyph ' + p + ' in ' + ' '.join(names))
cut('test_glyphs-glyf_colr_1_variable.ttf', 'paints.ttf', chars=''.join(chr(named(p)) for p in PAINTS))
f = TTFont(T + '/variable.ttf', recalcTimestamp=False); f.flavor = 'woff'; f.save(T + '/variable.woff')
f = TTFont(T + '/variable.ttf', recalcTimestamp=False); f.flavor = 'woff2'; f.flavorData = WOFF2FlavorData(transformedTables={'glyf', 'loca', 'hmtx'}); f.save(T + '/variable.woff2')
TEXTS = [('en', 'AVATAR fi ffi To, Te.'), ('ro', 'Țiști șase'), ('en', 'x\u0323\u0301 m\u0301\u0302 e\u0301 ñ'), ('el', 'Άάέως'), ('bg', 'Щи\u0301 бвгдж'), ('en', 'f\u200ci s\u00ads f\u200di'), ('en', '1234 ☃')]
with open(T + '/expected.tsv', 'w', encoding='utf8') as out:
    out.write(f'# What HarfBuzz {hb.version_string()} says: font, weight, language, text, then glyph,cluster,advance,dx,dy\n')
    for name in ('variable.ttf', 'postscript.otf', 'postscript-variable.otf'):
        for w in ((400, 550, 700) if 'variable' in name else (0,)):
            font = hb.Font(hb.Face(hb.Blob.from_file_path(f'{T}/{name}')))
            if w: font.set_variations({'wght': w})
            for lang, text in TEXTS:
                b = hb.Buffer(); b.add_str(text); b.direction = 'ltr'; b.guess_segment_properties(); b.language = lang; hb.shape(font, b)
                out.write('\t'.join([name, str(w), lang, text, ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions))]) + '\n')
