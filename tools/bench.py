#!/usr/bin/env python3
"""Measures how fast font-engine is, on the JVM and in JavaScript.

  bench.py build <name>              keeps the current source, compiled for both, in target/bench/<name>
  bench.py run <name> [<other>]      measures it; or both, in turns, and says how the second differs
      --on jvm|js                    only there
      --processes 12                 fresh processes for each build and platform; by default 12 on the JVM, 8 in JavaScript

By default each build gets at least a minute of measured work on each platform, after warming up. All processes run one
after the other. A time is the median of the processes, each of which gives the median of its samples; +- is half of the range
between the processes. The JVM compiles a bit differently in each process, so there are more of them there. A change counts as
clear only if so many pairs of processes agree on its direction that chance would do that in less than 1 % of cases (a sign
test), and if it is larger than that of "control", which does not use font-engine. With 16 cases on two platforms, a false alarm
is still possible now and then: a small change that matters should show twice.
"""
import argparse, glob, json, math, os, shutil, statistics, subprocess, sys, time
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'); KEPT = os.path.join(ROOT, 'target/bench')
WARM, SECONDS = 0.6, 0.25; PROCESSES = {'jvm': 12, 'js': 8}; ROUNDS = {'jvm': 2, 'js': 3}


def build(name):
    subprocess.run(['mvn', '-o', '-q', '-Pbench', '-pl', 'font-engine-bench', '-am', 'package', '-DskipTests'], cwd=ROOT, check=True)
    to = os.path.join(KEPT, name); shutil.rmtree(to, ignore_errors=True)
    for m in ('font-engine', 'font-engine-woff2', 'font-engine-bench'): shutil.copytree(f'{ROOT}/{m}/target/classes', to + '/classes', dirs_exist_ok=True)
    shutil.copytree(ROOT + '/font-engine-bench/target/test-classes', to + '/classes', dirs_exist_ok=True)
    jars = [j for j in glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/*.jar')) if 'sources' not in j and 'javadoc' not in j]
    shutil.copy(max(jars, key=os.path.getmtime), to + '/vector-shapes-api.jar')
    shutil.copy(ROOT + '/font-engine-bench/target/js/workload.js', to); shutil.copy(ROOT + '/font-engine-bench/src/test/js/bench.js', to)
    print('kept as', name, '- script', os.path.getsize(to + '/workload.js'), 'bytes')


def process(name, on, seed):
    """One process: for each case the median of its samples, and the checksum."""
    at = os.path.join(KEPT, name); rest = [ROOT, str(WARM), str(ROUNDS[on]), str(SECONDS), str(seed)]
    command = ['java', '-Xms1g', '-Xmx1g', '-XX:+UseSerialGC', '-cp', f'{at}/classes:{at}/vector-shapes-api.jar', 'com.calpano.fontengine.bench.Bench', *rest] \
        if on == 'jvm' else ['node', at + '/bench.js', at + '/workload.js', *rest]
    times = {}; sums = {}
    for line in subprocess.run(command, check=True, capture_output=True, text=True).stdout.splitlines():
        case, us, checksum = line.split('\t'); times.setdefault(case, []).append(float(us)); sums[case] = checksum
    return {c: statistics.median(t) for c, t in times.items()}, sums


def chance(changes):
    """How likely it is that so many of them have the same sign, if there is no difference."""
    n = len(changes); fewer = min(sum(v > 0 for v in changes), sum(v < 0 for v in changes))
    return min(1, 2 * sum(math.comb(n, k) for k in range(fewer + 1)) / 2 ** n)


def order(name):
    source = open(ROOT + '/font-engine-bench/src/main/java/com/calpano/fontengine/bench/Workload.java').read()
    return lambda case: source.find('{"' + case + '"')


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('what', choices=['build', 'run']); p.add_argument('names', nargs='+'); p.add_argument('--on', choices=['jvm', 'js']); p.add_argument('--processes', type=int)
    a = p.parse_args()
    if a.what == 'build': return build(a.names[0])
    if len(a.names) > 2: p.error('one or two builds')
    sums = {}; start = time.time(); kept = {}
    for on in [a.on] if a.on else ['jvm', 'js']:
        runs = {n: [] for n in a.names}
        processes = a.processes or PROCESSES[on]
        for i in range(processes):
            for n in a.names if i % 2 == 0 else a.names[::-1]:  # in turns, and each first as often
                times, own = process(n, on, i); runs[n].append(times)
                for case, s in own.items():
                    if sums.setdefault(case, s) != s: sys.exit(f'{n} on {on} gives another result for "{case}"')
        kept[on] = runs
        cases = sorted(runs[a.names[0]][0], key=order(a.names[0]))
        print(f'\n{on}: {processes} processes, {len(cases) * ROUNDS[on] * SECONDS * processes:.0f} s measured for each build; load {os.getloadavg()[0]:.1f}')
        middle = lambda n, c: statistics.median(r[c] for r in runs[n]); spread = lambda n, c: (max(r[c] for r in runs[n]) - min(r[c] for r in runs[n])) / 2 / middle(n, c) * 100
        steady = 0
        if len(a.names) == 2: steady = abs(statistics.median(y['control'] / x['control'] - 1 for x, y in zip(*(runs[n] for n in a.names))))
        for c in cases:
            line = f'  {c:18}' + ''.join(f'{middle(n, c):10.2f} us +-{spread(n, c):4.1f} %' for n in a.names)
            if len(a.names) == 2:
                pairs = [y[c] / x[c] - 1 for x, y in zip(*(runs[n] for n in a.names))]; m = statistics.median(pairs)
                clear = chance(pairs) < 0.01 and abs(m) > steady
                line += f'   {m * 100:+6.1f} % ({min(pairs) * 100:+.1f} to {max(pairs) * 100:+.1f}) {"" if clear else "unclear"}'
            print(line, flush=True)
    os.makedirs(KEPT, exist_ok=True); json.dump(kept, open(f'{KEPT}/{"-".join(a.names)}.json', 'w'), indent=1)
    print(f'\n{time.time() - start:.0f} s in all; same results in all processes')


main()
