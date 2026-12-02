# RC20-Media – Titel, Interpret, Album und Cover vom Handy (Issues #4/#9)

Status: Prüfstand (Emulator), **nicht am Radio getestet**.

RC20 = RC19-ZeroCopy plus Medien-Endpoint. Alles von RC19 bleibt gleich
(copy, vsync, buffers, prio, profile, navtrace, phonetrace).

## Was es macht
Das Original-AndroidAuto meldet dem Handy keinen Mediendienst, deshalb schickt
das Handy keine Titelinfos. RC20 legt (wie die Navi-/Telefon-Traces) ein Objekt
der vorhandenen OEM-Klasse `MediaPlaybackStatusEndpoint` aus libautoreceiver
an und meldet es beim Verbindungsaufbau an. Das Handy schickt dann:
- Metadaten (bei Titelwechsel): Titel, Interpret, Album, Playlist, Dauer (s), Bewertung, Coverbild (JPEG/PNG-Bytes)
- Status (etwa jede Sekunde): gestoppt/spielt/pausiert, Position (s), Quell-App, Shuffle/Repeat

Nichts davon geht an DSI, BAP, Kombi oder zurück ans Handy. RC20 schreibt nur Dateien:

| Datei | Inhalt |
|---|---|
| `/ramdisk/sdmods/media/now.txt` | `seq=`, `conn=`, `state=` (0 keine Daten, 1 gestoppt, 2 spielt, 3 pausiert), `pos=`, `dur=`, `shuffle=`, `repeat=`, `repeat_one=`, `rating=`, `title=`, `artist=`, `album=`, `playlist=`, `app=`, `cover=`, `coverlen=`, `covergen=`, `end=` |
| `/ramdisk/sdmods/media/cover0`, `cover1` | Coverbild im Originalformat, abwechselnd; `cover=` nennt das gültige |
| `<Karte>/mods/log/media.log` | eine Zeile pro Titelwechsel (`M ...`) und Statuswechsel (`S ...`) |
| | `P type=8003 len=..` vor jeder Metadaten-Nachricht, `U type=.. len=.. hex=..` für unbekannte Nachrichtentypen (werden mit 0 quittiert statt sendUnexpectedMessage) |

`now.txt` ist gültig, wenn `seq` und `end` gleich sind (AndroidAuto hat kein
`rename`, Leser müssen sonst kurz warten und neu lesen). Beim Trennen der
Verbindung werden alle Felder geleert (`conn=0`), damit nie ein alter Titel
stehen bleibt. Text max. 255 Byte pro Feld, Steuerzeichen werden Leerzeichen,
Cover max. 512 KiB.

## Einschalten
`mods/aa/aa.cfg`: `media=1` (Standard im Paket), `media=0` = exakt RC19.
Optional `media_log=` (Name in mods/log oder absoluter Pfad).

## Test am Radio
1. AA verbinden, Musik in Spotify/YouTube Music o. ä. starten, Titel wechseln.
2. `mods/log/media.log` ansehen: `R id=.. ok=1`, `O ch=..`, dann `M ... title=...`.
3. Per SSH: `cat /ramdisk/sdmods/media/now.txt`, `ls -l /ramdisk/sdmods/media/`.
Kommt kein `O ch=`, hat das Handy den Kanal nicht geöffnet.

## Technik
- Hook wie RC10+: `bl GalReceiver::start` bei 0x11eb94 → `nav_gal_start` → `media_gal`, erste freie Service-ID ab 9.
- libautoreceiver (SHA-256 e14aa58d…c92d): vtable 0x1170d8, Objekt 0x1c Byte (+0x14 Refcount*, +0x18 Callback*).
  Callback +0xc Metadaten `{song +0, album +0x1c, artist +0x38, art +0x54, playlist +0x70, dur +0x8c, rating +0x90}`,
  Callback +8 Status `{state +0, source +4, seconds +0x20, shuffle +0x24, repeat +0x25, repeat_one +0x26}`
  (aus handleMediaPlaybackMetadata 0x7d734, handleMediaPlaybackStatus 0x7de0c, Serialize 0xbbed8).
- Zustandszeiger bei 0x176ff8 (freier Rest der RC19-zc-Struktur, innerhalb p_memsz). Code-Segment 0x200000 jetzt 0x4a4c Byte.
- Callbacks laufen im Receiver-Thread und kopieren nur (Lock max. ~20 ms, sonst verworfen und geloggt); Dateien schreibt ein eigener Thread alle 200 ms.

## Bauen / Prüfen
```
sh build_blob.sh .                     # aa.bin + aa.sym (clang -marm)
python3 build_rc20.py AndroidAuto.RC19-ZeroCopy out/
python3 emu_rc20.py out/AndroidAuto.RC20-Media libautoreceiver.so.1   # 34 Checks
python3 emu_rc19.py out/AndroidAuto.RC20-Media                         # RC19-Pipeline-Regression (testdata aus rc19)
```

## Stand 2026-11-30 abends

- Am Gerät bestätigt: Endpoint id=11, Titel und Cover (80 bis 102 KB) kommen an.
- Unter Protokoll 1.7 mit copy=4 gab es SIGILL in tid 12 kurz nach einem Cover. Unter 1.3 kein Absturz. Statische Prüfung von routeMessage/handleMediaPlaybackMetadata und media.c ergab keinen Überlauf. Verdacht: dieselbe Zero-Copy-Korruption wie beim memset-Crash (A/B-Test mit copy=3 offen).
- Neu: routeMessage-Wrapper auf Kanal 11 (wie nav_route in RC21) und keine Titel-Kopie mehr auf dem Stack des Writer-Threads.

