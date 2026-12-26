/**
 * Measures the workload in one process, for tools/bench.py: script, root folder, seconds to warm up, rounds, seconds of a sample,
 * seed. Writes a line for each sample: name, microseconds for doing it once, checksum. Does the same as Bench.java.
 */
const fs = require('node:fs');
const path = require('node:path');

const [script, root, warm, rounds, seconds, seed] = process.argv.slice(2);
require(path.resolve(script));
const { workload } = globalThis;

/** Runs for so long, in pieces of about 2 ms between looks at the clock. */
function sample(work, seconds) {
  const start = performance.now();
  const end = start + seconds * 1e3;
  let now = start;
  let done = 0;
  let times = 1;
  while (now < end) {
    work.run(times);
    done += times;
    now = performance.now();
    times = Math.floor(Math.max(1, Math.min(1e6, 2 * done / Math.max(now - start, 1e-3))));
  }
  return (now - start) * 1e3 / done;
}

let state = Number(seed) + 1;
const random = (n) => (state = state * 48271 % 2147483647) % n;

const cases = workload.cases().split('\n').map((line) => {
  const [name, font] = line.split('\t');
  return { name, work: workload.open(name, fs.readFileSync(path.join(root, font), 'latin1')) };
});
for (let i = 0; i < 2; i++) for (const c of cases) sample(c.work, warm / 2);
for (let round = 0; round < rounds; round++) {
  for (let i = cases.length - 1; i > 0; i--) {
    const k = random(i + 1);
    [cases[i], cases[k]] = [cases[k], cases[i]];
  }
  for (const c of cases) console.log(`${c.name}\t${sample(c.work, Number(seconds))}\t${c.work.run(3)}`);
}
