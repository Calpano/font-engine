/** The JavaScript entry: publishes the check as globalThis.fontcheck. The names are quoted, so that Closure keeps them. */
goog.module('fontcheck.entry');

const LanguageCheck = goog.require('fontcheck.LanguageCheck');

globalThis['fontcheck'] = {
  'of': (languages, optional) => {
    const check = LanguageCheck.of(languages, optional);
    return {'report': (file, dictionary) => check.report(file, dictionary || null)};
  },
  'needsDictionary': (file) => LanguageCheck.needsDictionary(file),
  'message': (thrown) => LanguageCheck.message(thrown),
};
