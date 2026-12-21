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
