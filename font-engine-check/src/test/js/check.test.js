const { test } = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const target = path.join(__dirname, '../../../target');
const root = path.join(__dirname, '../../../..');
require(path.join(target, 'js/font-check.js'));

const font = (name) => fs.readFileSync(path.join(root, 'font-engine/src/test/resources/fonts', name), 'latin1');
const dictionary = fs.readFileSync(
  path.join(root, 'font-engine-woff2/src/main/resources/com/calpano/fontengine/woff2/brotli-dictionary.bin'), 'latin1');
// the same as in LanguageCheckTest
const check = globalThis.fontcheck.of('de\tAaÄäß ẞ€\nel\tΑαΩώ\nbg\tЖжЪъ№\nxx\t😀a', 'ẞ№');

for (const name of ['variable.ttf', 'variable.woff', 'variable.woff2', 'postscript.otf', 'postscript-variable.otf', 'emoji.ttf',
  'emoji-sbix.ttf', 'arabic.ttf']) {
  test(`JavaScript reports on ${name} as the JVM does`, () => {
    const report = check.report(font(name), dictionary);
    JSON.parse(report);
    assert.equal(report, fs.readFileSync(path.join(target, `${name}-check-jvm.txt`), 'utf8'));
  });
}

test('says why a file is refused', () => {
  try {
    check.report('nonsense');
    assert.fail('accepted');
  } catch (e) {
    assert.match(globalThis.fontcheck.message(e), /no TTF, OTF or WOFF/);
  }
});
