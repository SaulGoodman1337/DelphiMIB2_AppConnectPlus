# Full-Backup (mibdump + backup.sh)

Befund, Aufbau, Tests und offene Punkte: [docs/analysis/full-backup.md](../../docs/analysis/full-backup.md).
Anleitung auf der Karte (Bedienung, Prüfen, Wiederherstellen): [sd-karte/mods/bin/backup/LIESMICH-backup.txt](../../sd-karte/mods/bin/backup/LIESMICH-backup.txt).

## Build

```sh
src/build.sh            # schreibt sd-karte/mods/bin/backup/mibdump (clang/ld.lld, -marm, ohne SDK)
# mit SDP 6.5.0:  ntoarmv7-gcc -O2 -marm -Wall -Wextra -o mibdump src/mibdump.c && ntoarmv7-strip mibdump
```

## Tests (PC)

```sh
tests/host_test.sh      # mibdump-Logik als Linux-Build
tests/mock_backup.sh    # backup.sh unter mksh mit Ersatz-/dev
```

Auf der Karte: `<Karte>/mods/backup/{backup.sh,mibdump,LIESMICH-backup.txt,SHA256SUMS}`. Bedienung im GEM, Seite „Backup“.
