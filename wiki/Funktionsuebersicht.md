# Was das Repo bietet

**Für das Radio (SD-Karte, nur RAM und Nicht-AP-Dateien):**
- Android Auto mit eigenem Patch der VW-Bibliothek: Bildrate bis 60 fps, DPI und Pixel-Seitenverhältnis einstellbar, Video auch während der Fahrt (`vim=`), AA-Protokoll-6.x-Funktionen (Touch-Abbruch, UI-Einrückungen, Dark/Material-You-Flag, 48-kHz-Navigationsansage, Handy-Akku, sauberes Beenden).
- Navigation im Kombi: Abbiegepfeile und Entfernungen aus Android Auto im analogen Kombi (MFA), Zieldaten, Kreisverkehr-Ausfahrten.
- Fahrzeugwerte in der MFA (Öl, Kühlmittel, Getriebeöl, Spannung, Außentemperatur, Tempolimit, Handy-Akku u. a.) als Seiten oder als Werteliste im Telefonmenü des Kombis.
- AA-Radio: VW-Tuner (UKW und MW) über die AA-Oberfläche bedienen, Sender als VW-Favoriten.
- Tasten am Radio und Lenkrad umbelegen (Radio-Taste, Media-Taste, langer Druck = Original-Funktion).
- Telefonie: Diagnose für Breitband (WBS/mSBC) und Telefonaudio; Navi-Ansage macht Musik leiser statt Pause (`guidduck`).
- Rückfahrkamera mit dynamischen Linien (Lenkwinkel, native Stufe 2, kalibrierbar).
- WLAN auch ohne Zündung, WLAN-Direktverbindung zwischen Handy und Radio, Durchsatzmessung (nettest), Chip- und Kerntemperatur (therm).
- Wartung: Full-Backup von FS0 und eMMC auf die Karte, SSH (Dropbear, flüchtig), Neustart, Kern-Aufteilung (cpupin), Diagnose-Logger.
- Flashen neuer Pakete aus der App mit automatischem Rückfall bei Reboot-Schleife.
- Bedienung ohne Rechner über das Green Engineering Menu (GEM), Seite „AA-Mods“.

**Für das Handy (App):**
- Pakete aus GitHub-Releases einspielen (Flash als Vordergrund-Dienst), App-Selbstupdate.
- Einstellungen der Karte als Editor mit Schaltern und Feldern, Logs exportieren.
- Live-Werte von Radio, Handy-GPS und OBDLink MX+, animiertes Dashboard am Handy und im Auto.
- Tempolimit aus HERE (Karte) mit OpenStreetMap als Rückfall, Anzeige im Kombi über das Radio.
- VZE-Verkehrszeichen im Kombi über OBDLink MX+ und Gateway-Routing (BAP).

---
