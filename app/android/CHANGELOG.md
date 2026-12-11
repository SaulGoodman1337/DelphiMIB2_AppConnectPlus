# AppConnect+ – Changelog

Quelle für die Release-Texte: `app-apk.yml` setzt beim Bau auf main alle Abschnitte seit dem vorigen
`app-v…`-Release in den Release-Text (`.github/scripts/release_notes.py`). Die App zeigt diesen Text als
Changelog an (Update-Dialog und Pakete > App-Update > „Changelog aller Versionen“).
Neue Version = neuer Abschnitt `## <version> (<datum>)` oben, ausführlich, auf Deutsch.

## 1.0.53 (2026-12-10, gesammelt, noch nicht gebaut)

**Kein „Android Auto läuft nicht über den Dongle (aa=0)“ mehr bei ruhiger AA-Sitzung (Dongle-4, ungetestet)**
- Befund Daniel 10.12. abends (Dongle-4 + 1.0.52): Jede Radio-Anfrage über den Dongle-Tunnel (Dateien, Werte, Befehle)
  brach mit „aa=0“ ab, sobald das Handy gerade still war (VW-Menü, kein Ton). `aa=1` heißt nur „das Handy hat in den
  letzten 3 s einen verschlüsselten Dienst-Frame geschickt“; der Seitenkanal ist in der Zeit aber offen. 1.0.52 hatte
  das nur in der Statusanzeige berücksichtigt, die eigentliche Anfrage (`RadioFiles.push`) prüfte weiter `aa=1`.
- Jetzt entscheidet wie in der Statusanzeige das Feld `rd=` von Dongle-4 (aa-proxy-rs Patch 0010: Sitzung läuft und
  ist bereit). Ältere Dongles und der WASM-Hook ohne `rd=` verhalten sich wie bisher. Hosttest RadioFilesTest.

**Dongle-Einstellungen ohne „mitm“ und „legacy“**
- Ab Dongle-5 hat das Dongle-Image keinen MITM- und keinen Legacy-USB-Code mehr (aa-proxy-rs Patch 0031, Daniel 10.12.).
  Die App bietet die beiden Schalter nicht mehr an; `plain_link` bleibt.

## 1.0.52 (2026-12-10, gebaut als app-v1.0.52)

**CAR-, SETUP- und SOUND-Taste öffnen die AA-Seite ohne vorheriges Öffnen der App (braucht HMI-Jar mit aakeys v4.5 + aaapp v9, ungetestet)**
- Bisher kam ohne vorherigen Handstart der App in dieser AA-Verbindung nur eine Benachrichtigung: Die App kann ihren
  Bildschirm nur aus einer laufenden Car-App-Sitzung nach vorne holen (`CarContext.startCarApp`), und AA legt diese
  Sitzung nur an, wenn die App im Launcher angetippt wird. Für Fremd-Apps gibt es keinen AA-Tastencode (PHONE geht,
  weil `KEYCODE_CALL` Googles eigene Telefon-App öffnet).
- Jetzt meldet die App dem Radio ihren Sitzungsstand (`sess 1 launcher setup` / `sess 0`). Ohne Sitzung tippt das
  Radio selbst auf den Launcher-Knopf und das App-Symbol, so wie der Fahrer (Touch über `DSIAndroidAuto2.postTouchEvent`).
  Die App wartet bis 7 s auf diese Sitzung und öffnet dann die angeforderte Seite; erst danach kommt die Benachrichtigung.
- Die Stellen von Launcher-Knopf und Symbol lernt das Radio, wenn die App **einmal überhaupt** von Hand im AA-Launcher
  geöffnet wird (nicht pro Fahrt); sie bleiben auf der SD-Karte (`mods/config/aakeys-launch.txt`).
- Jede Sitzung der drei AA-Dienste zählt jetzt (vorher nur AppConnect+, ein Start von „Fahrzeug-Einstellungen“
  oder „Cockpit“ half den Tasten nicht).

**Dongle: Test-Kernel (Mainline-Linux 7.3.8) einspielbar (ungetestet)**
- Pakete zeigt unter der Dongle-Firmware eine eigene Liste „Test-Kernel (Mainline 7.3.8)“ mit den Releases
  `dongle-ml-<n>-<datum>` (Workflow build-dongle-mainline). Das ist dieselbe Dongle-Firmware, nur mit Mainline-Linux
  statt des Rockchip-Kernels 4.19. Einspielen wie eine normale Dongle-Firmware, mit SHA-256-Prüfung.
- Der Test-Kernel wird nie als Update angeboten und taucht nicht in der normalen Dongle-Liste auf. Läuft er, sagt
  die Dongle-Sektion das und nennt die normale Firmware, mit der man zurückkommt.
- Fällt der Probestart durch (Kernel-Absturz, Hänger, kein WLAN-Hotspot, kein USB zum Radio, kein Bluetooth,
  aa-proxy-rs startet nicht), startet der Dongle nach 3 Fehlversuchen von selbst wieder die alte Partition.

**Dongle: beide Partitionen und Rückfall sichtbar (ab Dongle-4, ungetestet)**
- Pakete > Dongle-Firmware > „Version und Partitionen abfragen“ zeigt jetzt auch, von welcher Partition der Dongle
  läuft, welcher Stand auf der anderen liegt, ob gerade ein Probestart nach einem Update läuft (Startversuch x von 3)
  und ob der Dongle auf die alte Partition zurückgefallen ist. Die Daten kommen von swupdate (`/ab.json` über die
  Brücke 9997 oder direkt 10.0.0.1:8080), funktionieren also auch, wenn aa-proxy-rs auf dem neuen Stand hängt.
- Die Meldung nach dem Dongle-Update zeigt nur noch „Ok, … bytes.“ statt der verrutschten Kopfzeilen, die swupdate
  2025.05 in den Antworttext schreibt (gegen das echte swupdate geprüft, `hosttest/swupdate-real.sh`).

**Dongle-Bootbericht automatisch abholen (ab Dongle-4, Dev-Image, ungetestet)**
- Das Dongle-Dev-Image schreibt pro Boot einen Bericht nur in seinen RAM: Phasenzeiten ab Kernelstart (jedes
  init-Skript, WLAN-AP, Bluetooth, Handy-RFCOMM/WLAN/TCP, USB/AOA zum Radio, Start der Weiterleitung) plus dmesg,
  Syslog und aa-proxy-Log. Die App holt ihn in jeder AA-Sitzung über die Brücke 9999 (`GET /bootdiag`), einmal pro
  Dongle-Boot, und behält die letzten 10 auf dem Handy. Der Log-Export legt sie als `dongle/` ins ZIP. Damit lässt
  sich jede Boot- und Verbindungszeit auswerten, ohne SSH und ohne Schreibzugriffe auf die eMMC des Dongles.

**Tempolimit-Schild flackert nicht mehr im Stand (Befund Logs 10.12. 09:06)**
- Im Stand (Tiefgarage, Hof) liefert Android nur noch alle 30 s einen Standort. Die feste 10-s-Grenze setzte das
  Schild zwischen zwei Standorten auf „--“ („GPS veraltet“), der nächste Standort wieder auf 50: Kombi-Schild und
  MFA wechselten alle 30 s zwischen 50 und „kein Schild“. Jetzt gilt fahrend (ab 5,4 km/h) weiter 10 s, im Stand oder
  ohne Geschwindigkeit 75 s (`GpsStale`, Host-Test 9/9).

