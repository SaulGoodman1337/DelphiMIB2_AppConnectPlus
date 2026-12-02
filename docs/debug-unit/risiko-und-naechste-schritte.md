# Risikobewertung und nächste Schritte

Stand 30.11.2026. Nur statische Analyse; am Gerät wurde nichts getan.

## Was sicher nutzbar ist (keine Freischaltung nötig)

* **Entwickler-Funktionen, die Daniels Unit schon hat:** Die Unit ist eine OTP-Entwickler-Unit
  (`/tmp/developer`). AP-seitig stehen damit SD-Autorun, Telnet (bei GEM-Codierung), unsignierte
  Pakete (Exception-List) offen — das ist die Basis aller bisherigen Mods. Dafür braucht es den
  VIP-Debug-Eingang **nicht**.
* **VIP neu flashen / Recovery:** `VIPUpdate -f <img> -p 1|2` bzw. EMB + SD + `metainfo2.txt`
  schreiben VIP und alle Partitionen neu — ohne Debug-Eingang. Das ist zugleich das Sicherheitsnetz
  gegen ein kaputtes VIP-Image.
* **Serielle Konsole (UART3, 115200, ksh):** in Normal- und Notfall-Boot vorhanden; nur
  Hardware-Kontaktierung offen. Erste Stufe immer **RX-only passiv** (nur mitlesen), bevor man sendet.

## Was der Debug-Eingang zusätzlich brächte

* Nur den **interaktiven `VIPCmd`-Zugang** zur VIP-Shell (Lesebefehle wie `version`, `tasks`,
  `r <addr>`, `diag … list`, Sysman-Events). Für einen **Notfall-Reflash ist er nicht erforderlich**
  (siehe oben). Sein Nutzen wäre Diagnose/Experimente, nicht Recovery.

## Warum eine echte Freischaltung versperrt bleibt

* Das `dbg_unlock`-Geheimnis ist **16 Byte, gerätegebunden abgeleitet, nicht im Image** und durch
  **max. 3 Versuche** gegen Raten geschützt. Aus dem Dump nicht rekonstruierbar.
* `theft_enable` würde den Diebstahlschutz **scharf** schalten und damit aus der Entwickler-Unit
  faktisch eine Serien-Unit machen (AP-Protection aktiv, Debug gesperrt). `dbg_lock` sperrt den
  Zugang dauerhaft aus. **Beide niemals ausführen.**
* Das **OTP** (Dev/Prod) ist eine **unumkehrbare** Fuse. Es gibt keinen Software-Weg zurück.

## Risiken (ehrlich)

| Aktion | Risiko | Reversibel? |
|---|---|---|
| Statische Analyse (dieser Bericht) | keins | — |
| Lesender `VIPCmd version`-Test | sehr gering (nur Ausgabe/Trace) | ja |
| `dbg_unlock` mit geratenem Code | Zähler verbraucht, nach 3× Sperre bis Neustart | ja (Neustart) |
| `theft_enable` | Unit wird „Serie": AP-Protection + Debug-Sperre | **nein** (praktisch) |
| `dbg_lock` | VIPCmd dauerhaft gesperrt | nur mit gültigem Secret |
| VIP-NOR unsauber beschreiben | VIP-Brick; Recovery nur per EMB/Programmer | bedingt |
| OTP programmieren | Dev→Prod | **nie reversibel** |

AP-Protection (CRC32 über 11 feste Dateien → EMB-Notmodus) bleibt unberührt, solange keine der
geschützten Dateien verändert wird. Diese Analyse ändert keine davon.

## Empfohlener nächster Schritt — ein einziger lesender Test (nur mit Daniels ausdrücklicher Freigabe)

Die eine offene Frage ist: **Ist der VIP-Debug-Eingang an diesem Gerät trotz Entwickler-Unit
gesperrt?** (Vermutung: ja, weil `VIPCmd tdev r 4` nichts tat.) Ein rein lesender Befehl klärt das,
ohne etwas zu ändern:

```
/extbin/apps/bin/VIPCmd version
```

* Kommt im VIP-Trace/Log (VIPLogger) eine Versionsausgabe → Debug-Eingang ist **offen**, VIPCmd ist
  nutzbar.
* Kommt nichts → Debug-Eingang **gesperrt**; alle VIPCmd-Ideen (auch der Reboot über `tdev`) sind an
  diesem Gerät hinfällig, und es bleibt beim regulären Update-/Flash-Pfad.

Dieser Test schreibt nichts, verbraucht keinen Unlock-Versuch und berührt weder OTP noch
Diebstahlschutz. **Vor Ausführung Daniels Freigabe für genau diesen Befehl einholen.** Erst danach,
und nur wenn gewünscht, über die serielle Konsole oder weitere lesende Diagnosen weitergehen.

## Was wir nicht tun

* Keine Freischaltung erzwingen, kein `theft_enable`/`dbg_lock`/`dbg_unlock`-Raten.
* VIP-Firmware und AP-geschützte Dateien unverändert lassen.
* Keine OTP-Operation.
* Jeder Geräteschritt nur durch Daniel, am stehenden Fahrzeug/Prüfstand, mit vorher geprüftem
  Backup/Recovery.
