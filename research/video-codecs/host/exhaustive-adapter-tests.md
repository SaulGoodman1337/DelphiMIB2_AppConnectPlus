# Bounded buffer ownership exploration

Source: [exhaustive_adapter.c](exhaustive_adapter.c). Host-only research for issue #27, no firmware or target adapter. The test explores state-changing event paths to depth 12, checks rejected and unchanged transitions without recursing into them, and checks historical ticket serials, zero, one future serial and invalid slot 2. State visits are not unique states. Assertions cover one decoder/reader, FIFO, monotonic ticket sequence, fault latching, quarantine preservation and logical drain. Dedicated scenarios cover missing callbacks and completion/timeout ordering.

## Reproduce
From this directory (assertions enabled):
```sh
gcc -std=c99 -Wall -Wextra -Werror -pedantic -O2 exhaustive_adapter.c -o /tmp/exhaustive_adapter
/tmp/exhaustive_adapter
clang -std=c99 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined -g exhaustive_adapter.c -o /tmp/exhaustive_adapter_san
/tmp/exhaustive_adapter_san
```
Previous chat reported 10020 visits, 12526 accepted and 286698 rejected events, with no sanitizer diagnostics. These are historical reported results, not independently rerun in the documentation/push pass. The source was reopened from the remote branch in this pass.

## Known limitation
The explicit known_phase_ambiguity regression demonstrates that a stale decoder timeout can quarantine a reader using the same frame ticket, because uncertain() does not distinguish operation phase. This is fail-closed but can unnecessarily stop projection. Next change should bind each timeout to its originating phase and reject stale phase events, with a regression test and rerun of both host harnesses. Do not treat the current model as a production adapter.

No actual threads, hardware tests, QNX build, callback correlation, DMA/cache proof, firmware modifications or device access. C1 remains deferred until B4. This document does not assert new disassembly or independent test execution.

**Update 30.11.2026:** defect fixed by phase-specific decode_timeout()/read_timeout(); known_phase_ambiguity replaced by stale_decoder_timer_regression. See [phase-timeouts.md](phase-timeouts.md).
