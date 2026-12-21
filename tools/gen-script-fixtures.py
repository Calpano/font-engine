#!/usr/bin/env -S uv run --no-project --with fonttools --with uharfbuzz python
"""Writes the small fonts for the tests of complex scripts, what HarfBuzz makes of them, and a part of Unicode's test of
the bidirectional algorithm: gen-script-fixtures.py <folder with the fonts> <BidiCharacterTest.txt>

The folder has these files of github.com/google/fonts, with names as below.
"""
import os, sys
import uharfbuzz as hb
from fontTools import subset
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
T = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../font-engine/src/test/resources/fonts')
FONTS = {'arabic': ('Naskh.ttf', [('ar', 'السلام عليكم'), ('ar', 'بِسْمِ ٱللَّهِ لا'), ('ar', 'ص (س) م'), ('ur', '۱۲۳۴۵۶۷'), ('ar', 'ب\u200dت\u200cث')]),
         'hebrew': ('NotoSansHebrew.ttf', [('he', 'שָׁלוֹם עולם'), ('he', 'בְּרֵאשִׁית (א)')]),
         'devanagari': ('NotoSansDevanagari.ttf', [('hi', 'हिन्दी क्षत्रिय र्कि'), ('hi', 'श्रीमान् स्त्री'), ('mr', 'र्\u200dय क्\u200cष'), ('hi', 'ि ् कक़')]),
         'malayalam': ('NotoSansMalayalam.ttf', [('ml', 'മലയാളം ക്രിസ്ത്യൻ'), ('ml', 'കൊടി ന്റെ പ്രോ')]),
         'khmer': ('NotoSansKhmer.ttf', [('km', 'ភាសាខ្មែរ ស្រុក'), ('km', 'កើត ្ក')]),
         'myanmar': ('NotoSansMyanmar.ttf', [('my', 'မြန်မာဘာသာ'), ('my', 'ကျောင်း အင်္ဂါ')]),
         'thai': ('NotoSansThai.ttf', [('th', 'ภาษาไทย น้ำ'), ('th', 'ที่นี่ ปั้น')]),
         'balinese': ('NotoSansBalinese.ttf', [('ban', 'ᬅᬓ᭄ᬱᬭᬩᬮᬶ'), ('ban', 'ᬓᬾᬢᭀ ᭄ᬓ')]),
         'hangul': ('KR.ttf', [('ko', '한국어'), ('ko', '\u1112\u1161\u11ab\u1100\u116e\u11a8 \u1112\u119e\u11ab')]),
         'japanese': ('JP.ttf', [('ja', '縦書き、「きょう」…。'), ('ja', '縦書き、「きょう」ーッ。', 'ttb'), ('ja', 'か\u3099東京', 'ttb')])}
head = []
# made here, without rules for marks: one has a point alone, which counts for its box but is not drawn; the other font has nothing to see
for name, seen in (('points', True), ('blank', False)):
    glyphs = {}
    for g, contours in {'.notdef': [], 'a': [[(50, 0), (451, 0), (451, 507), (50, 507)]], 'acute': [[(100, 600), (201, 600), (150, 703)], [(130, 551)]]}.items():
        pen = TTGlyphPen(None)
        for c in contours if seen else []:
            pen.moveTo(c[0]); [pen.lineTo(p) for p in c[1:]]; pen.closePath()
        glyphs[g] = pen.glyph()
    b = FontBuilder(1000); b.setupGlyphOrder(list(glyphs)); b.setupCharacterMap({97: 'a', 0x301: 'acute'}); b.setupGlyf(glyphs); b.font.recalcTimestamp = False
    b.setupHorizontalMetrics({g: (0 if g == 'acute' else 500, getattr(glyphs[g], 'xMin', 0)) for g in glyphs}); b.setupHorizontalHeader(ascent=800, descent=-200)
    b.setupNameTable({'familyName': 'Test ' + name}); b.setupOS2(); b.setupPost(); b.font['head'].created = b.font['head'].modified = 0; b.save(f'{T}/{name}.ttf')
with open(T + '/expected-scripts.tsv', 'w', encoding='utf8') as out:
    out.write(f'# What HarfBuzz {hb.version_string()} says: font, language, text, then glyph,cluster,advance,dx,dy; and ttb if vertical\n')
    for name, (source, texts) in FONTS.items():
        f = TTFont(sys.argv[1] + '/' + source, recalcTimestamp=False)
        if 'fvar' in f: instancer.instantiateVariableFont(f, {a.axisTag: a.defaultValue for a in f['fvar'].axes}, inplace=True)
        o = subset.Options(); o.layout_features = ['*']; o.name_IDs = ['*']; o.notdef_outline = True; o.hinting = False
        s = subset.Subsetter(o); s.populate(text=''.join(t for _, t, *_ in texts) + ' ()\u25cc' + ('ABC12' if name == 'japanese' else '')); s.subset(f); path = f'{T}/{name}.ttf'; f.save(path)
        head.append(f'{name}.ttf: ' + f['name'].getDebugName(0)); print(name, os.path.getsize(path), f['name'].getDebugName(0), f['name'].getDebugName(13)[:60])
        font = hb.Font(hb.Face(hb.Blob.from_file_path(path)))
        for lang, text, *way in texts:
            b = hb.Buffer(); b.add_str(text); b.flags = hb.BufferFlags.BOT
            if text[0] == '۱': b.direction = 'ltr'  # numbers go to the right, also in Arabic
            if way: b.direction = 'ttb'
            b.guess_segment_properties(); b.language = lang; hb.shape(font, b)
            out.write('\t'.join([name + '.ttf', lang, text, ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance - p.y_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions)), *way]) + '\n')
for name in ('points', 'blank'):
    font = hb.Font(hb.Face(hb.Blob.from_file_path(f'{T}/{name}.ttf'))); b = hb.Buffer(); b.add_str('a\u0301'); b.guess_segment_properties(); hb.shape(font, b)
    open(T + '/expected-scripts.tsv', 'a', encoding='utf8').write('\t'.join([name + '.ttf', 'en', 'a\u0301', ' '.join(f'{i.codepoint},{i.cluster},{p.x_advance},{p.x_offset},{p.y_offset}' for i, p in zip(b.glyph_infos, b.glyph_positions))]) + '\n')
license = open(T + '/OFL-variable.txt', encoding='utf8').read()
open(T + '/OFL-scripts.txt', 'w', encoding='utf8').write('\n'.join(head) + '\n' + license[license.index('\n'):])
lines = [l for l in open(sys.argv[2], encoding='utf8') if l.strip() and l[0] != '#']
own = [l for l in lines if len(l.split(';')[0]) < 200]; hard = [l for l in own if '202A 05D1 202C 0020 0031' in l or '202B 0063 202C 0029' in l]
with open(T + '/bidi.txt', 'w', encoding='utf8') as out:
    out.write('# Some lines of BidiCharacterTest.txt, version 18.0.0, (c) Unicode, Inc., see licenses/unicode.txt\n')
    out.writelines(own[::200] + hard)
print(len(own[::200] + hard), 'lines of the bidi test')
