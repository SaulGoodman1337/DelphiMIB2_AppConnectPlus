# Owner device dumps (private)

| File | Source | Size | SHA-256 |
|---|---|---|---|
| fs0.bin | `cat /dev/fs0` on the owner's unit, 2026-11-28 | 33,554,432 | ac68b359fb16b8644fa7074ac2a3ff01ac911394a18b0d920bb807cc315d7daa |

Stored as a plain Git object, not LFS: LFS uploads were blocked from the build environment. The file holds device-specific data
(including a passwordless root `passwd` from the D-Link patch), so it must never be published. Analysis: [docs/fs0-dump-analysis.md](../docs/fs0-dump-analysis.md).
