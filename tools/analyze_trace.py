#!/usr/bin/env python3
"""Offline analysis of frame-stage timestamps, no device access or instrumentation."""
import argparse
import csv
import json
import math
import re
import statistics
from pathlib import Path

STAGES = ('rx_ns', 'decode_start_ns', 'decode_end_ns', 'copy_start_ns',
          'copy_end_ns', 'post_start_ns', 'post_end_ns', 'ack_ns', 'present_ns')
REQUIRED = ('session', 'protocol', 'frame_id', 'rx_ns', 'payload_bytes')
PAIRS = {'receive_to_decode': ('rx_ns', 'decode_start_ns'),
         'decode_ipc': ('decode_start_ns', 'decode_end_ns'),
         'copy': ('copy_start_ns', 'copy_end_ns'),
         'post': ('post_start_ns', 'post_end_ns'),
         'receive_to_post': ('rx_ns', 'post_end_ns'),
         'receive_to_ack': ('rx_ns', 'ack_ns'),
         'receive_to_present': ('rx_ns', 'present_ns')}


def percentile(values, p):
    ordered = sorted(values)
    i = (len(ordered) - 1) * p
    lo = int(i)
    return ordered[lo] + (ordered[math.ceil(i)] - ordered[lo]) * (i - lo)


def stats(values):
    if not values:
        return {'n': 0}
    return {'n': len(values), 'mean': statistics.fmean(values),
            'p50': percentile(values, .5), 'p95': percentile(values, .95),
            'p99': percentile(values, .99), 'max': max(values)}


def number(row, field, required=False):
    value = (row.get(field) or '').strip()
    if not value and not required:
        return None
    n = int(value)
    if n < 0:
        raise ValueError(f'negative {field}')
    return n


def read_trace(path):
    groups = {}
    with path.open(newline='', encoding='utf-8-sig') as f:
        reader = csv.DictReader(f)
        if not set(REQUIRED) <= set(reader.fieldnames or []):
            raise ValueError('missing required columns: ' + ', '.join(REQUIRED))
        for line, row in enumerate(reader, 2):
            try:
                if None in row:
                    raise ValueError('extra CSV fields')
                session = row['session'].strip()
                protocol = row['protocol'].strip().lower()
                if not session or protocol not in ('aa', 'cp'):
                    raise ValueError('session required; protocol must be aa or cp')
                r = {k: number(row, k, k == 'rx_ns') for k in STAGES}
                r['id'] = number(row, 'frame_id', True)
                r['bytes'] = number(row, 'payload_bytes', True)
                r['status'] = (row.get('post_status') or 'unknown').strip().lower()
                if r['status'] not in ('ok', 'error', 'no_output', 'unknown'):
                    raise ValueError('invalid post_status')
                if r['status'] in ('ok', 'error') and r['post_end_ns'] is None:
                    raise ValueError('post_status needs post_end_ns')
                if r['status'] == 'no_output' and (r['post_end_ns'] is not None or r['present_ns'] is not None):
                    raise ValueError('no_output contradicts output timestamps')
                if r['status'] == 'error' and r['present_ns'] is not None:
                    raise ValueError('failed post cannot establish presentation')
                if protocol == 'cp' and r['ack_ns'] is not None:
                    raise ValueError('AA ack field is not applicable to CP')
                # ACK can precede physical display; compare both against post return.
                chain = [r[k] for k in STAGES[:-2] if r[k] is not None]
                if chain != sorted(chain):
                    raise ValueError('nonmonotonic processing stages')
                for k in ('ack_ns', 'present_ns'):
                    # Physical presentation can precede post return if post blocks.
                    earliest = r['post_start_ns'] if k == 'present_ns' else r['post_end_ns']
                    if earliest is None:
                        earliest = r['rx_ns']
                    if r[k] is not None and r[k] < earliest:
                        raise ValueError(f'{k} precedes processing')
                group = groups.setdefault((session, protocol), {})
                if r['id'] in group:
                    raise ValueError('duplicate frame ID within session/protocol')
                group[r['id']] = r
            except (ValueError, AttributeError, TypeError) as e:
                raise ValueError(f'{path}:{line}: {e}') from e
    if not groups:
        raise ValueError('no trace rows')
    return groups