**Verbindung zum Radio stabil, ohne Refresh-Knopf (ungetestet)**
- Ursache für „Dongle bereit, Android Auto läuft nicht über den Dongle“ bei laufendem AA (10.12.): Der Dongle meldet
  `aa=1` nur, wenn das Handy in den letzten 3 s einen verschlüsselten Frame geschickt hat (plain_link `LIVE_MS`).
  Zeigt das Radio das VW-Menü und läuft kein Ton, schickt das Handy nur Pings → `aa=0`, obwohl der Seitenkanal zum
  Radio offen bleibt. Die App hat das als „kein Tunnel“ gewertet. Jetzt gilt der Tunnel als offen, solange das Radio
  in derselben Sitzung antwortet (Zähler `brx`/`hu` steigen); ist es länger als 8 s still, fragt die App aktiv nach
  (INFO, 2,5 s, höchstens alle 10 s). Status dann „Tunnel aktiv (Android Auto gerade still, Radio antwortet)“.
  Ab Dongle-4 (aa-proxy-rs Patch 0010) meldet der Dongle zusätzlich `rd=1`, solange die Sitzung läuft und bereit
  ist; dann entscheidet dieses Feld allein (keine aktive Prüfung), ältere Dongle-Images nutzen die Zähler-Logik.
- Statusfrage alle 2 s ohne Tunnel (vorher 5 s), alle 5 s mit Tunnel. Die WLAN-Direktsuche (Netzscan bis 10 s) läuft
  in einer eigenen Schleife und hält die Statusfrage nicht mehr auf.
- Tote Verbindung (eingefrorene App, Android hat ihre Sockets beendet): Statusfrage und Lesen werden sofort einmal
  mit einer frischen Dongle-Verbindung wiederholt. Schreiben nie doppelt (Offsets), dafür repariert die nächste
  Statusfrage die Verbindung.
- Sofort neu prüfen bei: App im Vordergrund, WLAN-Wechsel, neuer Rückverbindung vom Dongle, Bluetooth zum Radio.
  Android Auto gilt auch als verbunden, wenn sich der Dongle in den letzten 90 s per Rückverbindung gemeldet hat
  (falls CarConnection nichts meldet).
- Ein Fehler in einem Durchlauf beendet die Verbindungsschleife nicht mehr (vorher half dann nur der Knopf).
- Befehle ans Radio haben ein eigenes Schloss; ein laufender Befehl (bis 6 s) blockiert die Erkennung nicht mehr.
- debug.log: „Verbindung: … aktiv (nach x s Unterbrechung)“, „Verbindung: weg (…)“, „Tunnel: alte Verbindung tot …“.

**Auswertung Logs 10.12. 09:06 umgesetzt (ungetestet)**
- Taste (SOUND/CAR/SETUP) kurz nach dem AA-Start ging verloren: Die erste Anfrage nach dem Verbinden wurde immer
  verworfen. Jetzt wird sie ausgeführt, wenn sie laut Radio-Uhr höchstens 15 s alt ist (braucht HMI aaapp v8 mit
  `ms=` in values.txt, nächstes SD-Paket; mit altem Jar wie bisher).
- Kleine oder fehlende Dateien kosten nur noch eine Leseanfrage statt sechs (vorher 3902× open.txt und 3462×
  aa_battery „nicht vorhanden“, je 6 Anfragen, in einer Fahrt). Das Lesefenster öffnet sich erst, wenn die erste
  Antwort volle 4000 Byte brachte.
- Tasten- und Titelwahl-Abfrage: statt jede Sekunde je eine Leseanfrage auf open.txt und play.txt (meist „nicht
  vorhanden“) fragt die App einmal pro Sekunde den Ordnerinhalt von ram/aaapp ab (LIST, im Radio-Log stumm) und liest
  nur Dateien, die wirklich daliegen. Pro Fahrstunde rund 3600 Anfragen statt bisher bis zu 43 200 (je 6 READs auf zwei Dateien pro Sekunde).
- Handy-Akku in der MFA: Stock-AA schickt keinen Akkustand, die MFA zeigte dauerhaft „Handy --“. Die App schreibt ihn
  jetzt selbst ins Radio (`ram=aa_battery|<prozent> 0 <kritisch>`, bei Änderung, sonst alle 5 min) und fragt
  aa_battery nicht mehr ab.
- Tools > Verbindung: „Radio: RC43-AA6M“ heißt jetzt „Link-Protokoll“ (das feste Protokoll aus INFO, nicht die
  laufende Variante; die steht unter „Karte“).

**Werte-Cache und Abgleich im Hintergrund (ungetestet)**
- Sound, Fahrzeug und Radio zeigen sofort den letzten bekannten Stand, auch nach App-Neustart und ohne Verbindung
  (files/radio_cache.txt). Statuszeile „Stand von vor x min, wird im Hintergrund abgeglichen“.
- Beim Verbinden und danach jede Minute fragt die App im Hintergrund `snd get`, `car get`, `rad get` und liest
  sound.txt, setup.txt, radio.txt und die Live-Werte. Nach jedem Schreiben einer Einstellung wird die Datei nach
  1,5 s und 4,5 s nachgelesen, auch aus Android Auto heraus. Die Rückmeldung (✓ übernommen / ✗) bleibt.
- Fehlt eine Datei, sagt die Seite warum, z. B. „setup.txt fehlt: aasetup läuft im Radio nicht (HMI-Jar ohne aasetup,
  Schalter HMI_OFF_aasetup oder on=0)“ statt nur „Warte auf Werte“.

**Im Auto nicht vorhandene Optionen ausgeblendet (ungetestet)**
- Auto > Fahrzeug, Auto > Sound und die AA-Seiten zeigen nur, was das Radio als vorhanden meldet (Fahrzeug:
  `cs.<punkt>.a`, Sound: Wert vorhanden). Leere Gruppen entfallen. Schalter unten „Im Auto nicht vorhandene Optionen
  zeigen“ blendet sie wieder ein (gesperrt). Ohne bekannten Stand wird alles gezeigt. Ersetzt die Vorgabe vom 10.12.
  00:03 „nicht vorhandene Punkte sichtbar, aber gesperrt“.

**Tempolimit läuft immer automatisch (ungetestet)**
- Befund: Der Dienst startete nur mit der geöffneten AA-App „AppConnect+“ oder mit „VZE automatisch“; sonst blieb er
  trotz Schalter an aus („-- (aus)“). Jetzt startet er, sobald Android Auto verbunden ist, auch nach App-Neustart,
  wird alle 5 s geprüft und endet mit der Android-Auto-Verbindung (nicht mehr mit der AA-App-Sitzung).
- „Jetzt starten“ entfällt.
- Prüfung der Voraussetzungen (Daniel 10.12. 09:22): Fehlt etwas, steht auf der Startseite direkt unter dem
  Verbindungsstatus „Tempolimit kann nicht automatisch starten“ mit je einem Knopf, der genau an die richtige Stelle
  führt: Standort erlauben (Android-Dialog), „Immer erlauben“ (Standort-Seite der App), Akku-Optimierung aus
  (Android-Dialog „Akku-Optimierung ignorieren?“), Benachrichtigungen an (Dialog, sonst Benachrichtigungs-Seite der
  App). Geprüft wird bei jeder Rückkehr in die App; ist alles erfüllt oder der Tempolimit-Schalter aus, verschwindet
  der Hinweis.
- „Weg keiner“ trotz offenem Tunnel bei stillem AA ist mit dem Verbindungs-Fix ebenfalls behoben.

