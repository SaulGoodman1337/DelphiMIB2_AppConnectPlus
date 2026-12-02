# RC21-NavRoute – Kanal-9-Fix und Navi-Daten unter Protokoll 1.7

Status: Prüfstand (Emulator, 17 + 34 + RC19-Checks grün), **nicht am Radio getestet**.

RC21 = RC20-Media plus eine Weiche im Nav-Trace-Endpoint (`nav.c`, `nav_route`).
Alles andere bleibt wie RC20 (Zero-Copy, Latenzwerte, Medien, Telefon-Trace).

## Warum
Am 30.11. stürzte AA mit `AA_PROTO` (1.7) beim Navigieren ab und hing danach in
einer Schleife, weil das Handy die Navigation bei jeder Verbindung fortsetzt.
Unmittelbar vor dem Absturz (SIGSEGV in libc `memset`) stand im Systemlog
"Sending unexpected message on channel 9". Kanal 9 ist der Nav-Trace-Endpoint.
Die OEM-Bibliothek kennt dort nur die Nachrichten 0x8003 (Status), 0x8004
(Abbiegung) und 0x8005 (Entfernung). Telefone mit 1.7 schicken weitere Typen.

## Was RC21 macht
- 0x8003 bis 0x8005 gehen unverändert an die Bibliothek (Abbiegepfeile wie bisher).
- Jeder andere Typ wird **nicht** an die Bibliothek gegeben, sondern als Zeile
  `U type=<hex> len=<Bytes> hex=<bis 96 Byte Rohdaten>` in `<Karte>/mods/log/nav.log`
  geschrieben und mit "verarbeitet" beantwortet. Damit läuft die Bibliothek nicht
  mehr in den Pfad "unexpected message".
- Nichts geht an Kombi, DSI, BAP oder zurück ans Handy.

Gehört dazu: `libautoreceiver.so.1` v7 (Protokoll-Thread, `mods/aa/lib`), die beim
Fehlerpfad selbst nichts mehr sendet. Beides zusammen schließt den Pfad doppelt.

## Einschalten
`navtrace=1` in `mods/aa/aa.cfg` (in dieser aa.cfg schon gesetzt). Für die
Datensammlung `AA_PROTO` auf der Karte lassen. Ohne `navtrace` gibt es Kanal 9
nicht, dann sammelt RC21 auch nichts.

## Wenn es trotzdem abstürzt
Dann liegt der memset-Absturz nicht im unexpected-Pfad. Notfall: `navtrace=0`
oder `AA_PROTO` löschen.

## Bauen
`sh build_blob.sh` (aa.bin sha 8c22a45f…2929), dann
`python3 build_rc21.py AndroidAuto.RC19-ZeroCopy <neuer Ordner>`.
Test: `python3 emu_rc21.py AndroidAuto.RC21-NavRoute libautoreceiver.so.1`.

---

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
