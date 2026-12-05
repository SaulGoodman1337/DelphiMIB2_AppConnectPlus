Kanal: test

gesamttest vom 03.12.2026 20:05 MEZ, Grundlage wie `sd-gesamttest-rc46-20261203` (neue Kartenstruktur). Neu seitdem:

- **RC55-AA6Z Standard** (RC54-AA6Y Rückfall): Telefon-Tastatur über die volle Breite (`dpi=130`, `par=11800`). Seit RC54: Video während der Fahrt im Radio (`vim=2`, Dongle-video_in_motion aus lassen, Log `mods/log/vim.log`). Seit RC53: echter Play/Pause-Status ans Handy; `radio=3` (Pfeile springen Sender), `radio=4` (Durchstimmen) im GEM. Seit RC52: AA-Radio mit Mittelwelle, Favoriten = VW-Speichertasten, direkte Frequenzeingabe (mit HMI-Jar 8d7b71a1). Seit RC51: Radio-Schnittstelle v2 für Android Auto ab 16.2 (`radio=3`: UKW-Bandgruppe, Senderliste, Favoriten, aktueller Sender). Seit RC50:  Ausgabepuffer gegen Ruckeln `pace` (Standard 0 = aus, im GEM 40/60/80/100 ms).: Ruckel-Messung `jitter=1` → `mods/log/jitter.log` (seit RC47).

- **HMI-Erweiterung aktualisiert sich automatisch**, wenn das Jar auf der Karte vom installierten abweicht (Schalter HMI_NO_AUTOUPDATE schaltet das ab), GEM zeigt „aktualisieren“.
- **HMI-Jar 8d7b71a1**: aaradio v3.5 (Play holt die Quelle zum Tuner, AA bleibt vorne, kein Sprung ins VW-Radiomenü) und aakeys v4.1 (MEDIA -> AA-Startbildschirm, RADIO-Taste öffnet das AA-Radio, langer Druck auf umbelegte Taste = VW-Funktion, GEM-Schalter): Ton fürs AA-Radio. Beim Sendertipp schaltet das Radio zuerst wie die UKW-Taste auf den VW-Tuner, dann kommt der Ton vom Tuner.
- **Thermik-Logger therm** (`mods/bin/therm`, Schalter `THERM_LOG` und `HKP_HILFE` an, nur lesend): Chiptemperatur je Minute und Drossel-Ereignisse nach `mods/log/therm.log`, einmal `HKPCmd help` nach `mods/log/hkp.log`. GEM-Fix: WLAN_DIREKT und NET_TEST lassen sich jetzt umschalten.
- **Durchsatz-Messung nettest** (`mods/bin/nettest`, Schalter `NET_TEST` an): OEM-iperf 2 als Server auf Port 5001 am Radio-Funkmodul, Firewall nur im RAM, Log `mods/log/nettest.log`. Am Handy eine iperf-2-App gegen die Radio-Adresse (GEM „AA Bluetooth / WLAN“ zeigt sie an).
- **WLAN-Direktverbindung zur App** (`mods/bin/wlan`, aaappd v3 + wlan.sh): Schalter `mods/config/schalter/WLAN_DIREKT` (an, im GEM unter „AA Bluetooth / WLAN“ schaltbar). Ports 7313 (HTTP) und 7315 (Direkt-TCP für AppConnect+ ab 1.0.2), Firewall-Regeln nur im RAM (pfctl jetzt auch über PATH gefunden), Log `mods/log/wlan.log`.
- **HMI-Jar d2b6a3d0** (aacar rvc=1: Lenkwinkel alle 40 ms, vis=1 bei eingelegtem Rückwärtsgang): kaltes Öl (≤ 50 °C) zeigt „<50“, andere Kombi-Ersatzwerte bleiben „--“ ({oil} in der MFA, v.oil für die App). Davor: Jar 5e607d72 mit Fahrt-Fixes, aanav rb_guess=0, rb_text=1, predict=1.
- **Rückfahrkamera dynamische Linien, Stufe 2** (`mods/bin/rvcdyn`, nativer Dienst, `enable=1`, Start aus boot.sh): Linien erscheinen bei eingelegtem Rückwärtsgang (Gangmeldung aus dem HMI-Jar), zusätzlich GEM „Linien 90 s anzeigen“.
- **WLAN ohne Zündung (neu, an)**: `mods/bin/wlanign` (wlanhold) hält Klemme S in den Daten von PhoneServer, statt den Code zu patchen (der scheiterte am Radio). Schalter `WLAN_NO_IGNITION`, im GEM schaltbar, Log `mods/log/wlanign.log`.
- **HMI_LAT-Fix**: Messung ohne DVFS-Client (nur mit Schalter HMI_LAT_DVFS), Lebenszeichen und Zwischenschritte in hmilat-live.txt, Fehler nach `mods/log/hmilat.err`.
- **Auto-Neustart nach HMI-Installation**: reboot.sh stellt die Anforderung auch ohne Startvermerk im hmi-ext.log.

Am Radio bestätigt (Log 03.12. 22:33): automatischer Neustart nach HMI-Installation, wlanhold schreibt die PhoneServer-Daten. Rückfahrlinien: Fenstername wie OEM-iv (lagen vorher unter dem Kamerabild). Der Rest ist noch nicht am Radio getestet. Per App: delphi.sh tauscht mods/ selbst, Logs bleiben. Per PC: mods/ ersetzen, mods/log behalten.
ZIP-SHA-256 beginnt mit 4514944e. Quelle: `release/sd-karte-neu`, CHANGELOG im ZIP.
