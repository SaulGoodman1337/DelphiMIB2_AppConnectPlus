# RC30-Nav: Navigation im Kombi unter AA 1.7/6.x

Basis: RC29-BT, alle Logger bleiben (crash, gps, bt, media, nav, focus).

## Befund aus dem Gerätelog vom 01.12. ~21:00 (AA_PROTO 6.2, Telefon meldet 6.1)
- Das Telefon schickt unter 6.1 dieselben Navi-Nachrichten wie unter 1.7: 0x8006 NavigationState (Manöver-Typ, Straße, Ziel) und 0x8007 CurrentPosition (Manöver-Entfernung, Ziel-Entfernung, ETA). Format identisch, `navdec.py` dekodiert sie fehlerfrei ("Richtung Ramsloh", 412 m, ETA 20:58).
- RC29 schreibt sie schon als `U type=8006/8007` nach nav.log, und aanav liest genau diese Zeilen. **Eine neue Abbildung ist nicht nötig.**
- Grund, warum im Kombi keine echten Pfeile kamen: `mods/aanav.cfg` stand auf **test=1**. Im Testmodus zeigt aanav nur den drehenden Testpfeil („Test dir=…“) und ignoriert die AA-Daten. hmi-ext.log bestätigt das (nur `Test dir=`-Zeilen in allen drei Logs von heute Abend).
- „Failed to parse proto NavigationStatusEndpoint.cpp:28 / unexpected message on channel 9“: kam genau einmal (07:03:12), als eine der alten 1.3-Nachrichten 0x8003–0x8005 in die OEM-Bibliothek ging. Harmlos (unexpected message ist seit dem v2-Patch nur ein Logeintrag, die Führung lief weiter).

## Änderungen
1. nav.c: 0x8003–0x8005 werden zusätzlich roh als `L type=… len=… hex=…` geloggt und dann wie bisher an die Bibliothek gegeben. aanav ignoriert `L`-Zeilen. Damit sieht man beim nächsten Parse-Fehler, welche Nachricht und welches Feld unter 6.x anders ist.
2. `mods/aanav.cfg`: test=0 (Rest unverändert: force_rg=1, force_info=1, dest=1, dir_cw=1).

## Tests
emu_rc30 (18, neu: L-Zeilen), emu_rc27/26/25/24/23/22/21/20, emu_gps (23), emu_bt (29): alle OK.

## Offen
- Pfeilrichtung (dir_cw) ist am Gerät noch nicht bestätigt. Erst mit test=1 kurz kalibrieren, falls links/rechts vertauscht.
- Im Log kam bisher nur Manöver-Typ 1 (Losfahren). Abbiegen/Kreisel unter 1.7/6.x sind in aanav angenommen (androidx Maneuver.TYPE_*). Die nächste echte Fahrt mit Route liefert die Typen.
