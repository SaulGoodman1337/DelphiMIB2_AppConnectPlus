# Umzug in DelphiMIB2_AppConnectPlus (02.12.2026)

Auftrag von Daniel (02.12.2026, 23:42 MEZ): Ab jetzt liegt der komplette Code des Projekts inklusive der dekompilierten
Binaries in diesem Repo. SD-Pakete hängen als Releases am Repo, die App bezieht sie von dort.

## Quellen

| Quelle | Umfang | Ziel |
|---|---|---|
| `Mib2DelphiAppconnect60fpsmod` | alle 47 Branches (Liste unten), 1.787 Dateipfade | Wurzel dieses Repos, Pfade unverändert (`docs/`, `features/`, `release/`, `research/`, `tools/`, `logs/`, `profiler/`, `.github/`) |
| `mib2patch` | alle 8 Branches, 126 Dateipfade | `hmi-java/` (Workflows nach `hmi-java/ci-workflows/`, dort nur Referenz) |
| Projektordner (`/mnt/project-files`) | 1.076 Dateien geprüft, 326 waren in keinem Branch | 104 Text-Quellen nach `…/projektdateien/`, 130 Binaries als Release-Asset, 92 Roh-Logs und Gerätedatenbanken nicht übernommen |

Die Pfade des alten Repos sind absichtlich **gleich geblieben**: Build-Skripte, Doku-Links, Projektgedächtnis und
laufende Threads verweisen auf `release/rc45-aa6p`, `release/sd-overlay`, `features/aa-hmi-ext` usw.
Ein Umbenennen hätte relative Pfade in Skripten gebrochen, ohne Nutzen.

## Zusammenführungsregel

Das alte Repo hatte kein gepflegtes `main` (Stand 30.11.); die Arbeit lag verteilt in Thread-Branches.
Für jeden Dateipfad wurde die Version aus allen Branches genommen, deren letzter Commit auf diese Datei **am
jüngsten** ist. 117 Pfade hatten in verschiedenen Branches verschiedene Inhalte; die Gewinner sind plausibel
(z. B. `release/sd-overlay/*` aus `w0nksa`, `features/aa-hmi-ext/*` aus `n7xiz0`, `docs/BACKLOG.md` aus `u5ghud`,
`release/rc4x` aus `xrcoa7`). Für jede Datei steht Herkunft, Blob-SHA und Branch in
[`HERKUNFT.tsv`](HERKUNFT.tsv). Nichts ist verloren: die vollständige Historie mit allen Branches bleibt in den beiden alten, **privaten** Repos
erhalten (nur noch Archiv). Sie wird hier bewusst nicht als Bundle veröffentlicht, weil sie die ungeschwärzten
GPS-Logs und in mib2patch den Gerätedump fs0.bin enthält.

## Bewusst nicht übernommen

| Was | Warum |
|---|---|
| `features/aa-carapp/android/` | zieht nach `app/android/` um, das macht der App-Thread („Android-App modernisieren mit AA-Dashboard“), Stand 0.9.4 aus `9u1xjz`. Der alte Workflow `aa-carapp-apk.yml` wird durch `app-apk.yml` ersetzt |
| `mib2patch:dumps/fs0.bin` | Gerätedump mit passwortlosem root-`passwd` und gerätespezifischen Daten; laut mib2patch-Regel nie veröffentlichen. Bleibt nur im privaten mib2patch |
| `mib2patch:firmware/*.bin`, `artifacts/*.zip` | waren nur Git-LFS-Zeiger (130 Byte). Firmware-Index: [`firmware/README.md`](../../firmware/README.md) |
| Projektordner: `pers-*.sql*`, `bootcount`, lose `*.log` | Personendaten (Telefonbuch, BT-Kopplungen, GPS-Spuren) bzw. Duplikate der schon ausgewerteten Logs unter `logs/` |
| aa-proxy-Config-Export | Secret, nie ins Repo |

