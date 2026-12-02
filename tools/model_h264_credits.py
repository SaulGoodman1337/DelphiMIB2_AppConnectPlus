#!/usr/bin/env python3
"""Idealized deterministic credit model; not a device benchmark."""
import argparse
import heapq
import json

def simulate(fps, credits, decode_ms, render_ms, ack_ms, frames, pipeline=False):
    if fps <= 0 or credits < 1 or frames < 2 or min(decode_ms, render_ms, ack_ms) < 0:
        raise ValueError('invalid model parameters')
    outstanding = []
    decode_free = render_free = 0.0
    arrivals, posts = [], []
    for i in range(frames):
        rx = i * 1000 / fps
        if len(outstanding) == credits:
            rx = max(rx, heapq.heappop(outstanding))
        if arrivals:
            rx = max(rx, arrivals[-1])
        start = max(rx, decode_free)
        end = start + decode_ms
        post = max(end, render_free) + render_ms
        decode_free = end if pipeline else post
        render_free = post
        heapq.heappush(outstanding, post + ack_ms)
        arrivals.append(rx)
        posts.append(post)
    return {'credits': credits, 'pipeline': pipeline,
            'modeled_post_fps': (frames-1)*1000/(posts[-1]-posts[0]),
            'mean_rx_to_post_ms': sum(p-r for p,r in zip(posts,arrivals))/frames}

if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    for name in ('decode','render','ack'):
        p.add_argument('--'+name+'-ms', type=float, required=True)
    p.add_argument('--fps', type=int, choices=(30,60), default=60)
    p.add_argument('--frames', type=int, default=600)
    a=p.parse_args()
    print(json.dumps([simulate(a.fps,c,a.decode_ms,a.render_ms,a.ack_ms,a.frames,m) for m in (False,True) for c in range(1,5)],indent=2))
