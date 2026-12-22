/** The JavaScript entry: publishes the showcase as globalThis.showcase, and the demo as globalThis.fontengine. The names are quoted, so that Closure keeps them. */
goog.module('fontengine.entry');

const Demo = goog.require('fontengine.Demo');
const Showcase = goog.require('fontengine.Showcase');

globalThis['showcase'] = (file, dictionary) => Showcase.render(file, dictionary || null);

/** A demo with names that Closure keeps. */
const wrap = (demo) => ({
  'info': () => demo.info(),
  'glyphOf': (character) => demo.glyphOf(character),
  'glyphCount': () => demo.glyphCount(),
  'metrics': (text, size) => demo.metrics(text, size),
  'glyph': (glyph, size, detail) => demo.glyph(glyph, size, !!detail),
  'text': (text, size, language, features, vertical) => demo.text(text, size, language || '', features || '', !!vertical),
  'withAxis': (tag, value) => wrap(demo.withAxis(tag, value)),
});

globalThis['fontengine'] = {
  'open': (file, dictionary) => wrap(Demo.open(file, dictionary || null)),
  'message': (thrown) => Demo.message(thrown),
};