def cadence(times, target):
    t = sorted(times)
    diffs = [(b-a)/1e6 for a, b in zip(t, t[1:])]
    fps = (len(t)-1)*1e9/(t[-1]-t[0]) if len(t)>1 and t[-1]>t[0] else None
    return {'events': len(t), 'fps': fps, 'interval_ms': stats(diffs),
            'intervals_over_1_5_target': sum(d > 1500/target for d in diffs)}


def summarize(rows, target):
    r = list(rows.values())
    timings = {name: stats([(x[b]-x[a])/1e6 for x in r
                            if x[a] is not None and x[b] is not None])
               for name, (a, b) in PAIRS.items()}
    arrivals = sorted(r, key=lambda x: (x['rx_ns'], x['id']))
    duration = arrivals[-1]['rx_ns'] - arrivals[0]['rx_ns']
    # Half-open receive interval excludes every sample exactly at the final timestamp.
    bitrate = sum(x['bytes'] for x in arrivals if x['rx_ns'] < arrivals[-1]['rx_ns'])*8000/duration if duration else None
    successful = [x['post_end_ns'] for x in r if x['status'] == 'ok']
    observed = [x['post_end_ns'] for x in r if x['post_end_ns'] is not None]
    presented = [x['present_ns'] for x in r if x['present_ns'] is not None]
    ids = sorted(rows)
    return {'frames_received': len(r), 'missing_frame_ids': ids[-1]-ids[0]+1-len(ids),
            'post_status_counts': {s: sum(x['status']==s for x in r) for s in ('ok','error','no_output','unknown')},
            'missing_stage_counts': {k: sum(x[k] is None for x in r) for k in STAGES},
            'payload_mbit_s_half_open_rx_interval': bitrate,
            'cadence': {'receive': cadence([x['rx_ns'] for x in r], target),
                        'post_return': cadence(observed, target), 'successful_post_return': cadence(successful, target),
                        'observed_presentation': cadence(presented, target)}, 'timing_ms': timings}


OEM = re.compile(r'showFPS\(\)\s*-\s*(\d+)\s*/\s*(\d+)ms\s*->\s*(\d+(?:\.\d+)?)\s*fps')


def oem_log(path):
    windows = []
    with path.open(encoding='utf-8', errors='replace') as f:
        for line in f:
            for m in OEM.finditer(line):
                count, ms, fps = int(m[1]), int(m[2]), float(m[3])
                if count <= 0 or ms <= 0:
                    raise ValueError('invalid OEM measurement window')
                windows.append({'frames': count, 'ms': ms, 'reported_fps': fps})
    if not windows:
        raise ValueError('no showFPS() records found')
    return {'windows': windows, 'aggregate_post_call_fps': sum(w['frames'] for w in windows)*1000/sum(w['ms'] for w in windows),
            'reported_window_fps': stats([w['reported_fps'] for w in windows]),
            'note': 'OEM post-call diagnostic only; not unique presented FPS or touch-to-photon. Supply one nonduplicated run.'}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest='mode', required=True)
    t = sub.add_parser('trace'); t.add_argument('csv', type=Path, nargs='+'); t.add_argument('--target-fps', type=int, choices=(30,60), required=True)
    o = sub.add_parser('oem-log'); o.add_argument('log', type=Path)
    a = p.parse_args()
    try:
        if a.mode == 'oem-log':
            result = oem_log(a.log)
        else:
            result = {'target_fps': a.target_fps, 'frame_budget_ms': 1000/a.target_fps,
                      'runs': [{'source': str(path), 'sessions': [{'session': s, 'protocol': proto, **summarize(rows, a.target_fps)}
                                for (s, proto), rows in read_trace(path).items()]} for path in a.csv],
                      'note': 'Missing IDs indicate trace gaps, not proven drops. Absent timestamps are unknown, not zero. Presentation requires independent observation; receive-to-present excludes phone/input latency.'}
        print(json.dumps(result, indent=2, allow_nan=False))
    except (OSError, ValueError, csv.Error) as e:
        p.exit(1, f'ERROR: {e}\n')


if __name__ == '__main__':
    main()
