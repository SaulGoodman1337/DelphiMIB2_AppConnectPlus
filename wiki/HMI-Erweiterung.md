# HMI-Erweiterung (Java im VW-HMI)

`features/aa-hmi-ext/` ist ein gemeinsames Bundle `AAHmiExt` (ID 77), das beim HMI-Start (5 s Verzögerung) Komponenten in eigenen Threads startet. Es wird gegen die echten OEM-Klassen übersetzt (`build.sh`, `--release 8`, danach `downgrade.py` auf Klassenversion 48) und per `package.py` in die OEM-Jar eingepatcht. Der Installer legt die Erweiterung über `INSTALL_HMI_EXT` an; `boot.sh` aktualisiert sie automatisch, wenn die installierte Jar von `sizes.txt` abweicht.

| Komponente | Funktion |
|---|---|
| `aacar` | Fahrzeugwerte lesen und loggen, MFA-Seiten und Werteliste im Telefonmenü, Fahrzeugwerte für das Handy (`feed`), Lenkwinkel für Rückfahrlinien (`rvc`) |
| `aanav` | AA-Abbiegepfeile, Entfernung und Kreisverkehr im Kombi, GPS-Tempo-Vorhersage |
| `aakeys` | Tasten am Radio und Lenkrad loggen und umbelegen (RADIO → AA-Radio, MEDIA → AA-Start, langer Druck = Original) |
| `aaapp` | Brücke zur Handy-App: Werte, Reifendruck-SET, Befehle |
| `aaradio` | AA-Radio: VW-Tuner steuern (UKW, MW, direkte Frequenz, Favoriten als VW-Presets), Ansicht nicht wechseln lassen (ViewGuard) |
| `aamedia` | Medienanzeige |
| `aareboot` | Neustart aus der HMI |

Jede Komponente ist über `mods/config/schalter/HMI_OFF_<Komponente>` abschaltbar.

---
