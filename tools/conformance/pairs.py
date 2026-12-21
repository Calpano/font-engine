#!/usr/bin/env python3
"""Compares the WOFF2 files of cloudeurope.eu with the fonts they were made of: pairs.py <cloudeurope.eu> <work folder>"""
import collections, glob, json, os, subprocess, sys
C, W = sys.argv[1], os.path.abspath(sys.argv[2]); ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../..')
os.makedirs(W, exist_ok=True); found = collections.defaultdict(list)
for e in ('ttf', 'otf'):
    for p in glob.glob(C + '/.cache/google-fonts/**/*.' + e, recursive=True) + glob.glob(C + '/.cache/upstream/**/*.' + e, recursive=True): found[os.path.basename(p)].append(p)
rows, missing = [], 0
for f in json.load(open(C + '/data/fonts.json'))['families']:
    for s in f['fonts']:
        if 'woff2' not in s: continue
        w = f"{C}/data/files/{f['slug']}/{s['woff2']}"; own = [p for p in found[os.path.basename(s['file'])] if f"/{f['source_dir']}/" in p] or found[os.path.basename(s['file'])]
        if os.path.exists(w) and len(own) == 1: rows.append(f'{w}\t{own[0]}\n')
        elif os.path.exists(w): missing += 1
print(len(rows), 'pairs,', missing, 'WOFF2 files without exactly one original')
open(W + '/pairs.tsv', 'w').writelines(rows)
cp = [ROOT + f'/{m}/target/{d}' for m in ('font-engine', 'font-engine-woff2') for d in ('classes', 'test-classes')] + glob.glob(os.path.expanduser('~/.m2/repository/com/calpano/vectorshapes/vector-shapes-api/*/vector-shapes-api-*SNAPSHOT.jar'))
sys.exit(subprocess.run(['java', '-Xmx10g', '-cp', ':'.join(cp), 'com.calpano.fontengine.woff2.ComparePairs', W + '/pairs.tsv']).returncode)