**Log-Export: Radio packt selbst, ZIP wird gespeichert statt geteilt (ungetestet)**
- Tools > Logs & Protokoll > „Exportieren und speichern“: Das Radio packt mods/log selbst (tar + gzip, SD-Paket mit
  mods/bin/logpack), die App holt nur noch EIN komprimiertes Archiv über den Tunnel statt jede Datei einzeln
  (vorher 137 Dateien, jitter.log allein 15 MB). Text-Logs schrumpfen dabei auf etwa ein Zehntel.
- Die App packt das Archiv auf dem Handy in eine normale ZIP um (Ordner log/ wie bisher, dazu handy/) und legt sie
  direkt in Download/AppConnectPlus/ ab. Teilen ist nur noch optional („Gespeicherte ZIP teilen“).
- Das Radio packt mit fester niedriger Priorität (2, unter AA-Video/-Ton auf 10–22 und HMI auf 6–8), damit
  AA, Ton und Bild nicht gestört werden, und schreibt das Archiv bevorzugt in die RAM-Disk statt auf die Karte.
- Meldet das Radio beim Packen eine Warnung (z. B. eine unlesbare Datei), steht sie in export-fehler.txt; das
  Archiv wird trotzdem genommen.
- BT-Traces (btdts/, SCO-Mitschnitte alter Telefonate) und Persistenz-DBs (pers-*, enthalten BT-Kopplungsdaten)
  kommen nur noch mit eigenem Häkchen mit (Standard aus). Sie waren am 10.12. 12 von 22 MB des Exports.
- Fehlt logpack auf der Karte (älteres SD-Paket) oder meldet es einen Fehler, holt die App die Dateien wie bisher
  einzeln; der Grund steht in export-fehler.txt in der ZIP.

**AA-Dashboard „AC+ Dashboard“ modern überarbeitet**
- Neuer Seitenaufbau: Kopfzeile mit Seitenname und rechts kleinen Zusatzwert-Chips (Icon + Wert aus der
  Kompaktauswahl, nur Werte, die die Seite nicht schon zeigt). Fußzeile mit Linkzustand (Tunnel/WLAN direkt,
  Alter der Radiowerte in Sekunden) und Seiten-Pillen.
- Instrumente als Karten mit Material-Icon und Name im Kopf und einer Infozeile unten: Tiefst- und
  Höchstwert seit Seitenaufruf und Trendpfeil der letzten 10 s. Der Warnbereich ist auf der Skala rot
  markiert. Das Raster wählt die Spaltenzahl passend zur Fläche und zum Anzeigestil (Ring/Zeiger quadratisch,
  Balken/Digital breit), dadurch mehr Information auf der kleinen AA-Fläche.
- Weiche Übergänge: Beim Blättern gleiten alte und neue Seite in 320 ms seitlich (abbremsend), die aktive Pille
  wächst mit, die neue Seite füllt ihre Anzeigen von unten. Zahlen zählen gedämpft mit, Warnfarbe und das
  Abdunkeln veralteter Werte blenden weich über. Während einer Animation zeichnet das Dashboard mit 60 statt
  30 Bildern/s. Die Startanimation (Vollausschlag) läuft nur noch beim Öffnen, nicht bei jedem Blättern.
- Kompaktansicht (geteilter Bildschirm) und Startbildschirm-Widget im selben Stil: Icon, mitzählende Zahl,
  Trendpfeil.
- Neue optionale **Diagnose-Seite** (letzte Seite) als Text mit Icons und Ampelfarben: Android Auto, Link zum
  Radio, Weg, WLAN direkt, Hook, Dongle und Brücke, Alter der Radiowerte, SD-Paket und RC-Variante, Radio,
  Dongle-Latenz (Handy-Ping, Funk-Nachricht, USB-Schreiben, TCP-RTT, USB-Stau/Retransmits aus
  `/latency-stats`, nur abgefragt solange die Seite sichtbar ist, alle 5 s), OBD, GPS, App-Version, Surface
  und Bildrate. Cockpit: Schalter „Diagnose-Seite im Auto“ (Standard an) und „Zusatzwerte in der Kopfzeile“.
  Die Diagnose-Seite erscheint auch in der Vorschau als eigener Chip.

**Fahrzeug-Einstellungen in AA moderner, mit Symbolen (ungetestet)**
- Startseite ist jetzt ein Kachelraster mit farbigen Symbolen: Licht, Spiegel & Wischer, Öffnen & Schließen,
  Einparken & Assistenz, Kombi-Anzeige, Radio, Service & Reifen (je Kachel ein aktueller Wert). Passen nicht alle
  Kacheln auf eine Seite, führt „Weitere“ weiter.
- Jede Einstellung hat ein eigenes Symbol (Material Symbols), Gruppenzeilen eine farbige Kachel.
- Neue Seite „Service & Reifen“: Inspektion, Ölwechsel, Ölwechsel-Reset, Werkseinstellungen, Reifen (SET).

**SETUP-Taste öffnet die Radio-Einstellungen in Android Auto (ungetestet)**
- Kurzer Druck auf SETUP am Radio (mit verbundenem AA, SD-Paket mit aakeys v4.4) holt AA nach vorne und öffnet die
  AA-App „Fahrzeug-Einstellungen“ direkt auf der neuen Seite „Radio-Einstellungen“ (Anzeige, Uhrzeit und Datum,
  Einheiten). Lang gedrückt bleiben die VW-Systemeinstellungen. Ohne laufende App-Sitzung erscheint eine
  AA-Benachrichtigung „Radio-Einstellungen öffnen“.

**Dongle-Seite: „Lesen“ bricht nicht mehr mit „Software caused connection abort“ ab**
- Eine Anfrage an den Dongle nimmt bei einem Verbindungsfehler bis zu dreimal die nächste Brückenverbindung.
  Ursache: eine Verbindung, die im Hintergrund in der Warteschlange lag, kann beim Benutzen schon tot sein
  (Dongle hat sie geschlossen oder Android hat die Sockets der eingefrorenen App beendet). Beim zweiten
  Antippen ging es bisher schon, jetzt beim ersten.
- Anfragen an den Dongle laufen nacheinander statt gleichzeitig: Der Dongle öffnet immer nur eine
  Brückenverbindung, „Lesen“ und die Live-Abfrage haben sich darum gestritten („Dongle nicht erreichbar“).
- „Latenz live“ ist jetzt ein Schalter mit Zustand („Latenz live: AN/aus“) und zeigt, wann zuletzt abgefragt
  wurde oder warum die letzte Abfrage fehlschlug. „Maximal“ und „Kompatibel“ sehen gleich aus, damit kein
  Profil als aktiv erscheint (die Knöpfe setzen nur Werte, sie zeigen keinen Zustand).
- **Dongle-Systemwerte** (ab Dongle-4, `GET /sysinfo`): CPU-Takt aktuell/max und Governor, CPU-Last gesamt und
  von aa-proxy, CPU-Tiefschlaf an/aus, Spannung (vdd_arm), Temperatur, RAM, Laufzeit, tatsächliche
  WLAN-Kanalbreite mit Band/Kanal/Sendeleistung, Funkwerte des Handys (Signal, TX/RX-Bitrate, Retries,
  Fehler) und ob der SDIO-Schlaf aus ist.
- **Dev-Kanal: alles automatisch.** Ist auf dem Dongle ein Dev-Image (Kanal aus GET /version) oder in der App
  der Dongle-Kanal dev gewählt, liest die Dongle-Seite beim Start von Android Auto alles selbst, ist
  aufgeklappt und hält Latenz und Systemwerte alle 10 s aktuell, ohne „Lesen“. Stabil bleibt manuell.
