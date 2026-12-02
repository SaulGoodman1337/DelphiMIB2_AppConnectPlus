# H264 credit model
Existing profiler/ap_trace.h and tools/analyze_trace.py already implement synchronous capture and analysis. No duplicate profiler. Target integration remains blocked by SDK, ABI and approved temporary route. C1 deferred until B4.

Run python3 tools/model_h264_credits.py --decode-ms 12 --render-ms 8 --ack-ms 2. Synthetic fixed times, 600 frames, 60 fps source. Assumes ACK releases credit after post plus delay, FIFO, no loss, no phone encoder or display scanout model. Not verified OEM behavior. Results sync credits 1/2/3/4: 45.45/50/50/50 modeled posts/s; overlap: 45.45/60/60/60. Mean RX-to-post sync 20/37.90/57.61/77.11 ms; overlap 20 ms each. Three local Python assertions passed (sync 1, sync 4, overlap 2). No target tests. Model assumes constant service times, no resource contention; not a performance prediction. CLI is exploratory, not hardened for nonfinite or zero-total service inputs.

Next: use existing profiler to measure receive, decode+IPC, copy, post, ACK and independent presentation. Compare OEM 30/4 then 60/4 then 60/3, 60/2, 60/1 with same workload. No early ACK or mode change until ownership and callbacks are reconstructed. No firmware changes.
