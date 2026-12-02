# Virtual-clock MCP/renderer stress simulation

Host-only extension of buffer_model.c; original blob unchanged (2ea108d09830a20d110549db9757b72b1ce85a0b). mock_adapter.c local and remote Git blob eccf044dc5053075bb6b5116cf816b53758390a5 match at commit 424210b63701ae2c4be5f2dcad95e1f7abcb1a65.

## Reproduce
From this directory, without NDEBUG:
```sh
gcc -std=c99 -Wall -Wextra -Werror -pedantic -O2 mock_adapter.c -o /tmp/mock_adapter_test
/tmp/mock_adapter_test
clang -std=c99 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined -g mock_adapter.c -o /tmp/mock_adapter_san
/tmp/mock_adapter_san
```
Both commands actually compiled and executed locally; identical output, no sanitizer diagnostics:
```
PASS 10000 seeds, 340 virtual ticks each
overlap=1318400 rendered=281445 no_picture=34774 blocked=478374
stops=37543 restarts=26808 decoder_timeout=719 reader_timeout=550 late=1269 duplicate=632582
```

## Model assumptions and scope
Seeds 1..10000, xorshift32 PRNG. Each run has 300 work ticks and 40 drain ticks. Normal job delay 1..12 virtual ticks, rare 35-tick job, deadline 20. Simulated successful decode without image 10% of completion draws. Random stop, restart only after logical drain; randomized order of decoder/reader events within each tick. Stop at tick 300. Jobs may overlap on distinct slots. Assertions check logical state against mock jobs, no concurrent ownership of one slot, no second decoder or reader, no logical drain during live/uncertain operations, late and duplicate event rejection. Every completed mock job gets an immediate duplicate. Additional stale decode tickets checked when available. Timed-out jobs stay quarantined even after simulated late completion. Faulted pools cannot restart. Counts are per test series, not combined; overlap counts active jobs (including timed-out jobs pending mock completion), rendered counts successful reader releases, blocked counts failed submission attempts, stops includes final stop per seed even if already stopped. No real video, physical presentation, real time or throughput measurements.

## Open gates
No actual threads, exhaustive interleaving enumeration, permanently missing callbacks, production adapter, OEM callback correlation, DMA/cache proof, QNX SDK build, device or firmware changes. Simulated callbacks carry exact local tickets by construction. Host model requires externally serialized calls. Next: bounded exhaustive event-order exploration and deterministic lost-callback, deadline tie, stale notification cases. C1 remains deferred until B4 under project rules.

**Update 30.11.2026:** timeouts now use decode_timeout()/read_timeout(); each timeout additionally asserts that the other phase's entry point is rejected. Rerun results unchanged, see [phase-timeouts.md](phase-timeouts.md).