- Profil „Maximal“ setzt „Handy wach halten“ jetzt auf 0: Die Laufzeit Radio↔Handy lag am 10.12. bei 6 ms
  (ruhiges Bild 8 ms) ohne Ping, das Handy-WLAN döst unter Android Auto also nicht.


**Fester Handy-Hotspot für das Radio (dauerhafter Hotspot am Stock-Pixel)**
- Tools > Verbindung: neuer Schalter „Fester Handy-Hotspot statt App-Hotspot“ mit Feldern für Hotspot-Name und
  Passwort (einmal eintragen; Android gibt die Hotspot-Zugangsdaten normalen Apps nicht heraus).
- Ist er an, startet die App keinen Local-Only-Hotspot mehr. Solange WLAN direkt fehlt und der Tunnel läuft, schickt
  sie die Daten des festen Hotspots ans Radio (`wlanap=… p`). Das Radio verbindet sich und behält das Netz in seinen
  bekannten Netzen; ab dann verbindet es sich bei jedem Start selbst mit dem Hotspot, auch ohne Tunnel und ohne MITM.
- Befund 10.12. (Startseite „Radio nicht gefunden, Scan … 10.189.152.0/24: 0 Treffer“): Am Stock-Pixel läuft der
  normale Hotspot dauerhaft; daneben lässt Android keinen Local-Only-Hotspot zu (ERROR_INCOMPATIBLE_MODE), also bekam
  das Radio nie Zugangsdaten und kennt den neuen Hotspot nicht. Die App sagt das jetzt im Status und verweist auf
  „Fester Handy-Hotspot“.
- debug.log: „WLAN fest: …“ mit Hotspot-Schnittstellen am Handy, Sendungen und Rückmeldung des Radios.
- Pixel-Einstellung: „Kompatibilität erweitern“ an (Radio kann nur 2,4 GHz), Sicherheit WPA2 oder WPA2/WPA3,
  „Hotspot automatisch deaktivieren“ aus. Braucht die HMI-Erweiterung mit aawlan v2 (nächstes SD-Paket).

**Flash-Benachrichtigung verschwindet nach dem Ende**
- Bis 1.0.51 blieb nach einem SD-Paket-Upload die Meldung „Hochladen 99 % … Abbrechen“ stundenlang stehen
  (Daniel 10.12., SD-76). Ursache: Die letzte Aktualisierung mit dem Endstand kam unmittelbar nach der letzten
  Fortschrittsmeldung und fiel unter Androids Ratenlimit für Benachrichtigungen, die Fortschrittsmeldung blieb
  nach dem Lösen vom Vordergrund-Dienst unverändert liegen.
- Jetzt wird die Fortschrittsmeldung am Ende sicher entfernt (Vordergrund mit REMOVE beenden + cancel). Der
  Endstand erscheint als eigene kurze Meldung, die nach 60 s von selbst verschwindet (Fehler und Abbruch nach
  15 min, Antippen schließt sie). Gilt für SD-Flash, Dongle-Update und Backup-Download.

## 1.0.51 (2026-12-10)

**SD-Einstellungen komplett neu: Tools > „SD-Einstellungen“ (ungetestet)**
- Alle Schalter und cfg-Werte der SD-Karte an einer Stelle, in 16 Gruppen (Android Auto, Bild und Leistung, Ton,
  Dienste ans Handy, GPS, Touch und Layout, App/WLAN/Bluetooth, Kombi und MFA, Kombi-Navigation, Tasten, Benachrich-
  tigungen, Rückfahrlinien, CarPlay, HMI-Erweiterung, Einmalige Installationen, Protokolle). Jeder Wert hat eine
  Erklärung, den Schlüssel in der Datei und ein Etikett, ab wann er wirkt (HMI ≤ 10 s, nächster AA-Start, CarPlay-Start,
  Radio-Neustart, einmalig).
- Oben Status, Paket und AA-Variante beim Start (umschaltbar). Suche über Name, Schlüssel und Beschreibung, Filter
  „Nur Logger (Dev)“. Unbekannte alte Schalterdateien auf der Karte werden angezeigt und können gelöscht werden.
  Experten: jede cfg-Datei als Text bearbeiten.
- Die Seite ist immer vollständig sichtbar; ohne Verbindung steht jeder Wert auf „unbekannt“ und alles ist gesperrt.
- **Rückmeldung:** Jede Änderung wird geschrieben und sofort von der Karte zurückgelesen. Nur wenn der gelesene Wert
  stimmt, steht „✓ gespeichert und geprüft“, sonst „✗ …“ mit Grund. aa.cfg wird auch in der RAM-Kopie gesetzt.
  Braucht ein Wert einen Neustart, erscheint oben „Radio neu starten“.
- Ersetzt die alten Editoren „Einstellungen“ und „Schalter“ in den Werkzeugen.

**Livelog: Tools > „Livelog“ (ungetestet)**
- Zeigt neue Zeilen der Logdateien in mods/log live (jede Sekunde), ohne Download. Module nach Gruppen wählbar
  (bis zu 8 gleichzeitig), bei hmi-ext.log zusätzlich nach HMI-Komponente (aaradio, aacar, aakeys …).
- Fehler rot, Warnungen gelb, Textfilter, „Nur Warnungen/Fehler“, Pause, Leeren, Teilen, Mitlaufen ans Ende.
- Beim Öffnen die letzten ~6 KB je Datei; gelesen wird nur, solange die Seite offen ist. Neu begonnene Dateien
  (Rotation) werden erkannt.

**Neue Navigation: fünf Bereiche statt sechs (ungetestet)**
- Unten jetzt Start · Auto · Cockpit · Pakete · Tools. „Sound“ und „Fahrzeug“ sind im neuen Bereich **Auto**
  zusammengefasst, oben schaltest du zwischen den Seiten um (Reihenfolge Radio · Sound · Fahrzeug).
  Nur die sichtbare Seite fragt das Radio ab. Auto öffnet die zuletzt benutzte Seite.
- Benachrichtigungen, die früher den Tab Fahrzeug geöffnet hätten, öffnen Auto > Fahrzeug.

**Radio im Handy: neue Seite Auto > „Radio“ (ungetestet, braucht HMI-Erweiterung mit aaradio v4 / aaapp v7)**
- Oben der laufende Sender (Name, Frequenz, „spielt“ oder „Quelle ist nicht das Radio“), Wiedergabe/Pause
  (Pause gibt die Quelle an Android Auto zurück) und vorheriger/nächster Sender der Senderliste im selben Band.
- Frequenz: Umschalter UKW/MW, Schieberegler (UKW im 100-kHz-Raster, MW 9 kHz, gesendet beim Loslassen) und −/+
  im Feinschritt (UKW 50 kHz).
- Favoriten = die VW-Speicherplätze (dieselben wie im VW-Radio und in der AA-Radio-App). Antippen stellt den Sender
  ein. Bearbeiten-Modus: Platz nach oben/unten verschieben (die anderen rücken nach), umbenennen, löschen, aktuellen
  Sender auf einen leeren Platz speichern. Das Umbenennen gab es im VW-Radio bisher nicht (nur „Sendername
  fixieren“ = RDS-Name einfrieren); der eigene Name bleibt, bis der Platz neu belegt wird.
- Senderliste des Radios: Antippen stellt ein, Stern speichert auf den ersten freien Platz.
- Jede Änderung zeigt die Rückmeldung wie bei Fahrzeug/Sound („wird gesetzt …“, „✓ übernommen“, „✗ …“): Erfolg erst,
  wenn das Radio den neuen Sender bzw. Speicherplatz, Namen oder die neue Reihenfolge zurückmeldet.
