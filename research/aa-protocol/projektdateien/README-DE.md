# AA-Protokoll 1.6/1.7 – Zusatzpaket für die SD-Karte (Prüfstand)

> **Stand 30.11.2026, 15:30: Version 2 der Bibliotheken.** Mit v1 stürzte AA ab, sobald das Telefon bei 1.7 neue Navigations- oder Audionachrichten schickte (zweimal „Sending unexpected message on channel 9“, danach SIGSEGV in libc `memset`). Die OEM-Funktion `sendUnexpectedMessage`, die diese Antworten schickt, übergibt einen nicht gesetzten Parameter und wurde mit 1.3-Telefonen nie benutzt. v2 schickt auf unbekannte Nachrichten keine Antwort mehr, loggt sie aber weiter als „Sending unexpected message on channel N“ (2 Befehle bei 0x7f7b4: Rücksprung direkt nach dem Log). Ob das den Absturz behebt, zeigt erst der Test. **`AA_PROTO` ist nicht mehr voreingestellt**, die Datei muss man selbst anlegen.

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Ergänzt jedes SD-Image ab RC17. Das AndroidAuto-Binary bleibt die gewählte RC-Variante, geändert wird nur die Bibliothek.

## Was es macht
- `mods/aa/lib/libautoreceiver.so.1.v7` bzw. `.v6` (v2): OEM-Bibliothek, in der die Versionsanfrage 1.7 bzw. 1.6 statt 1.3 lautet (0x75004, 0x7503c) und auf unbekannte Nachrichten nichts mehr gesendet wird (0x7f7b4/0x7f7b8). Genau 8 Bytes anders, Layout unverändert. Nav-/Phone-Trace bleiben gültig (emu_rc10 32, emu_rc11 42 Checks OK).
- `mods/starter/AndroidAuto.starter` **v7**: kopiert bei Schalter `mods/AA_PROTO` die passende Bibliothek nach `/ramdisk/sdmods/lib` und setzt `LD_LIBRARY_PATH` davor, auch beim Neustart durch procman. Ohne Schalter, ohne Karte oder bei falscher Dateigröße: OEM-Bibliothek. Das OEM-Binary (`AndroidAuto.oem`) startet nie mit der gepatchten Bibliothek.
- `mods/starter/install-starter.sh`: nur die Versionszeile auf 7, damit ein installierter v6-Starter beim nächsten `INSTALL_STARTER` aktualisiert wird.
- AP Protection: Weder `libautoreceiver` noch der Starter stehen auf der Prüfliste des SystemManager (PR #47). `/extbin/apps/lib` wird nicht verändert.

## Einspielen
Inhalt von `mods/` über das bestehende SD-Image kopieren. Für die Starter-Aktualisierung einmal `mods/INSTALL_STARTER` anlegen. Zum Testen `mods/AA_PROTO` anlegen, mit Inhalt `7` (oder `6` für 1.6). Zum Abschalten `mods/AA_PROTO` löschen und das Radio neu starten (die Bibliothek liegt nur im RAM).

## Testablauf
1. Ohne `AA_PROTO`: normale Sitzung, `sloginfo | grep -i "reported version"` notieren (Antwort des Telefons auf 1.3).
2. Mit `AA_PROTO` = 7, Neustart. Prüfen: `cat /ramdisk/sdmods/proto` zeigt `1.7`. `pidin -p <AA-PID> mem | grep autoreceiver` zeigt `/ramdisk/sdmods/lib/...`.
3. Telefon verbinden. Die Zeile `Sending unexpected message on channel N` erscheint mit v2 weiter, es wird aber nichts mehr geschickt. Rohdaten der unbekannten Nav-Nachrichten schreibt erst der RC-Nav-Trace mit dem Wrapper aus `navroute/` (Zeilen `U type=… len=… hex=…`). In `sloginfo` suchen: `Phone reported version major=… minor=…` und wie oft `Sending unexpected message on channel N` vorkommt (das sind Nachrichten, die 1.3 nicht kennt; N = Kanal).
4. Navigation mit Route starten: Kommen in `mods/log/nav.log` weiter die alten Abbiegehinweise? Das ist die wichtigste Frage für #5.
5. Mit RC18 und `profile=1`: H.264-Trace (SPS, I/P/B) mit Schritt 1 vergleichen.
6. Wenn AA bei 1.7 nicht startet: Das Telefon hat die Version abgelehnt (Status ≠ 0, dann keine Authentisierung). `AA_PROTO` auf 6 setzen oder löschen.

## 6.1-Messvariante (01.12.2026, nur Prüfstand)
`mods/aa/lib/libautoreceiver.so.1.v61` fragt Protokoll 6.1 an (aktuelle Telefone antworten mit 6.1 oder 6.2), sonst wie v7 (unbekannte Nachrichten nur loggen). Zweck: einmal messen, welche neuen Nachrichten kommen und ob die fps sinken. Der Starter v7 kennt nur 6 und 7; für 6.1 muss der Starter um `AA_PROTO=61` erweitert werden (Overlay-/Menü-Thread). Bewertung: docs/analysis/aa-protocol-upgrade.md, Abschnitt „Vollständige Evaluierung“.

## 6.2 – neuestes Protokoll (01.12.2026)
`mods/aa/lib/libautoreceiver.so.1.v62` fragt 6.2 an. Aktuelle Telefone (AA 18.1+) antworten mit 6.2, ältere mit ihrem Maximum (6.1/6.0). Wählbar im AA-Mods-Menü (GEM) unter Protokoll, sobald Starter und Menü 62 kennen. Beweiszeile im Log: `Starting link, car major=6 minor=2`; die Antwort des Telefons steht in `Phone reported version`.
