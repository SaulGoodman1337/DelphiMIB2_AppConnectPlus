#!/bin/sh
# Testclips wie ein AA-Stream: 800x480, 60 fps, ohne B-Frames, 3 Mbit/s, 10 s.
# Laeuft auf dem PC (ffmpeg mit libx264, libx265, libvpx-vp9, libsvtav1).
SRC="-f lavfi -i testsrc2=s=800x480:r=60,format=yuv420p -t 10"
ffmpeg -v error -y $SRC -c:v libx264 -profile:v baseline -tune zerolatency -b:v 3M -maxrate 3M -bufsize 1M -g 120 h264.mkv
ffmpeg -v error -y $SRC -c:v libx265 -preset fast -tune zerolatency -x265-params "bframes=0:keyint=120:log-level=error" -b:v 3M h265.mkv
ffmpeg -v error -y $SRC -c:v libvpx-vp9 -deadline realtime -cpu-used 6 -lag-in-frames 0 -b:v 3M -g 120 -row-mt 1 vp9.mkv
ffmpeg -v error -y $SRC -c:v libsvtav1 -preset 10 -svtav1-params "pred-struct=1:rc=1:tbr=3000" -g 120 av1.mkv
