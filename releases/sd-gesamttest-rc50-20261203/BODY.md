Kanal: test

gesamttest vom 03.12.2026 20:05 MEZ, Grundlage wie `sd-gesamttest-rc46-20261203` (neue Kartenstruktur). Neu seitdem:

- **RC50-AA6U Standard** (RC49-AA6T Rückfall): neuer Ausgabepuffer gegen Ruckeln `pace` (Standard 0 = aus, im GEM 40/60/80/100 ms).: Ruckel-Messung `jitter=1` → `mods/log/jitter.log` (seit RC47), dazu `/ramdisk/sdmods/aa_vis` für die Kompaktanzeige.
- **Kompaktanzeige über der AA-Wetterkachel** (`mods/bin/aakompakt`, nativer Dienst): Standard AUS (lag über allem), im GEM unter AA Module einschaltbar.

- **WLAN-Direktverbindung zur App** (`mods/bin/wlan`, aaappd v3 + wlan.sh): Schalter `mods/config/schalter/WLAN_DIREKT` (an, im GEM unter „AA Bluetooth / WLAN“ schaltbar). Ports 7313 (HTTP) und 7315 (Direkt-TCP für AppConnect+ ab 1.0.2), Firewall-Regeln nur im RAM (pfctl jetzt auch über PATH gefunden), Log `mods/log/wlan.log`.
- **HMI-Jar d2b6a3d0** (aacar rvc=1: Lenkwinkel alle 40 ms, vis=1 bei eingelegtem Rückwärtsgang): kaltes Öl (≤ 50 °C) zeigt „<50“, andere Kombi-Ersatzwerte bleiben „--“ ({oil} in der MFA, v.oil für die App). Davor: Jar 5e607d72 mit Fahrt-Fixes, aanav rb_guess=0, rb_text=1, predict=1.
- **Rückfahrkamera dynamische Linien, Stufe 2** (`mods/bin/rvcdyn`, nativer Dienst, `enable=1`, Start aus boot.sh): Linien erscheinen bei eingelegtem Rückwärtsgang (Gangmeldung aus dem HMI-Jar), zusätzlich GEM „Linien 90 s anzeigen“.
- **WLAN ohne Zündung (neu, an)**: `mods/bin/wlanign` (wlanhold) hält Klemme S in den Daten von PhoneServer, statt den Code zu patchen (der scheiterte am Radio). Schalter `WLAN_NO_IGNITION`, im GEM schaltbar, Log `mods/log/wlanign.log`.
- **HMI_LAT-Fix**: Messung ohne DVFS-Client (nur mit Schalter HMI_LAT_DVFS), Lebenszeichen und Zwischenschritte in hmilat-live.txt, Fehler nach `mods/log/hmilat.err`.
- **Auto-Neustart nach HMI-Installation**: reboot.sh stellt die Anforderung auch ohne Startvermerk im hmi-ext.log.

Am Radio bestätigt (Log 03.12. 22:33): automatischer Neustart nach HMI-Installation, wlanhold schreibt die PhoneServer-Daten. Rückfahrlinien und Kompaktanzeige: Fenstername wie OEM-iv (lagen vorher unter dem Kamerabild). Der Rest ist noch nicht am Radio getestet. Per App: delphi.sh tauscht mods/ selbst, Logs bleiben. Per PC: mods/ ersetzen, mods/log behalten.
ZIP-SHA-256 beginnt mit 54dfb39a. Quelle: `release/sd-karte-neu`, CHANGELOG im ZIP.
