# QNX test build of the two-buffer adapter (30.11.2026)

Build only, on the owner's development PC. Nothing executed, no head-unit connection, firmware, ISO and staged SDK untouched, no OEM files in the repo.

## Toolchain
QNX SDP 6.5.0 GA staged for issue #8, `ntoarmv7-gcc` GCC 4.4.2 / Binutils 2.19.1, driven by `tools/qnx_cc.py --lang c` from branch `qnx-sdk-toolchain-check` (e0da14b): `-march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp -mlittle-endian -Wa,-mfpu=vfpv3-d16`. Temporary worktree of `claude/project-thread-2fj3kr` at 3097cfd, removed afterwards.

## First run (f8cafc0): test file did not build
- `two_buffer_adapter.c`: PASS with `-std=c99 -Wall -Wextra -Werror` at -O2, -O0 -g and with `-pedantic`.
- `test_adapter.c`: `error: missing initializer` for `rec r = {0};` (GCC 4.4 `-Wextra`); with that suppressed, link error `undefined reference to '__sync_fetch_and_add_4'`. Neither SDK `libgcc.a` nor `libc.so.3` implements `__sync_*`; QNX provides `atomic_add_value()` etc. in `<atomic.h>`.
- Fixed in 3097cfd: `memset` instead of `{0}`, pthread mutex instead of `__sync_*`.

**Rule for future QNX code in this project:** no partial `{0}` initializers with `-Wextra -Werror`, no `__sync_*`/C11 atomics; use a mutex or `<atomic.h>`.

## Second run (3097cfd): PASS
```
python qnx_cc.py --lang c -std=c99 -Wall -Wextra -Werror -O2 -c research/video-codecs/qnx/two_buffer_adapter.c -o out\tba.o
python qnx_cc.py --lang c -std=c99 -Wall -Wextra -Werror -O2 research/video-codecs/qnx/test_adapter.c -o out\test_adapter
```
Both also at -O0 -g. All four: exit 0, no compiler output.

| Artifact | SHA-256 |
|---|---|
| tba.o -O2 | `28aea134a34e9e3919f87a9da1f338dbab448139aef9519ac02f3f0f090aaf08` (identical to first run) |
| tba.o -O0 -g | `29fc4587fe8b1ba0a3751efe9288fbf8f5a46330e85d51611e2129df5cb57892` (embeds worktree path) |
| test_adapter -O2 | `0cc603980add633c2b6d1d0094050046ba745509b4fc49e2a3910467a247ea73` |
| test_adapter -O0 -g | `97386c60ee89ad51fec7442ac7edb1ee0a5bedd9079284a6298a1e74c50009f2` |

## ELF/ABI (GNU readelf 2.42, tools/compare_qnx_abi.py)
- ELF32 LE ARM EXEC, flags 0x5000002 (EABI5), interpreter `/usr/lib/ldqnx.so.2`, NEEDED only `libc.so.3`, `.comment` only GCC 4.4.2.
- CPU 7-A, wchar_t 4, enum int, no `Tag_ABI_VFP_args` (softfp) – matches the OEM ABI from #8.
- `Tag_FP_arch` absent (OEM: VFPv3-D16). The code uses no floating point; attribute difference only, not a calling-convention difference.
- 27 undefined symbols (libc, pthreads, clock_gettime, nanosleep, stdio, assert, crt), all resolved by SDK `libc.so.3`; no symbol from elsewhere. `tba.o` additionally needs `__aeabi_uldivmod` from libgcc.a (64-bit ms arithmetic).
- compare_qnx_abi.py: `NEEDED in SDK: libc.so.3 / not in SDK: - undefined=27 resolved_by_sdk=27 other=0`.

Static comparison only. Target runtime compatibility, real MCP/proxy integration and performance are not established. Running `test_adapter` on the head unit is only for the owner on the isolated bench after backup/recovery checks.
