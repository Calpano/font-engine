const { test } = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const target = path.join(__dirname, '../../../target');
const fonts = path.join(__dirname, '../../../../font-engine/src/test/resources/fonts');
require(path.join(target, 'js/showcase.js'));

for (const name of ['variable.ttf', 'variable.woff', 'variable.woff2', 'postscript.otf', 'postscript-variable.otf', 'emoji.ttf', 'paints.ttf',
  'emoji-sbix.ttf', 'emoji-cbdt.ttf', 'emoji-svg.ttf',
  'arabic.ttf', 'hebrew.ttf', 'devanagari.ttf', 'malayalam.ttf', 'khmer.ttf', 'myanmar.ttf', 'thai.ttf', 'balinese.ttf', 'hangul.ttf', 'japanese.ttf',
  'apple.ttf', 'apple-old.ttf']) {
  test(`JavaScript shapes and draws ${name} as the JVM does`, () => {
    const file = fs.readFileSync(path.join(fonts, name), 'latin1');
    assert.equal(globalThis.showcase(file), fs.readFileSync(path.join(target, `${name}-jvm.txt`), 'utf8'));
  });
}

test('JavaScript reads WOFF2 with the dictionary from a file, and refuses another', () => {
  const file = fs.readFileSync(path.join(fonts, 'variable.woff2'), 'latin1');
  const dictionary = fs.readFileSync(
    path.join(__dirname, '../../../../font-engine-woff2/src/main/resources/com/calpano/fontengine/woff2/brotli-dictionary.bin'), 'latin1');
  assert.equal(globalThis.showcase(file, dictionary), fs.readFileSync(path.join(target, 'variable.woff2-jvm.txt'), 'utf8'));
  assert.throws(() => globalThis.showcase(file, dictionary.slice(1) + 'x'));
});

/** As DemoTest.all. */
function all(demo) {
  const g = demo.glyphOf('g'.codePointAt(0));
  return demo.info() + '\n' + demo.metrics('Hxgé', 48) + '\n' + demo.glyph(g, 120, true) + '\n' + demo.glyph(g, 40, false) + '\n'
    + demo.text('Tofu ffi', 32, 'en', 'smcp, -liga', false) + '\n' + demo.text('Tofu', 32, '', '', true) + '\n'
    + demo.withAxis('wght', 700).withAxis('wdth', 90).info() + '\n';
}

for (const name of ['variable.ttf', 'variable.woff', 'variable.woff2', 'postscript.otf']) {
  test(`the demo gets the same from ${name} as on the JVM`, () => {
    const file = fs.readFileSync(path.join(fonts, name), 'latin1');
    assert.equal(all(globalThis.fontengine.open(file)), fs.readFileSync(path.join(target, `${name}-demo-jvm.txt`), 'utf8'));
  });
}

test('the demo says why a file is refused', () => {
  try {
    globalThis.fontengine.open('nonsense');
    assert.fail('accepted');
  } catch (e) {
    assert.match(globalThis.fontengine.message(e), /no TTF, OTF or WOFF/);
  }
});
