# gesamttest verschlankt (2026-12-02 19:15)

Daniel wollte ein kleineres ZIP ohne alten Ballast. Das mods/ im gesamttest schrumpft von etwa 44,8 MB auf 7,1 MB.
Weil delphi.sh v2 beim App-Flash ganze Wurzeleintraege tauscht, verschwinden diese Dateien danach auch von der Karte. mods/log bleibt erhalten.

## Entfernt

- Alte AA-Varianten RC8 bis RC43 (mods/aa/AndroidAuto.RC*) und ihre Schalter mods/AA_RC8 bis AA_RC43. Es bleiben RC44-AA6N (Rueckfall) und RC45-AA6P (Standard) sowie AndroidAuto.OEM. Aeltere RCs stehen weiter im ZIP mib2-sd-image-gesamttest-voll-rc45-20261202.zip, in rc22-crashlog und in den rcNN-Paketen unter /mnt/project-files.
- mods/aa/lib/libautoreceiver.so.1.v6 und .v61 (Protokoll 6.0 und 6.1, nur fuer Messungen). Es bleiben v62 (aktiv, AA_PROTO=62) und v7. Das GEM-Menue zeigt fehlende Protokolle nicht an.
- mods/vbench und mods/RUN_VBENCH (Software-Decoder-Benchmark, 18 MB; blockierte AA etwa 5 Minuten nach dem Start).
- mods/restest (Display-Aufloesungstest, 720p ist verworfen).
- mods/wlanign und mods/WLAN_NO_IGNITION (WLAN ohne Zuendung; der Patch wurde vom BT-Server immer abgelehnt, Issue #49).
- mods/aa/README-RC20.md.

## Bleibt

GEM-Menue, starter, hmi-ext (HMI-Jar), cp (CarPlay CP1), aaapp, btaudio, btpers, cpupin, diaglog, hmilat, backup, chipid und dcan2 (nur manuell im GEM), reboot, ssh, delphi.sh v2, VERSION.txt.

## Vollstaendige Liste

- mods/AA_RC17
- mods/AA_RC22
- mods/AA_RC23
- mods/AA_RC24
- mods/AA_RC25
- mods/AA_RC26
- mods/AA_RC27
- mods/AA_RC28
- mods/AA_RC29
- mods/AA_RC30
- mods/AA_RC31
- mods/AA_RC32
- mods/AA_RC33
- mods/AA_RC34
- mods/AA_RC36
- mods/AA_RC37
- mods/AA_RC38
- mods/AA_RC39
- mods/AA_RC41
- mods/AA_RC42
- mods/AA_RC43
- mods/AA_RC8
- mods/RUN_VBENCH
- mods/WLAN_NO_IGNITION
- mods/restest
- mods/vbench
- mods/wlanign
- mods/aa/AndroidAuto.RC11-PhoneTrace
- mods/aa/AndroidAuto.RC12-PhoneTrace
- mods/aa/AndroidAuto.RC13-PhoneTrace
- mods/aa/AndroidAuto.RC16-ARM
- mods/aa/AndroidAuto.RC17-Latency
- mods/aa/AndroidAuto.RC18-Stream
- mods/aa/AndroidAuto.RC19-ZeroCopy
- mods/aa/AndroidAuto.RC20-Media
- mods/aa/AndroidAuto.RC21-NavRoute
- mods/aa/AndroidAuto.RC22-CrashLog
- mods/aa/AndroidAuto.RC23-CfgHeap
- mods/aa/AndroidAuto.RC24-FocusFix
- mods/aa/AndroidAuto.RC25-RxPrio
- mods/aa/AndroidAuto.RC26-AFocus
- mods/aa/AndroidAuto.RC27-AFReply
- mods/aa/AndroidAuto.RC28-GPS
- mods/aa/AndroidAuto.RC29-BT
- mods/aa/AndroidAuto.RC30-Nav
- mods/aa/AndroidAuto.RC31-AA6
- mods/aa/AndroidAuto.RC32-AA6R
- mods/aa/AndroidAuto.RC33-AA6M
- mods/aa/AndroidAuto.RC34-AA6R2
- mods/aa/AndroidAuto.RC35-AA6U
- mods/aa/AndroidAuto.RC36-AA6T
- mods/aa/AndroidAuto.RC37-AA6S
- mods/aa/AndroidAuto.RC38-AA6G
- mods/aa/AndroidAuto.RC39-AA6F
- mods/aa/AndroidAuto.RC41-AA6C
- mods/aa/AndroidAuto.RC42-AA6L
- mods/aa/AndroidAuto.RC43-AA6M
- mods/aa/AndroidAuto.RC8-Config
- mods/aa/AndroidAuto.RC9-Profiler
- mods/aa/README-RC20.md
- mods/aa/lib/libautoreceiver.so.1.v6
- mods/aa/lib/libautoreceiver.so.1.v61
