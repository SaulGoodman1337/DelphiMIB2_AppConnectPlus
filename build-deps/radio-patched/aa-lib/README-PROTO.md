# AA-Protokoll 1.6/1.7 – Zusatzpaket für die SD-Karte (Prüfstand)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Ergänzt jedes SD-Image ab RC17. Das AndroidAuto-Binary bleibt die gewählte RC-Variante, geändert wird nur die Bibliothek.

## Was es macht
- `mods/aa/lib/libautoreceiver.so.1.v7` bzw. `.v6`: OEM-Bibliothek, in der die Versionsanfrage 1.7 bzw. 1.6 statt 1.3 lautet. Genau 2 Bytes anders (0x75004 und 0x7503c, je `mov #3` → `#7`/`#6`), Layout unverändert. Nav-/Phone-Trace bleiben gültig.
- `mods/starter/AndroidAuto.starter` **v7**: kopiert bei Schalter `mods/AA_PROTO` die passende Bibliothek nach `/ramdisk/sdmods/lib` und setzt `LD_LIBRARY_PATH` davor, auch beim Neustart durch procman. Ohne Schalter, ohne Karte oder bei falscher Dateigröße: OEM-Bibliothek. Das OEM-Binary (`AndroidAuto.oem`) startet nie mit der gepatchten Bibliothek.
- `mods/starter/install-starter.sh`: nur die Versionszeile auf 7, damit ein installierter v6-Starter beim nächsten `INSTALL_STARTER` aktualisiert wird.
- AP Protection: Weder `libautoreceiver` noch der Starter stehen auf der Prüfliste des SystemManager (PR #47). `/extbin/apps/lib` wird nicht verändert.

## Einspielen
Inhalt von `mods/` über das bestehende SD-Image kopieren. Für die Starter-Aktualisierung einmal `mods/INSTALL_STARTER` anlegen. `mods/AA_PROTO` enthält `7`; für 1.6 eine `6` hineinschreiben. Zum Abschalten `mods/AA_PROTO` löschen und das Radio neu starten (die Bibliothek liegt nur im RAM).

## Testablauf
1. Ohne `AA_PROTO`: normale Sitzung, `sloginfo | grep -i "reported version"` notieren (Antwort des Telefons auf 1.3).
2. Mit `AA_PROTO` = 7, Neustart. Prüfen: `cat /ramdisk/sdmods/proto` zeigt `1.7`. `pidin -p <AA-PID> mem | grep autoreceiver` zeigt `/ramdisk/sdmods/lib/...`.
3. Telefon verbinden. In `sloginfo` suchen: `Phone reported version major=… minor=…` und wie oft `Sending unexpected message on channel N` vorkommt (das sind Nachrichten, die 1.3 nicht kennt; N = Kanal).
4. Navigation mit Route starten: Kommen in `mods/log/nav.log` weiter die alten Abbiegehinweise? Das ist die wichtigste Frage für #5.
5. Mit RC18 und `profile=1`: H.264-Trace (SPS, I/P/B) mit Schritt 1 vergleichen.
6. Wenn AA bei 1.7 nicht startet: Das Telefon hat die Version abgelehnt (Status ≠ 0, dann keine Authentisierung). `AA_PROTO` auf 6 setzen oder löschen.

## Nachtrag 01.12.2026: 6.1 und 6.2 (Starter v8)
- `.v61` fragt 6.1 an, `.v62` fragt 6.2 an (neuestes; Telefone mit AA 18.1+ antworten mit 6.2,
  ältere mit ihrem Maximum). Reiner Byte-Patch, Layout gleich, unbekannte Nachrichten nur geloggt.
- `mods/AA_PROTO` Inhalt `61` bzw. `62` (oder `6.1`/`6.2`), am einfachsten im GEM unter AA Protokoll.
- Braucht Starter v8 (`mods/INSTALL_STARTER`). Ein v7-Starter würde 61/62 still als 1.6 laden.
- Nur mit RC21+ (Navi/Mikrofon stürzen mit älteren Varianten unter neuen Protokollen ab).
