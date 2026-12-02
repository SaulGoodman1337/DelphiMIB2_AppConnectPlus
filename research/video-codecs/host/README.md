# Host-only double-buffer ownership model (C1 research)

Based on [MCP buffer ownership](../mcp-buffer-ownership.md) and [AA output selection](../aa-output-buffer-selection.md). This is original host research code, not decompiled OEM source, firmware patch or target adapter. C1 remains deferred until B4 per AGENTS.md.

## Contract
One initialized pool per adapter lifetime, serialized calls by one owner or external mutex. Only one decoder request and one reader at a time; they may overlap on different slots. FIFO among ready frames. Full pool returns false (backpressure); do not drop compressed H.264 inputs blindly. Monotonic 64-bit local ticket rejects stale/duplicate events; mapping OEM completion to ticket still unproven. No reuse after ticket exhaustion. stop() rejects new work and discards unacquired ready frames, but waits for correlated decode completion and reader release. drained() is a logical gate only, not a hardware fence or permission to unmap. decode_timeout() (ticket from submit(), only while DECODING) and read_timeout() (ticket from acquire(), only while READING) stop work and quarantine the slot indefinitely; a timer whose phase has already ended is rejected without state change. No reset/recovery API intentionally. Do not initialize a fresh pool to bypass quarantine. Copy-path release means source no longer read; imported-buffer release requires actual display release, not screen_post_window return. The adapter must independently prove callback correlation, DMA/input lifetime, cache coherence, output capacity/stride, other-client ownership and callback quiescence. No changes to OEM focus, consent, safety, or teardown paths.

## Reproduce
From this directory:
```sh
cc -std=c99 -Wall -Wextra -Werror -pedantic -DBUFFER_MODEL_TEST buffer_model.c -o /tmp/buffer_model_test
/tmp/buffer_model_test
clang -std=c99 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined -DBUFFER_MODEL_TEST buffer_model.c -o /tmp/buffer_model_san
/tmp/buffer_model_san
git hash-object buffer_model.c
```
Both local host executions passed, with identical output:
```
PASS overlap, backpressure, FIFO, drain, stale/duplicate events, no picture
PASS decoder and consumer timeout quarantine
PASS ticket exhaustion fails closed
```
No sanitizer diagnostics. Local Git blob 2ea108d09830a20d110549db9757b72b1ce85a0b matched remote tree at commit c50b29b4728e946adee4fd447ec86c7b08c8df6d. Tests are deterministic sequential event scenarios, not real concurrent or exhaustive tests. No QNX SDK build, hardware performance measurement or new OEM disassembly this pass. No firmware modifications. Next: host mock adapter with event scheduling, bounded exhaustive interleavings, explicit callback correlation and fault injection before any target integration.

## Phase-specific timeouts (30.11.2026)
The former single uncertain() entry point accepted any timer for a ticket in DECODING or READING. Because decoder and reader share one frame ticket, a stale decoder timer arriving after acquire() quarantined the reader. Replaced by decode_timeout() and read_timeout(); see [phase-timeouts.md](phase-timeouts.md) for rationale, regression and rerun results (local blob 82184b3f68bec1a503c00f8379ab48b0f3df1268, three new PASS lines including "PASS stale decoder timeout during READING rejected").