- Die Seite ist immer vollständig sichtbar; ohne Verbindung bleiben die Werte leer und alles ist gesperrt.

**Rückmeldung nach jedem Schreiben (Fahrzeug und Sound, Handy und AA, ungetestet)**
- Unter jedem Schalter, Regler und jeder Auswahl steht nach einer Änderung „wird gesetzt …“, danach
  „✓ übernommen“ (grün) oder „✗ …“ (rot). Erfolg heißt: Das Radio hat den Befehl angenommen UND der vom Radio
  zurückgelesene Ist-Wert (Datapool, den das Steuergerät bestätigt) entspricht dem Wunsch. Fehler: Antwort ERR
  des Radios (z. B. „gerade nicht verfügbar“), keine Antwort, oder nach 8 s steht noch der alte Wert
  („nicht übernommen (Ist: x)“). Aktionen ohne Wert (Resets) zeigen „✓ vom Radio ausgeführt“, Uhrzeit/Datum −/+
  gilt als übernommen, sobald sich der Ist-Wert ändert. Das Ergebnis bleibt 6 s stehen.
- Gemeinsamer Mechanismus `data/WriteCheck.kt`, nutzbar für alle weiteren Einstellungs-Seiten.

**Fahrzeug-Tab immer vollständig (ungetestet)**
- Aufbau wie der Sound-Tab: die ganze Seite ist immer sichtbar, auch ohne Verbindung (Werte dann „--“,
  Bedienung gesperrt). Was das verbundene Radio als nicht verbaut meldet, steht gesperrt mit „im Auto nicht vorhanden“ da.
- „Dashboard“ heißt jetzt „Cockpit“, „Werkzeuge“ heißt „Tools“ (vorher abgeschnitten).

**Tools neu sortiert und aufgeräumt (ungetestet)**
- Kopfkarte wie bei Sound/Fahrzeug mit Verbindungsstand und „Neu prüfen“.
- Statt 17 Karten untereinander eine Übersicht in vier Gruppen: *Radio & SD-Karte* (SD-Einstellungen,
  Livelog, Radio-Backup), *Verbindung* (Verbindung zum Radio, Dongle), *Funktionen im Auto* (Nachrichten & Playlist,
  Tempolimit-Schild, VZE-Modul, OBD-Adapter), *App & Diagnose* (Logs & Protokoll, Darstellung, AA-Flags).
  Jede Zeile zeigt den aktuellen Zustand; Tippen öffnet das Werkzeug als eigene Seite mit Zurück.
- Radio-Werkzeuge ohne Verbindung sind blass markiert („Radio nicht verbunden“).
- Schneller und sparsamer: Es wird nur die geöffnete Seite aufgebaut. Vorher las der Tab beim Öffnen sofort
  den Backup-Zustand vom Radio und prüfte alle 2 s den Benachrichtigungsstatus, auch wenn alles zugeklappt war.
- Lange Erklärtexte stehen hinter „Wie funktioniert das?“.
- Entfernt: das doppelte „App-Update“ (steht vollständig unter Pakete).
- Verschoben: GitHub-Token nach Pakete > „GitHub-Zugang“; Schalter „Navi-Vorschlagskarte“ von den
  Root-Flags ins Cockpit unter die Kompaktansicht (er zeigt genau diese Werte und braucht kein Root).
- Log-Export und App-Protokoll sind jetzt eine Seite „Logs & Protokoll“, mit Knopf zum Livelog.
- Die alten Roh-Editoren für cfg-Dateien und Schalter sind ersetzt durch die neuen SD-Einstellungen.

## 1.0.50 (2026-12-09)

**VW-Einstellungen im Handy: neuer Tab „Fahrzeug“ (ungetestet)**
- Unten zwischen „Sound“ und „Pakete“. Er zeigt dieselben Einstellungen wie die AA-App „Fahrzeug-Einstellungen“:
  VW-Fahrzeugmenü (Licht, Spiegel und Wischer, Öffnen und Schließen, Einparkhilfe, Auto Hold,
  Multifunktionsanzeige), Radio-Anzeige, Uhrzeit und Datum, Einheiten sowie Ölwechsel-Reset und
  Fahrzeug-Werkseinstellungen (mit Rückfrage), dazu der Service-Stand.
- Schalter, Auswahl-Chips, Schieberegler (Wert geht beim Loslassen ans Radio) und −/+ für Uhrzeit, Datum und
  Zeitzone. Es erscheint nur, was das Radio als vorhanden meldet.
- Gleicher Weg wie in AA (Befehl „car …“ über die Verbindung zum Radio); braucht das SD-Paket mit aasetup.

**Dongle-Firmware: installierten Stand vom Dongle lesen (ungetestet)**
- Ab Dongle-2 meldet der Dongle seine Paketkennung: `GET /version` (über die Brücke 9999) enthält das Feld
  `image` mit der ersten Zeile von `/etc/image-version`, z. B. „dongle-2-20261209 dev 1a2b3c4“ (aa-proxy-rs-
  Patch 0008, build-dongle.yml schreibt die Datei vor dem Bau).
- „Version vom Dongle abfragen“ liest das Feld und übernimmt den Tag als installierten Stand. Damit stimmt
  „Neu: Dongle-n“ auch, wenn der Dongle anders als über die App aktualisiert wurde. Dongle-1 hat das Feld
  noch nicht; dann bleibt es beim zuletzt über die App eingespielten Release.

## 1.0.49 (2026-12-09)

**Dongle-Seite (Werkzeuge → „Dongle (aa-proxy)“)**
- Die App spricht jetzt direkt mit dem AAWireless-Dongle (aa-proxy-rs): Der Dongle verbindet sich während
  Android Auto von sich aus auf Port 9999 zum Handy und leitet auf seine Web-API weiter (wie Port 9998 für den
  Tunnel). Die App hört ab dem Start auf 9999. Die aa-proxy-Companion-App darf den Port nicht belegen.
- „Lesen“: Version und die freigegebenen Einstellungen (Kanalbreite, USB-Transfergröße, USB-Pipelining,
  Handy wach halten, TCP-Quickack, Latenzstatistik, Statistik-Intervall, plain_link, MITM, quick_reconnect,
  legacy, debug). Antippen ändert einen Wert (`POST /config-entry`); gilt nach Dongle-Neustart.
- „Latenz live“ (nur Dongle-Dev-Image mit `latency_stats`): alle 10 s Handy-Ping p90 (über 60 ms = Handy-WLAN
  döst), Funkstrecke je Nachricht p90, USB-Schreiben p90, TCP-RTT, USB-Stau, Retransmits und Spitzen über 50 ms.
- Latenzprofil „Maximal“ (80 MHz, 16-KiB-USB, Pipelining, Handy wach halten 25 ms, Quickack) und „Kompatibel“
  (alles wie Upstream), dazu „Neustart“ des Dongles. Passt zum Dongle-Latenzpaket (buildroot `dongle-latenz`).

**Dongle-Firmware über die App aktualisieren (Pakete → „Dongle-Firmware“, ungetestet)**
- Daniel 09.12.: Der Dongle ist das dritte Produkt neben App und SD-Paket und muss sich wie diese über die App
  aktualisieren lassen. Quelle sind die GitHub-Releases `dongle-<n>-<datum>` (Workflow build-dongle.yml) mit
  der Datei `aaw1-cs317-dongle-<n>.swu` und den Kopfzeilen Kanal/Paket/SWU-SHA-256.
