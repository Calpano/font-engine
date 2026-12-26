/** The JavaScript entry: publishes the workload as globalThis.workload. The names are quoted, so that Closure keeps them. */
goog.module('fontbench.entry');

const Workload = goog.require('fontbench.Workload');

globalThis['workload'] = {
  'cases': () => Workload.cases(),
  'open': (name, file) => {
    const workload = Workload.open(name, file);
    return {'run': (times) => workload.run(times)};
  },
};
