/** The JavaScript entry: publishes the showcase as globalThis.showcase. The name is quoted, so that Closure keeps it. */
goog.module('fontengine.entry');

const Showcase = goog.require('fontengine.Showcase');

globalThis['showcase'] = (file) => Showcase.render(file);