- Eigener Kanal Stabil | Dev wie bei den SD-Paketen: Stabil ist ein eigener Bau ohne Testwerkzeuge (iperf3),
  darum zeigt jeder Kanal nur seine eigenen Releases. Standard Dev.
- „Auf den Dongle“: Die App lädt die .swu, prüft die SHA-256 gegen die Zeile im Release (ohne Zeile oder bei
  Abweichung wird nichts übertragen) und lädt sie per `POST /upload` (multipart, wie die swupdate-Webseite) an
  swupdate 2025.05 auf dem Dongle. Weg 1: die Rückwärts-Brücke Port 9997 (aa-proxy-rs verbindet sich während
  einer AA-Sitzung selbst zum Handy und leitet auf swupdate 127.0.0.1:8080), die App hört dafür ab dem Start
  auf 9997. Weg 2, wenn innerhalb von 15 s keine Brücke kommt: direkt `10.0.0.1:8080` (Handy ohne AA im
  Dongle-WLAN). Fortschritt, KB/s, Restzeit und Abbrechen wie beim SD-Flash (Vordergrund-Dienst).
- swupdate schreibt die inaktive Partition und startet den Dongle danach selbst neu (`postupdatecmd`), AA ist
  rund eine Minute weg. Startet das neue System nicht, bootet U-Boot die alte Partition (altbootcmd). Die
  Einstellungen des Dongles bleiben.
- Das Image trägt seine Paketnummer noch nicht in sich (`GET /version` liefert nur die aa-proxy-rs-Version,
  Knopf „Version vom Dongle abfragen“). Darum merkt sich die App das zuletzt erfolgreich eingespielte Release
  und zeigt „Neu: Dongle-n“, wenn im Kanal ein anderes neuer ist.
- Technisch: `DongleHttp.upload` (exakte Content-Length, swupdate braucht sie für die Gesamtlänge), Hosttest
  mit nachgebautem swupdate hinter der Brücke; `ReverseBridge.swupdate()` (9997); `Releases`: dongle-* mit
  .swu, `Release.sha256`; Paketnummer dongle-<n> in `UpdateLogic.tagNumber`.

## 1.0.48 (2026-12-09)

**Nachtrag nach Daniels Antworten (09.12. abends, ungetestet)**
- „Fahrzeug-Einstellungen“ hat neue Gruppen aus dem Radio-SETUP: Anzeige (Helligkeit in 5 Stufen,
  Tag-/Nachtmodus, Annäherungssensor, Uhr im Standby), Uhrzeit und Datum (Stunde, Minute, Tag, Monat, Jahr
  mit −/+, Zeitquelle Manuell/GPS, Zeitzone, Sommerzeit, Sommerzeit automatisch, 12/24 h, Datumsformat) und
  Einheiten (Entfernung, Geschwindigkeit, Temperatur, Volumen, Verbrauch, Reifendruck). Gezeigt wird nur, was
  das Radio als vorhanden meldet (VW-Datapool „…_OPTION_AVAILABLE“).
- Neue Gruppe „Service und Werkseinstellungen“: Ölwechsel-Service zurücksetzen und Fahrzeug-Werkseinstellungen,
  jeweils mit Rückfrage wie beim Bordcomputer-Reset.
- Kachel „Fahrzeug“ in AppConnect+ öffnet dieselben Seiten. Sie ersetzt die Kachel „Reifen“, damit das Gitter
  bei 6 Kacheln bleibt (mehr zeigen viele AA-Hosts beim Fahren nicht); „Reifen“ ist jetzt eine Zeile in „Fahrzeug“.
- CAR-Taste am Radio (kurz, mit verbundenem AA) öffnet die AA-App „Fahrzeug-Einstellungen“ (SD-Paket mit
  aakeys v4.3 nötig); lang gedrückt bleibt das VW-Fahrzeugmenü.

**Neue AA-App „Fahrzeug-Einstellungen“ (VW-Menü CAR → Einstellungen, ungetestet)**
- Dritter Eintrag im Android-Auto-Startbildschirm (eigener CarAppService, Kategorie IOT, Zahnrad-Symbol),
  neben „AppConnect+“ und „AC+ Dashboard“.
- Gruppen wie im VW-Menü: Licht (Einschaltzeitpunkt, Fahrlicht bei Regen, Tagfahrlicht, Kurvenlicht,
  Light Assist, Komfortblinken, Reiselicht, Instrumenten- und Fußraumbeleuchtung, Coming/Leaving Home),
  Spiegel und Wischer, Öffnen und Schließen (Komfortöffnung, Entriegeln, Auto-Verriegeln/-Entriegeln,
  Regenschließen …), Einparkhilfe (automatisch aktivieren, Lautstärke/Klang vorn/hinten), Auto Hold,
  Multifunktionsanzeige (welche Werte das Kombi zeigt, Zurücksetzen „Seit Start“/„Langzeit“ mit Rückfrage),
  Service (Inspektion/Ölwechsel in Tagen/km) und Reifen (SET).
- Es erscheinen nur Punkte, die das Radio als im Auto vorhanden meldet (wie im VW-Menü). Ausgegraute Punkte
  zeigen „gerade nicht verfügbar“.
- Braucht die HMI-Komponente aasetup im SD-Paket (ab dem nächsten SD-Paket, Schalter auf der GEM-Seite
  „AA Fahrzeug-Einstellungen“). Das Radio löst dieselben HMI-Events aus wie das VW-Fahrzeugmenü.
- Befehle an das Radio (Sound, Fahrzeug, Reifen) laufen jetzt streng nacheinander über die eine Befehlsdatei
  (vorher konnten Sound- und Reifenbefehl sich theoretisch überschreiben).

**Benachrichtigungen und Playlist in der MFA (Wunschliste 1 und 2, ungetestet)**
- Neuer Benachrichtigungszugriff (`NotifyListener`): Werkzeuge > „Nachrichten und Playlist in der MFA“
  hat einen Knopf „Benachrichtigungszugriff erlauben“, der die passende Android-Einstellung öffnet.
- Neue Benachrichtigungen, die während einer Android-Auto-Verbindung eingehen, gehen als kleine Datei
  (`ram/aaapp/notif.txt`, die letzten 10, neueste zuerst) ans Radio. Ausgefiltert werden laufende
  Benachrichtigungen, Gruppen-Zusammenfassungen, Medien-Steuerungen, Navigation/Dienste/Fortschritt
  sowie System, Play-Dienste, Android Auto und die App selbst. Bei Messengern (MessagingStyle) wird
  der Text der letzten Nachricht genommen. Wiederholungen mit gleichem Text werden nicht erneut gesendet.
- Das Radio (HMI-Komponente aanotif, SD-Paket nach SD-73) zeigt jede neue Benachrichtigung einige
  Sekunden auf der Audio-Seite der MFA und listet sie im Telefonmenü des Kombis unter „Nachrichten“.
  Benachrichtigungen, die älter als 2 Minuten sind (z. B. vor dem Verbindungsaufbau), erscheinen nur
  in der Liste, nicht als Popup.
- Playlist: Die App liest per MediaSession die Warteschlange der spielenden Musik-App (bis 20 Titel um
  den aktuellen herum) und schreibt sie nach `ram/aaapp/queue.txt`. Im Telefonmenü des Kombis zeigt
  „Playlist“ die Titel, der laufende hat „> “ davor. OK am Lenkrad schreibt die Wahl nach
  `ram/aaapp/play.txt`, die App springt mit `skipToQueueItem` zum Titel und löscht die Datei.
