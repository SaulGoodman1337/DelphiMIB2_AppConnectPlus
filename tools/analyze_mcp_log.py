#!/usr/bin/env python3
"""Offline OEM decoder log analysis; one isolated decoder session per file."""
import argparse
import json
import re
from pathlib import Path

WINDOW = re.compile(r'\[Decoder\]\s+(\d+) frames / (\d+) ms')
TOTAL = re.compile(r'\[Decoder\]\s+Avg: (\d+) ms, High: (\d+) ms, nr of frames decoded: (\d+)')

def analyze(text):
    windows, totals, warnings = [], [], []
    for line in text.splitlines():
        for m in WINDOW.finditer(line):
            n, ms = map(int, m.groups())
            if not n or ms < 1000:
                raise ValueError('invalid interval counters')
            windows.append((n, ms))
        for m in TOTAL.finditer(line):
            avg, high, n = map(int, m.groups())
            if not n or avg > high:
                raise ValueError('invalid cumulative counters')
            if totals and (n <= totals[-1][2] or high < totals[-1][1]):
                warnings.append('possible reset, duplicate, interleaving or overflow')
            totals.append((avg, high, n))
    if not windows and not totals:
        raise ValueError('no decoder records')
    n = sum(w[0] for w in windows)
    ms = sum(w[1] for w in windows)
    mean = ms/n if n else None
    if len(windows) != len(totals):
        warnings.append('unequal interval and cumulative record counts')
    return {'intervals': windows, 'cumulative_snapshots': totals,
            'weighted_service_ms': mean,
            'reciprocal_calls_per_s': 1000/mean if mean else None,
            'budget_comparison': {str(f): {'budget_ms':1000/f,
                'service_fraction': mean*f/1000 if mean is not None else None}
                for f in (30,60)}, 'warnings': warnings,
            'note':'OEM reported units, successful calls only; not wall-clock throughput, displayed FPS or proof of a bottleneck. Use one isolated, deduplicated session.'}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('logs', nargs='+', type=Path)
    a=p.parse_args()
    try:
        print(json.dumps([{'file':str(f), **analyze(f.read_text(errors='replace'))} for f in a.logs],indent=2,allow_nan=False))
    except (ValueError,OSError) as e:
        p.exit(1,f'ERROR: {e}\n')

if __name__=='__main__':
    main()
