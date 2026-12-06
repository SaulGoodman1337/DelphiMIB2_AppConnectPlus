# RC51-AA6V: Radio-Schnittstelle v2 (Sender im AA-Radio)

Basis: RC50-AA6U (release/rc50-aa6u, bitgleich nachgebaut, blob 45dfb7d6). Neu nur radio.c, six.c, cfg.c.

## Warum
Fahrt 02.12. (RC34, radio=2, v1): Das Handy öffnet in allen 5 Sitzungen den Radio-Kanal, AA zeigt das Radio-Symbol, aber keine Sender, und vom Handy kommt keine einzige Nachricht. Android Auto ab 16.2 nutzt die Radio-Schnittstelle v2, ab 17.3 liest es nur noch RadioService.bands.

## Was radio=3 macht (neuer Standard in aa.cfg)
- SDR (six.c): Der Radio-Dienst bekommt Feld 2 bands = {Gruppe {UKW, leer verstecken}}. aa6.log: `S sdr radio_v2_bands=1`.
- Beim Öffnen des Kanals: Favoriten 0x8020, Senderliste 0x801A (aus mods/config/radio.txt), aktueller Sender 0x801B (Name, stumm, Herz). Reihenfolge wie bei openhu.
- Antworten: Umschalten 0x801E -> 0x801F SUCCESS + 0x801B, Suchlauf 0x8022 auf/ab, Stumm 0x801C -> 0x801D, Favorit 0x8021 -> 0x8020 + 0x801B (Herz), Bandsuche 0x8023 -> Liste neu, action in radio.log.
- Senderwahl weiter nach /ramdisk/sdmods/aa_radio.req (Brücke zum VW-Tuner fehlt noch, der echte Tuner schaltet NICHT um).
- radio=2 (v1) und radio=1 bleiben unverändert.

Quelle der Feldnummern: average-web-dev/aasdk protobuf/aap_protobuf/service/radio (Branch openhu, PR #33/#35). Dort am Handy bestätigt (openhu #78/#81: Fairphone 4 zeigt Sender, Favoriten, Umschalten). Frequenzen in kHz.

## GEM-Menü
Die Radio-Auswahl braucht den Wert 3 ("v2, Android Auto ab 16.2"). Das Menü (menu_rc50.py) kennt bisher nur 0/1/2.

## Tests (nur Emulator, Bibliothek OEM 1.3 und v62)
emu_radio 144 (neu 27: v2 beim Öffnen, Liste, Sender, Umschalten, Suchlauf, Favorit hinzu/weg, Stumm, Suche, v1-IDs bei radio=3 ignoriert), emu_rc51 8 (neu: SDR-Bandgruppe nur bei radio=3, nicht doppelt, andere Dienste bytegleich), emu_rc50 62, emu_rc49 16, emu_rc47 32, emu_rc45 31, emu_rc43 86, emu_rc42 50, emu_rc41 165, emu_rc39 143, emu_rc38 128, emu_rc37 99, emu_gps 69, emu_bt 29, emu_rc30/27/26/25/24/23/22/21/20, emu_rc19 PASS. Blob 75316 B (Grenze 81920).

Am Gerät ungetestet. Prüfen: Zeigt AA Sender? radio.log: kommen M-Zeilen 801e/8022/8021 vom Handy?

---