- Beide Teile einzeln abschaltbar (Schalter in derselben Karte), Standard an.
- App-Auswahl (Daniel 09.12., F7): Standard sind nur ausgewählte Apps (Vorauswahl WhatsApp, Signal, Telegram,
  Google Messages, Telefon, Messenger, Instagram, Threema). „Apps auswählen“ zeigt alle startbaren Apps mit
  Haken; der Schalter „Alle Apps“ lässt jede App durch (die Systemfilter gelten weiter).

## 1.0.47 (2026-12-09)

**Radio-Backup (fs0) aus der App starten und aufs Handy laden (ungetestet)**
- Werkzeuge > Radio-Backup (fs0) zeigt, ob auf der SD-Karte schon ein geprüfter fs0-Dump liegt
  (Ordner `backup/<datum>-fs0/`, Ergebnis „FERTIG OK“), mit Dateiliste und Größen. Läuft ein Backup,
  aktualisiert die Seite alle 5 s.
- „Backup auf dem Radio starten“ legt den Auftrag `ram/aaapp/backup.req` ab; `backup.sh watch` auf dem
  Radio holt ihn innerhalb von 5 s ab. Liegt schon ein Dump, fragt die App, ob trotzdem ein neuer
  angelegt werden soll („start neu“). „Auf der Karte prüfen“ liest alle Teile auf dem Radio zurück.
  Auf dem Radio wird nur gelesen (fs0 + /ffs als tar), geschrieben nur auf die Karte.
- „Aufs Handy laden“: Vordergrund-Dienst (wie das Flashen, mit Fortschritt, KB/s, Restzeit und
  Abbrechen) holt alle Dateien über den Tunnel nach Download/AppConnectPlus/<ordner>/, dazu
  SHA256SUMS.txt, info.txt und ERGEBNIS.txt. Jede Datei wird beim Laden mit SHA-256 gerechnet und mit
  SHA256SUMS.txt des Dumps verglichen; Abweichungen stehen in der Meldung. Bei Abbruch oder Fehler wird
  die halb geladene Datei gelöscht.
- Technisch: neues `RadioFiles.readTo` streamt eine Datei in Reihenfolge und hält nur das Lesefenster
  (6 × 4000 Byte) im Speicher, damit auch große Abbilder (bis 1 GiB je Teil) kein RAM-Problem sind.
- Braucht ein SD-Paket mit `backup.sh watch` und `mibdump` (Radio-Seite vom 09.12., ab dem nächsten
  SD-Paket nach SD-72). Fehlt sie, sagt die Seite das.

**Kein Probelauf/Rückfall mehr beim Einspielen (delphi.sh v3)**
- Die Knöpfe „Bestätigen“ und „Rückfall“ auf der Pakete-Seite sind weg, ebenso die Texte zum
  automatischen Rückfall. delphi.sh v3 (SD-Paket ab 09.12.) spielt ein hochgeladenes Paket beim nächsten
  Start ein, der vorherige Stand liegt in aaflash/old. Zurück geht es durch Einspielen eines älteren
  Pakets aus der Liste.

**SD-Kanal: Stabil ist ein eigener Bau**
- Gibt Daniel ein SD-Paket frei, baut build-sd ein eigenes Stabil-Paket (eigene Nummer, ohne Logger und
  Testdinge wie die GStreamer-Probe). Das Dev-Paket bleibt Dev. Deshalb zeigt der SD-Kanal Dev jetzt nur
  Dev-Pakete und Stabil nur Stabil-Pakete (bei der App bleibt es bei „Dev zeigt alles“, weil dort dieselbe
  APK freigegeben wird).
- Kanalwechsel in beide Richtungen: Steckt auf der Karte ein Paket des anderen Kanals, bietet die App beim
  Verbinden das neueste Paket des gewählten Kanals an, auch wenn es eine kleinere Nummer hat.

## 1.0.46 (2026-12-09)

**Pakete: neueste zuerst, kein Angebot eines älteren SD-Pakets mehr**
- Die Paketliste zeigte SD-68 vor SD-70 (Screenshot Daniel 09.12. 08:37). Ursache: Die App übernahm die
  Reihenfolge der GitHub-API. Die sortiert nach `created_at`, und das ist bei Releases der Zeitpunkt des
  Commits, auf den der Tag zeigt, nicht der Bauzeitpunkt. SD-68 hing an einem jüngeren Commit als SD-70.
- Schlimmer als die Optik: Die Update-Prüfung (`UpdateLogic.newerSd`) nimmt den ersten Eintrag als
  „neuestes Paket“. Mit Karte SD-70 hätte sie SD-68 als Update angeboten.
- Jetzt sortiert `Releases.fetch()` selbst: SD-Pakete nach Datum im Tag, dann Paketnummer (absteigend),
  App-Versionen numerisch absteigend. Host-Test `UpdateLogicTest` prüft die Reihenfolge und dass mit
  Karte SD-70 kein Angebot kommt.

## 1.0.45 (2026-12-09)

**Sound: SOUND-Taste am Radio öffnet die Sound-Seite in Android Auto**
- Kurzer Druck auf die SOUND-Taste des Radios (Tastatur 13, Taste 86 = KEY_TONE), solange Android Auto
  verbunden ist: AA kommt nach vorne und AppConnect+ öffnet seine Seite „Sound“. Langer Druck = VW-Soundmenü
  wie bisher (aakeys `long=1`). Mit CarPlay bleibt die Taste bei VW.
- Weg: Die HMI-Erweiterung (aakeys v4.2) schreibt `/ramdisk/sdmods/aaapp/open.txt` („<ms> sound“). Die App liest
  die Datei jede Sekunde über den Tunnel bzw. WLAN direkt, löscht sie und ruft `CarContext.startCarApp` mit der
  eigenen Komponente auf; AA holt die App nach vorne, `Session.onNewIntent` öffnet die Seite. Android Auto selbst
  kennt keinen Tastencode, der eine bestimmte Fremd-App öffnet, daher dieser Umweg.
- War AppConnect+ in dieser AA-Verbindung noch nie offen (keine App-Sitzung), erscheint in AA eine
  Benachrichtigung „Sound öffnen“; ein Tipp startet die App direkt auf der Seite.
- Eine Anfrage, die beim Verbindungsaufbau schon auf dem Radio lag, wird nur gelöscht, nicht ausgeführt.
- Braucht das SD-Paket mit aakeys v4.2 (SD-70) und eine stehende Verbindung zum Radio.

**Sound: AA-Seiten neu gestaltet**
- Startseite „Sound“: Klangcharakter und Klangfokus mit großem Vorschaubild (aktuelle Klangkurve,
  Hörposition im Innenraum), Lautstärke mit den wichtigsten Werten, Schalter mit Symbolen.
- Klangcharakter und Klangfokus als Kachelraster: Authentic/Soft/Dynamic/Speech mit Kurvenbild und
  Kurzbeschreibung, Fahrer/Beifahrer/Alle/Hinten mit Innenraumbild, jeweils plus „Individuell“. Das aktive
  Preset ist hervorgehoben (✓). Die Kurvenbilder der Presets sind symbolisch, der echte Frequenzgang ist VW-intern.
- Reglerzeilen zeigen den Pegel als Balken (▰▰▰▱▱) plus Zahl. Die Reglerseite zeigt den Wert als großen Bogen
  (ab Car-API 4, sonst als Text), Knöpfe „−/+“ bzw. „Leiser/Lauter“ und bei Werten mit Vorzeichen „0“ oben.
- Balance/Fader-Seite mit Bild der Hörposition.

