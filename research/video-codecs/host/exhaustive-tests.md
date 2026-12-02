# Bounded buffer state exploration

Local buffer_model.c and mock_adapter.c Git blobs verified 2ea108d09830a20d110549db9757b72b1ce85a0b and eccf044dc5053075bb6b5116cf816b53758390a5. Unchanged model. New exhaustive_adapter.c local Git blob 6465d136be2a96e08e2041ee18b933f167ba937a matches remote tree at d1cb9529e88fc4233b45a9056651a97af8ba906e.

## Reproduction (executed locally)
From host directory, assertions enabled:
```sh
gcc -std=c99 -O2 -Wall -Wextra -Werror -pedantic exhaustive_adapter.c -o /tmp/exhaustive_test
/tmp/exhaustive_test
clang -std=c99 -g -O1 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined exhaustive_adapter.c -o /tmp/exhaustive_san
/tmp/exhaustive_san
```
Both produced:
```
KNOWN LIMITATION stale decoder timeout can quarantine reader
PASS depth=12 visits=10020 accepted=12526 rejected=286698 unchanged=2507 overlap=456 quarantine=2314
PASS missing callback and deadline ordering
```
No sanitizer diagnostics. Explore all modeled state-changing paths through depth 12, checking each outgoing event at depths 0..11. Rejected and accepted no-op transitions checked but not expanded. Visits include repeated states, not distinct states. Ticket candidates: slots 0,1 and invalid 2; serials zero through last+1, including historical tickets. Separate deadline scenarios outside counters. Assertions cover FIFO, backpressure, single decoder and reader, monotonic serials, rejected-event immutability, logical drain and sticky quarantine. Not all 64-bit ticket values, no real clock/threads, no hardware or formal proof. No OEM binary analysis in this pass.

## Defect found: timeout phase ambiguity
Reproduced with explicit assertion: submit D, complete D with picture, acquire R (same slot/serial), then uncertain(D) accepts stale decoder timer during READING and quarantines R. This fails closed (no unsafe reuse), but can stop valid playback. The PASS counts do not imply this defect is fixed. Existing uncertain API does not encode operation phase. Next host-only change: phase-specific timeout entry points or typed event tickets, validate expected phase inside serialized transition; retain quarantine for real uncertain ownership. Add regression requiring stale decoder timeout during READING to be rejected without state change. Also validate OEM completion-to-ticket mapping independently. No production recovery, no QNX integration, no firmware/device changes. C1 deferred until B4.

**Update 30.11.2026:** defect fixed by phase-specific decode_timeout()/read_timeout(); known_phase_ambiguity replaced by stale_decoder_timer_regression. See [phase-timeouts.md](phase-timeouts.md).
