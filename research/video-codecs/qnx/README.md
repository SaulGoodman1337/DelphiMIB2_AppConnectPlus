# Two-buffer adapter prototype (issue #27)

Original research code: `two_buffer_adapter.{h,c}` wraps the host ownership model [`../host/buffer_model.c`](../host/buffer_model.c) with a mutex, AP-chosen frame tags and monotonic deadlines. It talks to the decoder only through `tba_ops.submit`, so it needs no OEM headers and is **not** connected to AndroidAuto, the MCP proxy or Screen. No firmware change, no target execution.

## Contract (from static OEM evidence)
- One async decode outstanding ([mcp-completion-correlation.md](../mcp-completion-correlation.md)): `tba_decode()` returns `TBA_BUSY` instead of sending a second request, which the OEM handler would lose.
- Slots = decoder output 1 and output 2 ([mcp-output-fence-and-output2.md](../mcp-output-fence-and-output2.md)); each request passes its slot as destination.
- Tag = low 32 bits of the ticket serial, sent as request word msg+8 and checked when it comes back as callback word 0. Accepted: current tag, or (with picture) an older tag of the same run (decoder output delay; picture is still in the current slot). Anything else, a no-picture event with an older tag, or a byte count above the slot capacity quarantines the slot. Tag space exhaustion stops the pool.
- Reading starts only after the notification (the OEM has no stronger DMA fence).
- `ops.submit` is called **without** the adapter lock, because the OEM proxy waits for a command response that may arrive on the notification thread.
- Timeouts via `tba_poll()`; decoder and reader deadlines are phase-specific and quarantine is sticky, as in the host model.
- Relies on one notification per request (one producer call per MCP wrapper call). A duplicate OEM notification of an older request while a newer one is outstanding would be accepted as reordered output; not observed statically.

## Host test
```sh
cc -std=c99 -Wall -Wextra -Werror -pedantic -pthread -O2 test_adapter.c -o /tmp/ta && /tmp/ta
cc ... -fsanitize=address,undefined -fno-sanitize-recover=all ...
cc ... -fsanitize=thread ...
```
Executed 30.11.2026 with GCC 13.3 (plain, ASan/UBSan, TSan five runs) and Clang 18; identical output, no sanitizer reports:
```
PASS frames, backpressure, overlap, duplicate, reorder, submit failure, restart tag
PASS unknown tag, stale no-picture tag and oversize quarantine
PASS decoder/reader deadlines, late callback, tag exhaustion
PASS threaded: submitted=3000 completed=3000 rendered=2647 no_picture=353
```
The threaded test runs a fake decoder thread that fills the destination with a tag pattern and a reader thread that checks the pattern before and after a random hold time, so a decoder write into the slot being read would fail. Fake decoder only; no real MCP timing.

Git blobs: two_buffer_adapter.c `6765a68265ff67554b1a799484cb9f84de5f4eae`, .h `8ea7ea00ca0b286ad48ba7c3115eb81f2cc4647d`, test_adapter.c `71dc1bbb27ee003c5c91e69b1a595c9c9ba24cba` (after QNX fixes: memset instead of `{0}`, mutex instead of `__sync_*`).

## QNX test build
With the SDP 6.5.0 toolchain and `tools/qnx_cc.py` from issue #8 (`--lang c`, GCC 4.4.2, profile `gcc_ntoarmv7le`):
```powershell
python tools/qnx_cc.py --lang c -std=c99 -Wall -Wextra -Werror -O2 -c research/video-codecs/qnx/two_buffer_adapter.c -o tba.o
python tools/qnx_cc.py --lang c -std=c99 -Wall -Wextra -Werror -O2 research/video-codecs/qnx/test_adapter.c -o test_adapter
```
`-pthread` is not needed on QNX (pthreads are in libc.so.3). Build only: the binaries must not be run on the head unit except by the owner on the isolated bench. Results: see [qnx-build.md](qnx-build.md) once recorded.