**Sound: neuer Tab „Sound“ in der Handy-App**
- Zweiter Tab unten. Das VW-Soundmenü mit Schiebereglern: Klangcharakter (Presets als Chips, Kurve, Sub/Bass/
  Mitten/Höhen mit Schieberegler und −/+), Klangfokus (Presets, Hörposition als Fläche zum Ziehen oder Tippen,
  Balance/Fader-Regler), Lautstärke (Ansagen, Sprachsteuerung, Einschaltlautstärke, GALA, AUX), Touchscreen-Ton
  und „Keine Navi-Ansagen bei Telefonaten“.
- Während des Ziehens geht jeder neue ganze Wert ans Radio; pro Wert wird nur der neueste gesendet, man hört
  die Änderung also beim Ziehen im Auto.
- Gleicher Weg wie in AA (aaapp → aasound, dieselben HMI-Events wie das VW-Menü), daher nur mit Verbindung
  zum Radio (Android Auto verbunden). Ohne Verbindung zeigt der Tab, woran es liegt.
- Technisch: Sound-Steuerung aus den AA-Seiten nach `data/SoundCtl.kt` verschoben, damit AA und Handy dieselbe
  Warteschlange benutzen.
**Navi-Vorschlagskarte in Android Auto mit Fahrzeugwerten (LSPosed, ungetestet)**
- Neues LSPosed-Modul in der App (Scope `com.google.android.projection.gearhead`). Android Auto 18.3
  liest seine Navi-Vorschläge als `NavigationSuggestion` aus einem Bundle (Schlüssel `name`,
  `formatted_tta`, …; Klassen und Schlüssel sind nicht verschleiert, Analyse im RE-Repo
  `docs/android-auto/aa-wetterkachel-flags.md`). Der Hook ersetzt beim Einlesen `name` und
  `formatted_tta` durch Zeilen mit Fahrzeugwerten aus der App (NavCardProvider).
- Voraussetzung: Root + LSPosed, Modul in LSPosed für Android Auto aktivieren, Android Auto neu starten.
  Schalter unter Werkzeuge > AA-Flags. Ohne LSPosed hat das Modul keine Wirkung.
- Stubs der Xposed-API liegen als eigenes Gradle-Modul `xposedstubs` (nur compileOnly).

**Sammelbau: alles Entwickelte und Ungetestete im Dev-Kanal**
- Enthält zusätzlich alles aus 1.0.42–1.0.44 (unten): Kanalwahl Stabil/Dev, Changelog-Anzeige,
  AA-Flags per Root, VZE-Modul (WeAct), Sound-Kachel in Android Auto (braucht SD-66+ mit aasound),
  WLAN-Aushandlung über den Tunnel.
- Wo die Sound-Einstellungen sind: in Android Auto (App AppConnect+, Kachel „Sound“, oder SOUND-Taste am
  Radio) und ab 1.0.45 auch im Handy-Tab „Sound“. Werte nur mit Verbindung zum Radio und HMI-Komponente aasound.


## 1.0.44 (2026-12-09)

**Update-Kanal Stabil/Dev (App und SD-Pakete)**
- Pakete > App-Update und Pakete > Verfügbare Pakete haben je eine Kanalwahl „Stabil | Dev“
  (ersetzt den alten Schalter „Test“). Stabil zeigt nur freigegebene Releases, Dev zeigt alles,
  auch neue Baue vor der Freigabe. Standard: Dev (wie bisher der Schalter „Test“ an).
- Neue Baue erscheinen auf GitHub immer als Vorabversion mit der Zeile `Kanal: dev`. Stabil wird ein
  Stand erst, wenn der Workflow `release-kanal` ihn auf Anweisung freigibt. APK/ZIP bleiben dabei
  bitgleich, es ist nur eine Markierung. Alte SD-Releases mit `Kanal: test` zählen als Dev, alte
  `app-v…`-Releases ohne Kanalzeile als Stabil.
- Wechsel Dev → Stabil, App: Android installiert keine kleinere versionCode über eine größere
  (Downgrade-Sperre des PackageInstallers). Ist die installierte Dev-Version neuer als jede stabile,
  zeigt die App zwei Wege: warten, bis eine Version ≥ der installierten stabil wird (kommt dann als
  normales Update), oder „Jetzt auf stabile … zurück“: Einstellungen (JSON) und stabile APK landen in
  Download/AppConnectPlus, danach öffnet Android die Deinstallation; APK installieren und unter
  Pakete „Einstellungen importieren“ wählen.
- Wechsel Dev → Stabil, SD: steckt ein Dev-Paket auf der Karte, bietet die App beim Verbinden das
  neueste stabile Paket an (Dialog „Zurück auf stabiles SD-Paket“). SD-Pakete dürfen abwärts
  übertragen werden, delphi.sh tauscht sie mit Rückfall wie jedes andere.
- Wechsel Stabil → Dev: sofort, beim nächsten Prüfen kommt der neueste Dev-Stand.
- Neu: „Einstellungen exportieren / importieren“ (JSON über den Android-Dateiauswahldialog).
  Achtung: die Datei enthält alle Einstellungen, auch einen eingetragenen HERE-Schlüssel.

**Ausführlicher Changelog in der App**
- Der Update-Dialog zeigt den Sammel-Changelog aller Versionen zwischen installiert und angeboten
  (App) bzw. zwischen Karte und angebotenem Paket (SD), scrollbar, neueste zuerst.
- Pakete: jede Paketkarte klappt per Tippen den vollständigen Changelog auf; App-Update hat
  „Changelog aller Versionen“ (Liste der App-Releases im gewählten Kanal mit Text und Kanal).
- Quelle ist immer der Text des GitHub-Releases. App: dieser Datei, SD: neue Einträge in
  sd-karte/CHANGELOG.txt seit dem vorigen sd-Release.

**Außerdem seit 1.0.43 auf main**
- Werkzeuge > AA-Flags (Root): phenotype.db der Android-Auto-App sichern, bearbeiten,
  zurücksetzen; Suche nur lesend; Liste mit Earth-Flags aus AA 18.3.165004 vorbelegt.
- Werkzeuge > VZE-Modul (WeAct CAN485): Status, Log, OTA aus fw-vze-weact-Releases, Rollback,
  Testmodus (vorbereitet, Modul noch nicht im Auto). WifiNetworkSpecifier hinter API-29-Prüfung.

## 1.0.43 (2026-12-08)

- Neue Kachel „Sound“ in Android Auto (passend zur HMI-Komponente aasound ab SD-66): Lautstärke,
  Dynaudio Klangcharakter (+ Individuell), Dynaudio Klangfokus (+ Balance/Fader), Touchscreen-Ton,
  keine Navi-Ansagen bei Telefonaten. Die Werte kommen aus dem VW-Soundmenü (ASL-Datapool), Befehle
  lösen dieselben HMI-Events aus wie das Soundmenü des Radios.
- War nur Prüfbau (app-dev), kein eigenes app-v-Release.

## 1.0.42 (2026-12-07)

- WLAN-Aushandlung über den Tunnel: Die App startet beim Verbinden mit dem Auto einen
  Local-Only-Hotspot (zufällige SSID und Passwort, kein Root) und schickt die Zugangsdaten durch den
  Tunnel; die HMI-Komponente aawlan verbindet das Radio damit (Schalter WLAN_AUTO).
- War nur Prüfbau (app-dev), kein eigenes app-v-Release.

## 1.0.41 (2026-12-07)

- Tempolimit-Wachhund in VZE automatisch: nach einem Kurzstopp lief das Limit nicht mehr ohne
  „Jetzt starten“.
