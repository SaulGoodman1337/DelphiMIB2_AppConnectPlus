# Phase-specific timeouts (issue #27, 30.11.2026)

Host-only fix for the defect recorded in [exhaustive-tests.md](exhaustive-tests.md). Original research code, not OEM source, no target adapter, no firmware or device change.

## Problem
A ticket `{slot, serial}` identifies a frame, not an operation. submit() and acquire() return the same ticket for one frame. The former `uncertain(p, t)` accepted a timer while the slot was DECODING *or* READING. Sequence submit D → complete D (picture) → acquire R (same slot/serial) → stale decoder timer `uncertain(D)` therefore quarantined the active reader R. Fail-closed, but it stops valid playback.

## Change
`uncertain()` is removed. Each timer names its phase:

| Entry point | Ticket from | Accepted only while | Effect |
|---|---|---|---|
| `decode_timeout(p, t)` | submit() | slot `DECODING` with that serial | slot `UNCERTAIN`, fault latched, stop() |
| `read_timeout(p, t)` | acquire() | slot `READING` with that serial | slot `UNCERTAIN`, fault latched, stop() |

A timer whose phase has ended returns false without any state change. Serials are monotonic and never reused, so a slot cannot re-enter DECODING under an old ticket; a stale decoder timer can never match again. Quarantine semantics for a genuinely uncertain owner are unchanged (sticky, no reset API, no restart).

The adapter must still arm the decoder timer at submit() and cancel or ignore it at complete(), and arm the reader timer at acquire(). Mapping OEM callbacks to tickets remains unproven (see [mcp-output-notification.md](../mcp-output-notification.md)).

## Regressions
- `buffer_model.c`: stale decoder timer during READING rejected, reader state/serial unchanged, pool still running, normal release and drain afterwards. Wrong-phase calls rejected in both existing quarantine scenarios.
- `exhaustive_adapter.c`: `known_phase_ambiguity` replaced by `stale_decoder_timer_regression` (rejection with full pool equality, then reader deadline still quarantines). Explorer now checks both entry points separately for every candidate ticket (5 ticket operations instead of 4).
- `mock_adapter.c`: each timeout uses its phase entry point and asserts the opposite entry point is rejected.

## Reproduction (executed locally 30.11.2026)
From this directory; gcc 13.3.0, clang 18.1.3. Clang's ASan runtime is not installed in this environment, so sanitizer builds used GCC (`-fsanitize=address,undefined -fno-sanitize-recover=all`); Clang strict builds without sanitizer.
```sh
gcc -std=c99 -O2 -Wall -Wextra -Werror -pedantic -DBUFFER_MODEL_TEST buffer_model.c -o /tmp/bm && /tmp/bm
gcc -std=c99 -g -O1 -Wall -Wextra -Werror -pedantic -fsanitize=address,undefined -fno-sanitize-recover=all -DBUFFER_MODEL_TEST buffer_model.c -o /tmp/bms && /tmp/bms
gcc -std=c99 -O2 -Wall -Wextra -Werror -pedantic mock_adapter.c -o /tmp/mock && /tmp/mock
gcc -std=c99 -O2 -Wall -Wextra -Werror -pedantic exhaustive_adapter.c -o /tmp/ex && /tmp/ex
# same two adapters with the sanitizer flags above, and clang -std=c99 -O2 -Wall -Wextra -Werror -pedantic
```
All GCC, GCC+ASan/UBSan and Clang builds produced identical output, no sanitizer diagnostics:
```
PASS overlap, backpressure, FIFO, drain, stale/duplicate events, no picture
PASS decoder and consumer timeout quarantine
PASS stale decoder timeout during READING rejected
PASS ticket exhaustion fails closed

PASS 10000 seeds, 340 virtual ticks each
overlap=1318400 rendered=281445 no_picture=34774 blocked=478374
stops=37543 restarts=26808 decoder_timeout=719 reader_timeout=550 late=1269 duplicate=632582

PASS stale decoder timeout during READING rejected without state change
PASS depth=12 visits=10020 accepted=12526 rejected=356766 unchanged=2507 overlap=456 quarantine=2314
PASS missing callback and deadline ordering
```
Mock counts are identical to the previous run (its timers were never stale). Explorer accepted/quarantine counts are unchanged; rejected rose from 286,698 to 356,766 because each candidate ticket is now tried against two timeout entry points. The previously accepted stale transition reached the same state as the reader timeout, which is why accepted counts did not drop.

Local Git blobs: buffer_model.c `82184b3f68bec1a503c00f8379ab48b0f3df1268`, mock_adapter.c `07b34757f7ce3c3e29bcd7822df100450ad628e5`, exhaustive_adapter.c `7d705b1bb5e4df0d80b66888b9c94ef739d424bb`.

## Limits
Serialized simulation only: no real threads, clock, QNX build, hardware, DMA/cache proof or callback correlation. Not a production adapter. Next gate: OEM completion-to-ticket mapping now analysed in [mcp-completion-correlation.md](../mcp-completion-correlation.md) (one outstanding request, AP tag echoed via picture descriptor). Output-2 exclusivity on the AA side remains open.