## Öffentlich (Entscheidung Daniel 03.12.2026, 00:10 MEZ)

Das Repo ist öffentlich, Daniel hat „Alles öffentlich“ gewählt: Dekompilate, OEM-Analysen, Firmware/ODX als
Release-Assets sind drin, Gerätedumps und Secrets nicht. Zusätzlich sind in `logs/**` alle Koordinaten (`lat=`, `lon=`)
um einen festen, nicht veröffentlichten Versatz verschoben, damit Wohnort und Fahrstrecken nicht ablesbar sind.
Relative Bewegung, Geschwindigkeit, Zeitstempel und Fix-Alter bleiben exakt, `tools/gps_latency.py` funktioniert weiter.

## Was nach dem Umzug gilt

- Neue Arbeit nur noch in diesem Repo. Die alten Repos bleiben als Archiv bestehen, werden aber nicht mehr fortgeschrieben.
- Commits, die nach dem Stichtag (Tabelle unten) noch in alten Branches landen, werden per Abgleich nachgezogen.
- SD-Pakete als Release `sd-<name>-<datum>`, Text mit `Kanal: stabil|test` (Konvention der App).

## Stichtag der alten Branches

Stand beim Einlesen (Kurz-SHA, Branch):

### Mib2DelphiAppconnect60fpsmod
```
cef034c aa-cluster-navigation-host
2491837 aa-metadata-host-validation
678c279 aa-navigation-freshness
4a83bdc claude/menu-catalog
5d796f2 claude/project-thread-14gbgr
da6da84 claude/project-thread-1ji8bl
a0dd399 claude/project-thread-2fj3kr
f43417b claude/project-thread-48uzlx
3c8bbeb claude/project-thread-4dcusx
4aba6f0 claude/project-thread-662lhm
d5e07da claude/project-thread-77i7rb
714462f claude/project-thread-7bbi1s
ac3421f claude/project-thread-7csplq
c253a78 claude/project-thread-7yp1xk
df9e070 claude/project-thread-9qwzu4
3fd71d7 claude/project-thread-9td22t
9907f0f claude/project-thread-9u1xjz
59380df claude/project-thread-brde42
9ed5886 claude/project-thread-cua0gg
d04fb35 claude/project-thread-czywk7
076c8fc claude/project-thread-epeisz
ded54e0 claude/project-thread-gmbgqk
af92f8c claude/project-thread-ha4e5o
90d5a7c claude/project-thread-hxn2hf
33bf831 claude/project-thread-ihkvyy
44352bf claude/project-thread-iyipbb
c2be960 claude/project-thread-l729tb
853e684 claude/project-thread-l7zeg2
7a6911a claude/project-thread-ltr83q
b4e7dfd claude/project-thread-n7xiz0
eff8562 claude/project-thread-nfupia
7505672 claude/project-thread-o61mzl
65e60c8 claude/project-thread-pdioed
9c4ba3f claude/project-thread-q8ll9b
3687646 claude/project-thread-se8gys
6937627 claude/project-thread-u11smd
23a5551 claude/project-thread-u5ghud
5f731db claude/project-thread-w0nksa
30bf82e claude/project-thread-x1tndg
d00292d claude/project-thread-xfopo8
ead2c3b claude/project-thread-xrcoa7
c7ab8d1 claude/project-thread-zfyf7c
203052f experimental/auto-video-focus-wasm-build
b10a483 main
e0da14b qnx-sdk-toolchain-check
42b3cfa rc6-base-and-autostart-research
199224f research/27-codec-inventory
```

### mib2patch
```
9a2752b appconnect-guidance-archive
44fe185 appconnect-media-archive
27f41bc appconnect-navigation-archive
1573272 appconnect-readonly-inventory
5782dd8 appconnect-system-images-readonly
062b078 claude/project-thread-7t3u0s
feda6bb claude/project-thread-te9nwv
e4fa3ee main
```
